package com.pixelair.bff

import com.pixelair.contract.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.security.SecureRandom
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.round

class BffDomainException(
    val httpStatus: Int,
    val errorCode: String,
    val title: String,
    val detail: String,
    val retryable: Boolean,
    val suggestedAction: String
) : RuntimeException(detail)

/**
 * Central Backend-for-Frontend (BFF) orchestration coordinator bridging:
 * 1) Accelya FLX ONE / FLX Select (IATA NDC 21.3 Offer & Order Management)
 * 2) SabreSonic PSS + DCS (OAuth 2.0, Mirrored PNR Sync, Ticketing, Check-in)
 * 3) PSP Routing / 3DS2 & Google Wallet Pass JWT generation
 */
class DualSystemOrchestrator(
    private val xmlParser: AccelyaNdcXmlParser = AccelyaNdcXmlParser(),
    private val sabreTokenManager: SabreOAuthTokenManager = SabreOAuthTokenManager(),
    private val sabreAdapter: SabrePssAdapter = SabrePssAdapter(),
    private val paymentGateway: PaymentGatewayService = PaymentGatewayService(),
    private val walletJwtBuilder: GoogleWalletJwtBuilder = GoogleWalletJwtBuilder()
) {
    private val airShoppingFixtureXml: String = loadResource("/fixtures/ndc213/IATA_AirShoppingRS_MCT_LHR.xml")
    private val seatMapFixtureXml: String = loadResource("/fixtures/ndc213/IATA_SeatAvailabilityRS.xml")
    private val sabreReservationFixtureXml: String = loadResource("/fixtures/sabre/GetReservationRS_Template.xml")

    private data class CachedOfferContext(
        val offer: FlightOfferDto,
        val currency: CurrencyCode
    )

    private data class PricedOfferContext(
        val request: OfferPriceRequest,
        val offer: FlightOfferDto,
        val fareOption: FareOptionDto,
        val response: OfferPriceResponse
    )

    private data class IdempotentEntry(
        val fingerprint: String,
        val order: BookingOrderDto
    )

    private val secureRandom = SecureRandom()
    private val bookingMutex = Mutex()
    private val jsonCodec = Json { encodeDefaults = true }
    private val offerCache = ConcurrentHashMap<String, CachedOfferContext>()
    private val pricedCache = ConcurrentHashMap<String, PricedOfferContext>()
    private val ordersByOrderId = ConcurrentHashMap<String, BookingOrderDto>()
    private val orderIdByPnr = ConcurrentHashMap<String, String>()
    private val idempotencyStore = ConcurrentHashMap<String, IdempotentEntry>()
    private val boardingPassesByOrder = ConcurrentHashMap<String, BoardingPassDto>()
    private val occupiedSeatsByFlight = ConcurrentHashMap<String, MutableSet<String>>()
    private val traceBuffer = ConcurrentLinkedDeque<BffTraceEventDto>()
    private val sequenceCounter = AtomicInteger(42)

    private var loyaltyProfile = LoyaltyProfileDto(
        membershipNumber = "PX-8840129",
        memberNameEn = "Omar Al Harthy",
        memberNameAr = "عمر الحارثي",
        tier = LoyaltyTier.GOLD,
        redeemableMiles = 64850,
        tierPoints = 1840,
        tierPointsToNext = 660,
        nextTierName = "Platinum",
        expiringMiles = 4200,
        expiryDateIso = "2027-03-31",
        recentActivity = listOf(
            LoyaltyActivityDto("ACT-1", "2026-11-21", "PX102 London -> Muscat (Business)", "رحلة PX102 لندن -> مسقط (رجال الأعمال)", 6400, 320),
            LoyaltyActivityDto("ACT-2", "2026-11-04", "PX607 Muscat -> Dubai (Economy Flex)", "رحلة PX607 مسقط -> دبي (السياحية المرنة)", 950, 60),
            LoyaltyActivityDto("ACT-3", "2026-10-12", "Partner Hotel Bonus Accrual", "نقاط إضافية من الشركاء الفندقيين", 2500, 0)
        )
    )

    init {
        seedInitialBookings()
    }

    private fun seedInitialBookings() {
        val sabreSnapshot = sabreAdapter.parseGetReservationXml(sabreReservationFixtureXml)
        val mct = AirportCatalog.find("MCT")
        val lhr = AirportCatalog.find("LHR")
        val dxb = AirportCatalog.find("DXB")

        val primaryOrder = BookingOrderDto(
            orderId = "PX-FLX-2026-8841",
            sabrePnr = SabrePnrMirrorDto(
                pnrLocator = sabreSnapshot.recordLocator,
                pssSystem = "SabreSonic PSS (${sabreSnapshot.pcc})",
                syncState = OrderSyncState.SYNCED,
                eTicketNumber = sabreSnapshot.eTicketNumber,
                ticketStatus = "OPEN_FOR_USE (${sabreSnapshot.transactionIndicator})",
                dcsReady = true,
                lastSyncedAtIso = Instant.now().toString()
            ),
            createdAtIso = "2026-12-08T09:15:00Z",
            syncState = OrderSyncState.SYNCED,
            passenger = PassengerInputDto(
                title = "Mr",
                firstName = "Omar",
                lastName = "Al Harthy",
                email = "omar.alharthy@pixelair.example",
                phone = "+96891234567",
                passportNumber = "N09841234",
                nationality = "OM",
                loyaltyNumber = "PX-8840129"
            ),
            segments = listOf(
                FlightSegmentDto(
                    segmentId = "SEG-PX101-MCT-LHR",
                    marketingCarrier = "PX",
                    flightNumber = "PX101",
                    aircraftType = "Boeing 787-9 Dreamliner",
                    origin = mct,
                    destination = lhr,
                    departureTimeIso = "2026-12-18T08:15:00",
                    arrivalTimeIso = "2026-12-18T13:05:00",
                    durationMinutes = 470,
                    terminalOrigin = "T1",
                    terminalDestination = "T4"
                )
            ),
            fareFamily = FareFamilyCode.BUSINESS_SUITE,
            selectedSeat = "2A",
            ancillaries = listOf(AirportCatalog.ancillaries(CurrencyCode.OMR)[1]),
            totalPaid = 698.000,
            currency = CurrencyCode.OMR,
            pspTransactionId = "PSP-ADY-901244",
            boardingPassAvailable = false,
            traceEvents = listOf(
                recordTrace("SEED", "SabreSonic PSS", "GetReservationRS", "SOAP/XML", 200, 38, "Loaded mirrored PNR ${sabreSnapshot.recordLocator} (${sabreSnapshot.eTicketNumber})", "<stl19:RecordLocator>${sabreSnapshot.recordLocator}</stl19:RecordLocator>")
            )
        )

        val reaccommodationOrder = BookingOrderDto(
            orderId = "PX-FLX-2026-7710",
            sabrePnr = sabreAdapter.createMirroredPnr("SLL47B", OrderSyncState.REACCOMMODATION_REQUIRED),
            createdAtIso = "2026-12-05T14:20:00Z",
            syncState = OrderSyncState.REACCOMMODATION_REQUIRED,
            passenger = PassengerInputDto(
                title = "Mr",
                firstName = "Omar",
                lastName = "Al Harthy",
                email = "omar.alharthy@pixelair.example",
                phone = "+96891234567",
                passportNumber = "N09841234",
                nationality = "OM",
                loyaltyNumber = "PX-8840129"
            ),
            segments = listOf(
                FlightSegmentDto(
                    segmentId = "SEG-PX607-MCT-DXB",
                    marketingCarrier = "PX",
                    flightNumber = "PX607",
                    aircraftType = "Boeing 737 MAX 8",
                    origin = mct,
                    destination = dxb,
                    departureTimeIso = "2026-12-20T11:30:00",
                    arrivalTimeIso = "2026-12-20T12:40:00",
                    durationMinutes = 70,
                    terminalOrigin = "T1",
                    terminalDestination = "T1"
                )
            ),
            fareFamily = FareFamilyCode.ECONOMY_FLEX,
            selectedSeat = "12A",
            ancillaries = emptyList(),
            totalPaid = 74.500,
            currency = CurrencyCode.OMR,
            pspTransactionId = "PSP-CHK-771022",
            boardingPassAvailable = false,
            reaccommodation = ReaccommodationNoticeDto(
                noticeId = "REACC-SLL47B",
                oldDepartureIso = "2026-12-20T11:30:00",
                newDepartureIso = "2026-12-20T12:15:00",
                oldGate = "A04",
                newGate = "B11",
                reasonEn = "Schedule update pushed from SabreSonic PSS Sync (+45 min)",
                reasonAr = "تحديث جدول الرحلة من نظام SabreSonic PSS (+45 دقيقة)",
                accepted = false
            )
        )

        listOf(primaryOrder, reaccommodationOrder).forEach { order ->
            ordersByOrderId[order.orderId] = order
            orderIdByPnr[order.sabrePnr.pnrLocator] = order.orderId
            occupiedSeatsByFlight
                .getOrPut(order.segments.first().flightNumber) { mutableSetOf() }
                .add(order.selectedSeat ?: "14A")
        }
    }

    suspend fun searchFlights(
        request: AirShoppingRequest,
        correlationId: String = newCorrelationId()
    ): AirShoppingResponse {
        val iataRegex = Regex("^[A-Z]{3}$")
        val origCode = request.origin.trim().uppercase()
        val destCode = request.destination.trim().uppercase()
        if (!iataRegex.matches(origCode) || !iataRegex.matches(destCode) || origCode == destCode) {
            throw BffDomainException(
                httpStatus = 400,
                errorCode = "INVALID_OD_PAIR",
                title = "Invalid Airport Pair",
                detail = "Origin and destination must be distinct 3-letter IATA airport codes.",
                retryable = false,
                suggestedAction = "Choose two distinct IATA airports (e.g., MCT and LHR)."
            )
        }
        if (request.passengers !in 1..9) {
            throw BffDomainException(
                httpStatus = 400,
                errorCode = "INVALID_PAX_COUNT",
                title = "Invalid Passenger Count",
                detail = "Passenger count must be between 1 and 9.",
                retryable = false,
                suggestedAction = "Select 1-9 passengers."
            )
        }
        val (token, cacheHit) = sabreTokenManager.getValidToken()
        val parsed = xmlParser.parseAirShoppingXml(airShoppingFixtureXml, request)
        parsed.offers.forEach { offer ->
            offerCache[offer.offerId] = CachedOfferContext(offer, request.currency)
        }

        val traces = listOf(
            recordTrace(
                correlationId,
                "SabreSonic PSS",
                "v2/auth/token",
                "OAuth2/REST",
                200,
                if (cacheHit) 2 else 46,
                if (cacheHit) "Reused cached Sabre token for PCC ${token.pcc} (client ${sabreTokenManager.redactedClientFingerprint()})"
                else "Minted Sabre OAuth2 token for PCC ${token.pcc} (client ${sabreTokenManager.redactedClientFingerprint()})",
                """{"token_type":"Bearer","pcc":"${token.pcc}","cached":$cacheHit}"""
            ),
            recordTrace(
                correlationId,
                "Accelya FLX ONE",
                "AirShopping",
                "NDC 21.3 XML -> Mobile JSON",
                200,
                118,
                "Normalized ${parsed.offers.size} NDC offers for ${request.origin.uppercase()}->${request.destination.uppercase()} (${request.currency})",
                "<IATA_AirShoppingRS><ShoppingResponseID>${parsed.shoppingResponseId}</ShoppingResponseID></IATA_AirShoppingRS>"
            )
        )

        return AirShoppingResponse(
            correlationId = correlationId,
            origin = AirportCatalog.find(request.origin),
            destination = AirportCatalog.find(request.destination),
            currency = request.currency,
            offers = parsed.offers,
            ancillaries = AirportCatalog.ancillaries(request.currency),
            traceEvents = traces
        )
    }

    fun getSeatMap(
        offerId: String,
        currency: CurrencyCode,
        correlationId: String = newCorrelationId()
    ): SeatMapResponse {
        val cached = offerCache[offerId]
        val flightNumber = cached?.offer?.segments?.firstOrNull()?.flightNumber ?: "PX101"
        val occupied = occupiedSeatsByFlight[flightNumber].orEmpty()
        val parsed = xmlParser.parseSeatAvailabilityXml(
            xmlContent = seatMapFixtureXml,
            currency = currency,
            occupiedOverrides = occupied,
            flightNumberOverride = flightNumber
        )
        val trace = recordTrace(
            correlationId,
            "Accelya FLX ONE",
            "SeatAvailability",
            "NDC 21.3 XML",
            200,
            84,
            "Parsed ${parsed.cabins.sumOf { it.rows.size }} cabin rows for $flightNumber",
            "<IATA_SeatAvailabilityRS><FlightNumber>$flightNumber</FlightNumber></IATA_SeatAvailabilityRS>"
        )
        return SeatMapResponse(
            correlationId = correlationId,
            offerId = offerId,
            flightNumber = parsed.flightNumber,
            aircraftType = parsed.aircraftType,
            cabins = parsed.cabins,
            traceEvents = listOf(trace)
        )
    }

    fun priceOffer(
        request: OfferPriceRequest,
        correlationId: String = newCorrelationId()
    ): OfferPriceResponse {
        if (request.simulationMode == FailureSimulationMode.FARE_EXPIRED_409) {
            throw BffDomainException(
                httpStatus = 409,
                errorCode = "NDC_OFFER_EXPIRED",
                title = "NDC Offer Expired During OfferPrice",
                detail = "Accelya FLX ONE returned OfferTimeLimitExceeded for ${request.offerId}.",
                retryable = true,
                suggestedAction = "Refresh AirShopping results to acquire a valid OfferID."
            )
        }

        val offerCtx = offerCache[request.offerId]
            ?: throw BffDomainException(
                httpStatus = 404,
                errorCode = "OFFER_NOT_FOUND",
                title = "Offer Not Found",
                detail = "Offer ${request.offerId} was not found or expired in BFF session cache.",
                retryable = true,
                suggestedAction = "Run AirShopping search again."
            )
        val fare = offerCtx.offer.fareOptions.firstOrNull { it.offerItemId == request.offerItemId }
            ?: offerCtx.offer.fareOptions.first()

        val breakdown = mutableListOf(
            PriceLineItemDto("BASE", "Base Airfare", "السعر الأساسي للتذكرة", fare.baseFare, request.currency),
            PriceLineItemDto("TAX", "Airport & Government Taxes", "الضرائب ورسوم المطار", fare.taxes, request.currency)
        )

        var seatFee = 0.0
        if (!request.selectedSeatNumber.isNullOrBlank() && !fare.seatSelectionFree) {
            val seatMap = getSeatMap(request.offerId, request.currency, correlationId)
            val foundSeat = seatMap.cabins.flatMap { it.rows }.flatMap { it.seats }
                .firstOrNull { it.seatNumber.equals(request.selectedSeatNumber, ignoreCase = true) }
            seatFee = foundSeat?.price ?: 0.0
            if (seatFee > 0.0) {
                breakdown.add(
                    PriceLineItemDto(
                        "SEAT_${request.selectedSeatNumber}",
                        "Seat ${request.selectedSeatNumber}",
                        "المقعد ${request.selectedSeatNumber}",
                        seatFee,
                        request.currency
                    )
                )
            }
        }

        val availableAncillaries = AirportCatalog.ancillaries(request.currency).associateBy { it.code }
        var ancTotal = 0.0
        request.ancillaryCodes.distinct().forEach { code ->
            availableAncillaries[code]?.let { anc ->
                ancTotal += anc.price
                breakdown.add(PriceLineItemDto(anc.code, anc.titleEn, anc.titleAr, anc.price, request.currency))
            }
        }

        var milesUsed = 0
        var discount = 0.0
        if (request.applyMilesDiscount && loyaltyProfile.redeemableMiles >= 5000) {
            milesUsed = 5000
            discount = AirportCatalog.convertFromOmr(15.0, request.currency)
            breakdown.add(
                PriceLineItemDto(
                    "MILES_REDEEM",
                    "SkyRewards Miles Discount (-5,000 mi)",
                    "خصم أميال مكافآت سكاي (-5,000 ميل)",
                    -discount,
                    request.currency
                )
            )
        }

        val factor = if (request.currency == CurrencyCode.OMR) 1000.0 else 100.0
        val total = (round((fare.totalAmount + seatFee + ancTotal - discount) * factor) / factor).coerceAtLeast(1.0)
        val pricedId = "PO-${UUID.randomUUID().toString().take(8).uppercase()}"
        val trace = recordTrace(
            correlationId,
            "Accelya FLX ONE",
            "OfferPrice",
            "NDC 21.3",
            200,
            92,
            "Priced offer ${fare.familyCode} + ${request.ancillaryCodes.size} ancillaries = $total ${request.currency}",
            """{"pricedOfferId":"$pricedId","total":$total,"currency":"${request.currency}"}"""
        )

        val response = OfferPriceResponse(
            correlationId = correlationId,
            pricedOfferId = pricedId,
            offerItemId = fare.offerItemId,
            expiresAtIso = Instant.now().plusSeconds(900).toString(),
            totalAmount = total,
            currency = request.currency,
            breakdown = breakdown,
            milesApplied = milesUsed,
            fareGuaranteeToken = "FG-${pricedId.takeLast(6)}",
            traceEvents = listOf(trace)
        )
        pricedCache[pricedId] = PricedOfferContext(request, offerCtx.offer, fare, response)
        return response
    }

    fun initiate3ds(request: ThreeDsInitRequest, correlationId: String = newCorrelationId()): ThreeDsInitResponse {
        val resp = paymentGateway.initiate3ds(request)
        recordTrace(
            correlationId,
            resp.pspProvider,
            "3DS2/Initiate",
            "REST/JSON",
            200,
            51,
            "Initialized 3DS challenge ${resp.challengeId} (${resp.status})",
            """{"challengeId":"${resp.challengeId}","status":"${resp.status}"}"""
        )
        return resp
    }

    fun verify3ds(request: ThreeDsVerifyRequest, correlationId: String = newCorrelationId()): ThreeDsVerifyResponse {
        val resp = paymentGateway.verify3ds(request)
        recordTrace(
            correlationId,
            "PSP-3DS2",
            "3DS2/Verify",
            "REST/JSON",
            if (resp.authorized) 200 else 402,
            64,
            if (resp.authorized) "3DS2 authorized (${resp.pspTransactionId})" else "3DS2 declined: ${resp.failureReason}",
            """{"challengeId":"${resp.challengeId}","authorized":${resp.authorized}}"""
        )
        if (!resp.authorized) {
            throw BffDomainException(
                httpStatus = 402,
                errorCode = "THREE_DS_DECLINED",
                title = "3-D Secure Verification Declined",
                detail = resp.failureReason ?: "Card issuer declined 3DS2 challenge.",
                retryable = true,
                suggestedAction = "Use demo OTP 123456 or switch to Google Pay."
            )
        }
        return resp
    }

    suspend fun createOrder(
        request: OrderCreateRequest,
        correlationId: String = newCorrelationId()
    ): BookingOrderDto = bookingMutex.withLock {
        validatePassengerInput(request.passenger)
        request.selectedSeatNumber?.let { validateSeatFormat(it) }
        val reqFingerprint = "${request.pricedOfferId}:${request.selectedSeatNumber.orEmpty()}:${request.passenger.lastName.trim().uppercase()}"

        idempotencyStore[request.idempotencyKey]?.let { existingEntry ->
            if (existingEntry.fingerprint != reqFingerprint) {
                throw BffDomainException(
                    httpStatus = 409,
                    errorCode = "IDEMPOTENCY_CONFLICT",
                    title = "Idempotency Key Reused with Different Payload",
                    detail = "Idempotency-Key '${request.idempotencyKey}' was already bound to another order request.",
                    retryable = false,
                    suggestedAction = "Generate a fresh Idempotency-Key for a new booking."
                )
            }
            val existing = existingEntry.order
            val replayTrace = recordTrace(
                correlationId,
                "PixelAir BFF",
                "IdempotencyReplay",
                "HTTP/JSON",
                200,
                1,
                "Returned idempotent order ${existing.orderId} (PNR ${existing.sabrePnr.pnrLocator}) without double-charge",
                jsonPreview("idempotencyKey" to request.idempotencyKey, "orderId" to existing.orderId)
            )
            return@withLock existing.copy(traceEvents = existing.traceEvents + replayTrace)
        }

        if (request.simulationMode == FailureSimulationMode.FARE_EXPIRED_409) {
            throw BffDomainException(
                httpStatus = 409,
                errorCode = "FARE_EXPIRED_DURING_ORDER",
                title = "Fare Guarantee Expired Before OrderCreate",
                detail = "Payment hold was NOT captured. Please re-price offer before retrying.",
                retryable = true,
                suggestedAction = "Re-run OfferPrice and resubmit."
            )
        }
        if (request.simulationMode == FailureSimulationMode.THREE_DS_DECLINED) {
            throw BffDomainException(
                httpStatus = 402,
                errorCode = "PAYMENT_AUTH_REQUIRED",
                title = "3DS Authorization Required",
                detail = "Simulated PSP authorization decline before Accelya OrderCreate.",
                retryable = true,
                suggestedAction = "Re-verify 3DS challenge."
            )
        }

        val pricedCtx = pricedCache[request.pricedOfferId]
            ?: throw BffDomainException(
                httpStatus = 404,
                errorCode = "PRICED_OFFER_MISSING",
                title = "Priced Offer Expired",
                detail = "Priced offer ${request.pricedOfferId} not found in BFF cache.",
                retryable = true,
                suggestedAction = "Return to Offer Review and refresh price."
            )

        if (!paymentGateway.consumeAuthorization(request.threeDsChallengeId, request.pspTransactionId)) {
            throw BffDomainException(
                httpStatus = 402,
                errorCode = "PAYMENT_NOT_AUTHORIZED",
                title = "Missing or Unverified 3DS Payment Authorization",
                detail = "3DS challenge ${request.threeDsChallengeId} is not verified or already consumed.",
                retryable = false,
                suggestedAction = "Complete EMV 3DS2 verification before OrderCreate."
            )
        }

        val (token, _) = sabreTokenManager.getValidToken()
        val pnrLocator = generatePnrLocator()
        val orderId = "PX-FLX-2026-${1000 + secureRandom.nextInt(9000)}"
        val syncState = when (request.simulationMode) {
            FailureSimulationMode.PSS_SYNC_DELAY -> OrderSyncState.PENDING_PSS_SYNC
            FailureSimulationMode.SCHEDULE_CHANGE -> OrderSyncState.REACCOMMODATION_REQUIRED
            else -> OrderSyncState.SYNCED
        }

        val seatToAssign = request.selectedSeatNumber?.uppercase()
            ?: if (pricedCtx.fareOption.cabin == CabinClass.BUSINESS) "1K" else "14C"

        val flightNo = pricedCtx.offer.segments.first().flightNumber
        val flightOccupied = occupiedSeatsByFlight.getOrPut(flightNo) { java.util.Collections.synchronizedSet(mutableSetOf()) }
        if (seatToAssign in flightOccupied) {
            throw BffDomainException(
                httpStatus = 409,
                errorCode = "SEAT_CONFLICT",
                title = "Selected Seat Already Occupied",
                detail = "Seat $seatToAssign on $flightNo was claimed prior to OrderCreate.",
                retryable = true,
                suggestedAction = "Pick another seat in SeatAvailability."
            )
        }
        flightOccupied.add(seatToAssign)

        val sabreMirror = sabreAdapter.createMirroredPnr(pnrLocator, syncState)
        val ancCatalog = AirportCatalog.ancillaries(request.currency).associateBy { it.code }
        val chosenAncillaries = request.ancillaryCodes.mapNotNull { ancCatalog[it] }

        val traces = mutableListOf(
            recordTrace(
                correlationId,
                "Accelya FLX ONE",
                "OrderCreate",
                "NDC 21.3",
                201,
                168,
                "Created NDC Order $orderId using guarantee ${request.fareGuaranteeToken}",
                "<IATA_OrderViewRS><OrderID>$orderId</OrderID></IATA_OrderViewRS>"
            ),
            recordTrace(
                correlationId,
                "SabreSonic PSS",
                "PSS Sync / PNR Mirror",
                "REST + EDIFACT (PCC ${token.pcc})",
                if (syncState == OrderSyncState.PENDING_PSS_SYNC) 202 else 200,
                142,
                "Mirrored NDC Order $orderId -> Sabre PNR $pnrLocator [state=$syncState]",
                jsonPreview("pnr" to pnrLocator, "eTicket" to sabreMirror.eTicketNumber, "state" to syncState.name)
            )
        )

        var order = BookingOrderDto(
            orderId = orderId,
            sabrePnr = sabreMirror,
            createdAtIso = Instant.now().toString(),
            syncState = syncState,
            passenger = request.passenger,
            segments = pricedCtx.offer.segments,
            fareFamily = pricedCtx.fareOption.familyCode,
            selectedSeat = seatToAssign,
            ancillaries = chosenAncillaries,
            totalPaid = pricedCtx.response.totalAmount,
            currency = request.currency,
            pspTransactionId = request.pspTransactionId,
            boardingPassAvailable = false,
            traceEvents = traces
        )

        if (request.simulationMode == FailureSimulationMode.SCHEDULE_CHANGE) {
            order = order.copy(reaccommodation = sabreAdapter.buildReaccommodationNotice(order))
        }

        if (pricedCtx.response.milesApplied > 0) {
            loyaltyProfile = loyaltyProfile.copy(
                redeemableMiles = (loyaltyProfile.redeemableMiles - pricedCtx.response.milesApplied).coerceAtLeast(0)
            )
        }
        loyaltyProfile = loyaltyProfile.copy(
            redeemableMiles = loyaltyProfile.redeemableMiles + pricedCtx.fareOption.milesEarned,
            tierPoints = loyaltyProfile.tierPoints + (pricedCtx.fareOption.milesEarned / 10)
        )

        ordersByOrderId[orderId] = order
        orderIdByPnr[pnrLocator] = orderId
        idempotencyStore[request.idempotencyKey] = IdempotentEntry(reqFingerprint, order)
        return@withLock order
    }

    fun listOrders(): List<BookingOrderDto> =
        ordersByOrderId.values.sortedByDescending { it.createdAtIso }

    fun retrieveOrder(reference: String, correlationId: String = newCorrelationId()): BookingOrderDto {
        val clean = reference.trim().uppercase()
        val orderId = orderIdByPnr[clean] ?: ordersByOrderId.keys.firstOrNull { it.equals(clean, ignoreCase = true) }
            ?: throw BffDomainException(
                httpStatus = 404,
                errorCode = "ORDER_NOT_FOUND",
                title = "Booking Reference Not Found",
                detail = "No Accelya Order or Sabre PNR found matching '$reference'.",
                retryable = false,
                suggestedAction = "Try OMX92K, SLL47B, or a newly booked PNR."
            )

        var order = ordersByOrderId[orderId]!!
        if (order.syncState == OrderSyncState.PENDING_PSS_SYNC) {
            val settledMirror = order.sabrePnr.copy(
                syncState = OrderSyncState.SYNCED,
                ticketStatus = "OPEN_FOR_USE (TK)",
                dcsReady = true,
                lastSyncedAtIso = Instant.now().toString()
            )
            val syncTrace = recordTrace(
                correlationId,
                "SabreSonic PSS",
                "PSS Sync Reconcile",
                "REST/JSON",
                200,
                53,
                "Sabre PNR ${settledMirror.pnrLocator} settled from PENDING_PSS_SYNC -> SYNCED",
                """{"pnr":"${settledMirror.pnrLocator}","ticketStatus":"OPEN_FOR_USE"}"""
            )
            order = order.copy(
                syncState = OrderSyncState.SYNCED,
                sabrePnr = settledMirror,
                traceEvents = order.traceEvents + syncTrace
            )
            ordersByOrderId[orderId] = order
        } else {
            val retrieveTrace = recordTrace(
                correlationId,
                "Accelya + Sabre",
                "OrderRetrieve",
                "NDC 21.3 + GetReservation",
                200,
                71,
                "Retrieved synchronized Order ${order.orderId} / PNR ${order.sabrePnr.pnrLocator}",
                """{"orderId":"${order.orderId}","pnr":"${order.sabrePnr.pnrLocator}","state":"${order.syncState}"}"""
            )
            order = order.copy(traceEvents = (order.traceEvents + retrieveTrace).takeLast(12))
            ordersByOrderId[orderId] = order
        }
        return order
    }

    suspend fun changeSeat(orderId: String, request: SeatChangeRequest, correlationId: String = newCorrelationId()): BookingOrderDto = bookingMutex.withLock {
        validateSeatFormat(request.newSeatNumber)
        val order = retrieveOrder(orderId, correlationId)
        if (order.syncState == OrderSyncState.CANCELLED) {
            throw BffDomainException(409, "ORDER_CANCELLED", "Order Cancelled", "Cannot change seat on a cancelled order.", false, "Create a new booking.")
        }
        val flightNo = order.segments.first().flightNumber
        val occupied = occupiedSeatsByFlight.getOrPut(flightNo) { java.util.Collections.synchronizedSet(mutableSetOf()) }
        val newSeat = request.newSeatNumber.trim().uppercase()
        if (newSeat in occupied && !newSeat.equals(order.selectedSeat, ignoreCase = true)) {
            throw BffDomainException(409, "SEAT_TAKEN", "Seat Unavailable", "Seat $newSeat is already occupied on $flightNo.", true, "Choose another available seat.")
        }
        order.selectedSeat?.let { occupied.remove(it) }
        occupied.add(newSeat)

        val trace = recordTrace(
            correlationId,
            "Accelya + Sabre",
            "OrderChange (Seat)",
            "NDC 21.3 + PSS Seat Sync",
            200,
            95,
            "Updated seat ${order.selectedSeat} -> $newSeat across Accelya Order & Sabre PNR ${order.sabrePnr.pnrLocator}",
            jsonPreview("orderId" to order.orderId, "newSeat" to newSeat)
        )
        val updated = order.copy(
            selectedSeat = newSeat,
            traceEvents = (order.traceEvents + trace).takeLast(12)
        )
        ordersByOrderId[order.orderId] = updated
        return@withLock updated
    }

    fun acceptReaccommodation(orderId: String, correlationId: String = newCorrelationId()): BookingOrderDto {
        val order = retrieveOrder(orderId, correlationId)
        val notice = order.reaccommodation ?: return order
        val updatedSegment = order.segments.first().copy(departureTimeIso = notice.newDepartureIso)
        val trace = recordTrace(
            correlationId,
            "Sabre + Accelya",
            "ReaccommodationConfirm",
            "PSS Sync",
            200,
            62,
            "Passenger accepted schedule shift to ${notice.newDepartureIso} (Gate ${notice.newGate})",
            """{"pnr":"${order.sabrePnr.pnrLocator}","accepted":true}"""
        )
        val updated = order.copy(
            syncState = OrderSyncState.SYNCED,
            sabrePnr = order.sabrePnr.copy(syncState = OrderSyncState.SYNCED, dcsReady = true),
            segments = listOf(updatedSegment),
            reaccommodation = notice.copy(accepted = true),
            traceEvents = (order.traceEvents + trace).takeLast(12)
        )
        ordersByOrderId[order.orderId] = updated
        return updated
    }

    fun cancelOrder(orderId: String, correlationId: String = newCorrelationId()): OrderCancelResponse {
        val order = retrieveOrder(orderId, correlationId)
        val refundable = order.fareFamily == FareFamilyCode.ECONOMY_FLEX || order.fareFamily == FareFamilyCode.BUSINESS_SUITE || order.fareFamily == FareFamilyCode.BUSINESS_LITE
        val penalty = if (refundable) 0.0 else AirportCatalog.convertFromOmr(25.0, order.currency)
        val refund = (order.totalPaid - penalty).coerceAtLeast(0.0)
        val flightNo = order.segments.first().flightNumber
        order.selectedSeat?.let { occupiedSeatsByFlight[flightNo]?.remove(it) }

        val trace = recordTrace(
            correlationId,
            "Accelya + Sabre",
            "OrderCancel + PNR Cancel",
            "NDC 21.3 + Sabre XI",
            200,
            131,
            "Cancelled Order ${order.orderId} & Sabre PNR ${order.sabrePnr.pnrLocator}; refund=$refund ${order.currency}",
            """{"orderId":"${order.orderId}","refund":$refund,"penalty":$penalty}"""
        )
        val cancelled = order.copy(
            syncState = OrderSyncState.CANCELLED,
            sabrePnr = order.sabrePnr.copy(syncState = OrderSyncState.CANCELLED, ticketStatus = "VOID/REFUNDED", dcsReady = false),
            traceEvents = (order.traceEvents + trace).takeLast(12)
        )
        ordersByOrderId[order.orderId] = cancelled

        return OrderCancelResponse(
            orderId = order.orderId,
            pnrLocator = order.sabrePnr.pnrLocator,
            status = OrderSyncState.CANCELLED,
            refundableAmount = refund,
            penaltyAmount = penalty,
            currency = order.currency,
            refundReference = "RFND-${order.sabrePnr.pnrLocator}-${System.currentTimeMillis() % 10000}",
            traceEvents = listOf(trace)
        )
    }

    fun checkIn(request: CheckInRequest, correlationId: String = newCorrelationId()): BoardingPassDto {
        if (!request.dangerousGoodsAcknowledged) {
            throw BffDomainException(
                httpStatus = 400,
                errorCode = "DG_ACK_REQUIRED",
                title = "Dangerous Goods Declaration Required",
                detail = "Passenger must acknowledge IATA dangerous goods restrictions before DCS check-in.",
                retryable = false,
                suggestedAction = "Check the dangerous goods declaration box."
            )
        }
        val order = retrieveOrder(request.pnrLocator.ifBlank { request.orderId }, correlationId)
        if (!order.passenger.lastName.equals(request.passengerLastName.trim(), ignoreCase = true)) {
            throw BffDomainException(
                httpStatus = 403,
                errorCode = "PASSENGER_NAME_MISMATCH",
                title = "Passenger Name Verification Failed",
                detail = "Last name does not match Sabre PNR ${order.sabrePnr.pnrLocator}.",
                retryable = false,
                suggestedAction = "Verify that the surname matches your e-ticket / PNR."
            )
        }
        if (order.syncState == OrderSyncState.CANCELLED) {
            throw BffDomainException(409, "ORDER_CANCELLED", "Cannot Check In", "This booking has been cancelled.", false, "Use an active PNR.")
        }
        if (order.syncState == OrderSyncState.REACCOMMODATION_REQUIRED && order.reaccommodation?.accepted == false) {
            throw BffDomainException(
                httpStatus = 409,
                errorCode = "REACCOMMODATION_PENDING",
                title = "Confirm Schedule Change Before Check-In",
                detail = "Sabre PSS flagged an unconfirmed schedule change on ${order.sabrePnr.pnrLocator}.",
                retryable = true,
                suggestedAction = "Accept the schedule change notice first."
            )
        }

        val pass = sabreAdapter.performDcsCheckIn(order, request, sequenceCounter.incrementAndGet())
        val trace = recordTrace(
            correlationId,
            "SabreSonic DCS",
            "ACS_CheckIn + BCBP",
            "Sabre REST",
            200,
            108,
            "Issued boarding pass ${pass.passId} (Seq ${pass.sequenceNumber}, Gate ${pass.gate}, Bag ${pass.bagTagNumber ?: "Carry-on"})",
            """{"bcbp":"${pass.bcbpPayload}","bagTag":"${pass.bagTagNumber}"}"""
        )
        val passWithTrace = pass.copy(traceEvents = listOf(trace))
        boardingPassesByOrder[order.orderId] = passWithTrace
        ordersByOrderId[order.orderId] = order.copy(
            syncState = OrderSyncState.CHECKED_IN,
            sabrePnr = order.sabrePnr.copy(syncState = OrderSyncState.CHECKED_IN),
            boardingPassAvailable = true,
            traceEvents = (order.traceEvents + trace).takeLast(12)
        )
        return passWithTrace
    }

    fun getGoogleWalletPass(orderId: String): GoogleWalletPassResponse {
        val pass = boardingPassesByOrder[orderId]
            ?: throw BffDomainException(404, "BOARDING_PASS_NOT_ISSUED", "Boarding Pass Required", "Complete Sabre DCS check-in before generating a Google Wallet pass.", false, "Check in first.")
        return walletJwtBuilder.buildPass(pass)
    }

    fun loginLoyalty(request: LoyaltyLoginRequest): LoyaltyProfileDto {
        if (request.membershipNumber.isBlank() || request.passcode.length < 4) {
            throw BffDomainException(401, "INVALID_LOYALTY_CREDENTIALS", "Invalid Sindbad / SkyRewards Credentials", "Enter membership ID (e.g. PX-8840129) and 4+ digit PIN.", true, "Use demo ID PX-8840129 with PIN 2026.")
        }
        return loyaltyProfile.copy(membershipNumber = request.membershipNumber.uppercase())
    }

    fun getLoyaltyProfile(): LoyaltyProfileDto = loyaltyProfile

    fun getRecentTraces(): List<BffTraceEventDto> = traceBuffer.toList()

    private fun recordTrace(
        correlationId: String,
        system: String,
        operation: String,
        protocol: String,
        statusCode: Int,
        latencyMs: Long,
        summary: String,
        preview: String
    ): BffTraceEventDto {
        val event = BffTraceEventDto(
            timestampIso = Instant.now().toString(),
            correlationId = correlationId,
            upstreamSystem = system,
            operation = operation,
            protocol = protocol,
            statusCode = statusCode,
            latencyMs = latencyMs,
            summary = summary,
            payloadPreview = preview
        )
        traceBuffer.addFirst(event)
        while (traceBuffer.size > 40) {
            traceBuffer.pollLast()
        }
        return event
    }

    private fun generatePnrLocator(): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        return (1..6).map { chars[secureRandom.nextInt(chars.length)] }.joinToString("")
    }

    private fun validatePassengerInput(passenger: PassengerInputDto) {
        if (passenger.firstName.trim().isEmpty() || passenger.lastName.trim().isEmpty()) {
            throw BffDomainException(400, "INVALID_PASSENGER", "Invalid Passenger Name", "First and last name are required.", false, "Provide passenger first and last name.")
        }
        if (passenger.passportNumber.trim().length < 4) {
            throw BffDomainException(400, "INVALID_PASSPORT", "Invalid Passport / ID", "Passport or national ID must be at least 4 characters.", false, "Provide a valid document number.")
        }
    }

    private fun validateSeatFormat(seatNumber: String) {
        val normalized = seatNumber.trim().uppercase()
        if (!normalized.matches(Regex("^[0-9]{1,2}[A-K]$"))) {
            throw BffDomainException(400, "INVALID_SEAT", "Invalid Seat Number", "Seat '$seatNumber' does not match IATA row/column format.", false, "Select a seat from SeatAvailability.")
        }
    }

    private fun jsonPreview(vararg pairs: Pair<String, String>): String {
        val obj = buildJsonObject {
            pairs.forEach { (k, v) -> put(k, v) }
        }
        return jsonCodec.encodeToString(obj)
    }

    private fun newCorrelationId(): String = "COR-${UUID.randomUUID().toString().take(8).uppercase()}"

    private fun loadResource(path: String): String {
        val stream = this::class.java.getResourceAsStream(path)
            ?: error("Missing BFF fixture resource: $path")
        return stream.bufferedReader().use { it.readText() }
    }
}
