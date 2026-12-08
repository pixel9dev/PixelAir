package com.pixelair.bff

import com.pixelair.contract.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class BffOrchestrationTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun sabreOAuthTokenManagerCachesAndProactivelyRefreshesWithin60sSkew() = runTest {
        var fakeEpoch = 10_000L
        val manager = SabreOAuthTokenManager(
            pcc = "MCT1A",
            clientId = "V1:secret-client-id:MCT1A",
            clockEpochSeconds = { fakeEpoch }
        )

        val (first, firstHit) = manager.getValidToken()
        assertFalse(firstHit)

        fakeEpoch += 1200
        val (second, secondHit) = manager.getValidToken()
        assertTrue(secondHit)
        assertEquals(first.accessToken, second.accessToken)

        // Advance to within 50 seconds of 3600s expiration -> proactive refresh
        fakeEpoch += 2350
        val (third, thirdHit) = manager.getValidToken()
        assertFalse(thirdHit)
        assertNotEquals(first.accessToken, third.accessToken)
        assertFalse(manager.redactedClientFingerprint().contains("secret"))
    }

    @Test
    fun fullEndToEndNdcShopPayOrderSyncCheckInAndWalletFlow() = testApplication {
        application {
            configureBffModule()
        }

        // 1. AirShopping (parses IATA NDC 21.3 XML fixture)
        val searchBody = json.encodeToString(
            AirShoppingRequest(
                origin = "MCT",
                destination = "LHR",
                departureDate = "2026-12-22",
                passengers = 1,
                currency = CurrencyCode.OMR
            )
        )
        val searchResp = client.post("/api/v1/flights/search") {
            contentType(ContentType.Application.Json)
            setBody(searchBody)
        }
        assertEquals(HttpStatusCode.OK, searchResp.status)
        val shopping = json.decodeFromString<AirShoppingResponse>(searchResp.bodyAsText())
        assertEquals(2, shopping.offers.size)
        val chosenOffer = shopping.offers.first()
        val chosenFare = chosenOffer.fareOptions.first { it.familyCode == FareFamilyCode.ECONOMY_FLEX }

        // 2. SeatAvailability
        val seatResp = client.get("/api/v1/offers/${chosenOffer.offerId}/seatmap?currency=OMR")
        assertEquals(HttpStatusCode.OK, seatResp.status)
        val seatMap = json.decodeFromString<SeatMapResponse>(seatResp.bodyAsText())
        assertTrue(seatMap.cabins.any { it.cabin == CabinClass.ECONOMY })

        // 3. OfferPrice
        val priceResp = client.post("/api/v1/offers/price") {
            contentType(ContentType.Application.Json)
            setBody(
                json.encodeToString(
                    OfferPriceRequest(
                        offerId = chosenOffer.offerId,
                        offerItemId = chosenFare.offerItemId,
                        selectedSeatNumber = "12A",
                        ancillaryCodes = listOf("LOUNGE"),
                        currency = CurrencyCode.OMR
                    )
                )
            )
        }
        assertEquals(HttpStatusCode.OK, priceResp.status)
        val priced = json.decodeFromString<OfferPriceResponse>(priceResp.bodyAsText())
        assertTrue(priced.totalAmount > chosenFare.totalAmount)

        // 4. 3DS2 Initiate & Verify
        val init3ds = json.decodeFromString<ThreeDsInitResponse>(
            client.post("/api/v1/payments/3ds/initiate") {
                contentType(ContentType.Application.Json)
                setBody(
                    json.encodeToString(
                        ThreeDsInitRequest(
                            pricedOfferId = priced.pricedOfferId,
                            amount = priced.totalAmount,
                            currency = CurrencyCode.OMR,
                            paymentMethod = PaymentMethodType.CARD_3DS
                        )
                    )
                )
            }.bodyAsText()
        )
        val verify3ds = json.decodeFromString<ThreeDsVerifyResponse>(
            client.post("/api/v1/payments/3ds/verify") {
                contentType(ContentType.Application.Json)
                setBody(json.encodeToString(ThreeDsVerifyRequest(init3ds.challengeId, "123456")))
            }.bodyAsText()
        )
        assertTrue(verify3ds.authorized)

        // 5. OrderCreate + Idempotency replay
        val orderReq = OrderCreateRequest(
            offerId = chosenOffer.offerId,
            pricedOfferId = priced.pricedOfferId,
            offerItemId = chosenFare.offerItemId,
            fareGuaranteeToken = priced.fareGuaranteeToken,
            passenger = PassengerInputDto(
                title = "Ms",
                firstName = "Amina",
                lastName = "Al Balushi",
                email = "amina@pixelair.example",
                phone = "+96890001111",
                passportNumber = "N99881122",
                nationality = "OM"
            ),
            selectedSeatNumber = "12A",
            ancillaryCodes = listOf("LOUNGE"),
            paymentMethod = PaymentMethodType.CARD_3DS,
            pspTransactionId = verify3ds.pspTransactionId!!,
            threeDsChallengeId = init3ds.challengeId,
            idempotencyKey = "IDEM-TEST-001",
            currency = CurrencyCode.OMR
        )
        val orderResp1 = client.post("/api/v1/orders") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(orderReq))
        }
        assertEquals(HttpStatusCode.Created, orderResp1.status)
        val created1 = json.decodeFromString<BookingOrderDto>(orderResp1.bodyAsText())

        val orderResp2 = client.post("/api/v1/orders") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(orderReq))
        }
        assertEquals(HttpStatusCode.Created, orderResp2.status)
        val created2 = json.decodeFromString<BookingOrderDto>(orderResp2.bodyAsText())
        assertEquals(created1.orderId, created2.orderId)
        assertEquals(created1.sabrePnr.pnrLocator, created2.sabrePnr.pnrLocator)

        // 6. DCS Check-in & Google Wallet JWT
        val checkInResp = client.post("/api/v1/checkin") {
            contentType(ContentType.Application.Json)
            setBody(
                json.encodeToString(
                    CheckInRequest(
                        orderId = created1.orderId,
                        pnrLocator = created1.sabrePnr.pnrLocator,
                        passengerLastName = "Al Balushi",
                        dangerousGoodsAcknowledged = true,
                        bagCount = 1
                    )
                )
            )
        }
        assertEquals(HttpStatusCode.OK, checkInResp.status)
        val pass = json.decodeFromString<BoardingPassDto>(checkInResp.bodyAsText())
        assertTrue(pass.bcbpPayload.startsWith("M1AL BALUSHI/AMINA"))
        assertEquals(60, pass.bcbpPayload.length)

        val walletResp = client.post("/api/v1/wallet/boarding-pass-jwt") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(GoogleWalletPassRequest(pass.passId, created1.orderId)))
        }
        assertEquals(HttpStatusCode.OK, walletResp.status)
        val wallet = json.decodeFromString<GoogleWalletPassResponse>(walletResp.bodyAsText())
        assertTrue(wallet.jsonPayloadPretty.contains("savetowallet"))
        assertTrue(wallet.jsonPayloadPretty.contains(pass.pnrLocator))
    }

    @Test
    fun pssSyncDelayAndReaccommodationGuardrailsBehaveDeterministically() = testApplication {
        application {
            configureBffModule()
        }

        // Seeded PNR SLL47B has REACCOMMODATION_REQUIRED -> check-in must return 409 until accepted
        val blockedCheckIn = client.post("/api/v1/checkin") {
            contentType(ContentType.Application.Json)
            setBody(
                json.encodeToString(
                    CheckInRequest(
                        orderId = "PX-FLX-2026-7710",
                        pnrLocator = "SLL47B",
                        passengerLastName = "Al Harthy",
                        dangerousGoodsAcknowledged = true
                    )
                )
            )
        }
        assertEquals(HttpStatusCode.Conflict, blockedCheckIn.status)
        val err = json.decodeFromString<BffErrorDto>(blockedCheckIn.bodyAsText())
        assertEquals("REACCOMMODATION_PENDING", err.errorCode)

        // Accept reaccommodation -> transitions to SYNCED -> check-in succeeds
        val acceptResp = client.post("/api/v1/orders/PX-FLX-2026-7710/reaccommodation/accept")
        assertEquals(HttpStatusCode.OK, acceptResp.status)
        val acceptedOrder = json.decodeFromString<BookingOrderDto>(acceptResp.bodyAsText())
        assertEquals(OrderSyncState.SYNCED, acceptedOrder.syncState)

        val okCheckIn = client.post("/api/v1/checkin") {
            contentType(ContentType.Application.Json)
            setBody(
                json.encodeToString(
                    CheckInRequest(
                        orderId = "PX-FLX-2026-7710",
                        pnrLocator = "SLL47B",
                        passengerLastName = "Al Harthy",
                        dangerousGoodsAcknowledged = true
                    )
                )
            )
        }
        assertEquals(HttpStatusCode.OK, okCheckIn.status)
    }
}
