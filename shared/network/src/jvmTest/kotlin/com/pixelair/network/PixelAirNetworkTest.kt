package com.pixelair.network

import com.pixelair.contract.*
import com.pixelair.database.DatabaseDriverFactory
import com.pixelair.database.OfflineBookingCache
import com.pixelair.domain.AirlineResult
import com.pixelair.domain.DataProvenance
import com.pixelair.domain.TransportMode
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class PixelAirNetworkTest {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun mockEngineParsesStructuredBffConflictErrorOnExpiredOffer() = runTest {
        val mockEngine = MockEngine { request ->
            assertTrue(request.headers.contains("X-Correlation-Id"))
            respond(
                content = json.encodeToString(
                    BffErrorDto(
                        errorCode = "NDC_OFFER_EXPIRED",
                        httpStatus = 409,
                        title = "NDC Offer Expired",
                        detail = "OfferTimeLimitExceeded",
                        retryable = true,
                        correlationId = "COR-TEST",
                        suggestedAction = "Refresh search."
                    )
                ),
                status = HttpStatusCode.Conflict,
                headers = headersOf(HttpHeaders.ContentType, "application/json")
            )
        }

        val apiClient = PixelAirBffApiClient(engine = mockEngine, baseUrl = "https://api.pixelair.example")
        val cache = OfflineBookingCache(DatabaseDriverFactory(inMemory = true))
        val repo = AirlineBookingRepositoryImpl(apiClient, cache, dispatcher = StandardTestDispatcher(testScheduler))
        repo.setTransportMode(TransportMode.LIVE_BFF_HTTP)

        val result = repo.priceOffer(OfferPriceRequest("OFFER-1", "OI-1"))
        val failure = assertIs<AirlineResult.Failure>(result)
        assertEquals(409, failure.error.httpStatus)
        assertEquals("NDC_OFFER_EXPIRED", failure.error.errorCode)
    }

    @Test
    fun retrieveOrderFallsBackToOfflineSqlDelightCacheWhenNetworkIsDownInLiveMode() = runTest {
        val mct = AirportDto("MCT", "Muscat", "مسقط", "Muscat Intl", "مطار مسقط", "Oman", "عمان")
        val lhr = AirportDto("LHR", "London", "لندن", "Heathrow", "هيثرو", "UK", "بريطانيا")
        val offlineOrder = BookingOrderDto(
            orderId = "PX-FLX-OFFLINE",
            sabrePnr = SabrePnrMirrorDto("OFF99Z", "SabreSonic", OrderSyncState.SYNCED, "910-1234567890", "TK", true, "2026-12-08T00:00:00Z"),
            createdAtIso = "2026-12-08T00:00:00Z",
            syncState = OrderSyncState.SYNCED,
            passenger = PassengerInputDto("P1", "Mr", "Omar", "Al Harthy", "ADT", "o@p.com", "+968", "N1", "OM"),
            segments = listOf(FlightSegmentDto("S1", "PX", "PX101", "B789", mct, lhr, "2026-12-20T08:15:00", "2026-12-20T13:05:00", 470, "T1", "T4")),
            fareFamily = FareFamilyCode.ECONOMY_FLEX,
            selectedSeat = "12A",
            ancillaries = emptyList(),
            totalPaid = 240.5,
            currency = CurrencyCode.OMR,
            pspTransactionId = "PSP-1",
            boardingPassAvailable = false
        )

        val cache = OfflineBookingCache(DatabaseDriverFactory(inMemory = true))
        cache.saveOrder(offlineOrder)

        val failingEngine = MockEngine { error("Airplane mode") }
        val repo = AirlineBookingRepositoryImpl(PixelAirBffApiClient(failingEngine), cache, dispatcher = StandardTestDispatcher(testScheduler))
        repo.setTransportMode(TransportMode.LIVE_BFF_HTTP)

        val result = repo.retrieveOrder("OFF99Z")
        val success = assertIs<AirlineResult.Success<BookingOrderDto>>(result)
        assertEquals(DataProvenance.OFFLINE_SQLDELIGHT_CACHE, success.provenance)
        assertEquals("PX-FLX-OFFLINE", success.data.orderId)
    }
}
