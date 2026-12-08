package com.pixelair.domain

import com.pixelair.contract.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class DomainUseCaseTest {

    @Test
    fun searchFlightsRejectsIdenticalOriginAndDestinationLocally() = runTest {
        val useCase = SearchFlightsUseCase(FakeBookingRepository())
        val result = useCase(
            AirShoppingRequest(
                origin = "MCT",
                destination = "MCT",
                departureDate = "2026-12-20"
            )
        )
        val failure = assertIs<AirlineResult.Failure>(result)
        assertEquals("INVALID_ROUTE", failure.error.errorCode)
    }

    @Test
    fun barcodeMatrixGeneratorProducesSymmetricFinderCorners() {
        val matrix = BarcodeMatrixGenerator.generateMatrix("M1AL HARTHY/OMAR        EOMX92K MCTLHRPX 0101 342J002A0042 100")
        assertEquals(21, matrix.size)
        assertTrue(matrix[0][0])
        assertTrue(matrix[3][3])
        assertTrue(matrix[0][20])
        assertTrue(matrix[20][0])
    }

    private class FakeBookingRepository : AirlineBookingRepository {
        override val transportSnapshot: Flow<TransportSnapshot> = MutableStateFlow(TransportSnapshot())
        override fun setTransportMode(mode: TransportMode) {}
        override suspend fun getAirports() = error("unused")
        override suspend fun searchFlights(request: AirShoppingRequest) = error("should not call remote on invalid OD")
        override suspend fun getSeatMap(offerId: String, currency: CurrencyCode) = error("unused")
        override suspend fun priceOffer(request: OfferPriceRequest) = error("unused")
        override suspend fun initiateThreeDs(request: ThreeDsInitRequest) = error("unused")
        override suspend fun verifyThreeDs(request: ThreeDsVerifyRequest) = error("unused")
        override suspend fun createOrder(request: OrderCreateRequest) = error("unused")
        override suspend fun listOrders() = error("unused")
        override suspend fun retrieveOrder(reference: String) = error("unused")
        override suspend fun changeSeat(orderId: String, newSeatNumber: String) = error("unused")
        override suspend fun acceptReaccommodation(orderId: String) = error("unused")
        override suspend fun cancelOrder(orderId: String) = error("unused")
        override suspend fun checkIn(request: CheckInRequest) = error("unused")
        override suspend fun getCachedBoardingPass(orderId: String): BoardingPassDto? = null
        override suspend fun getGoogleWalletPass(passId: String, orderId: String) = error("unused")
        override suspend fun getRecentTraces() = emptyList<BffTraceEventDto>()
        override suspend fun getRecentSearchRoutes() = emptyList<Pair<String, String>>()
    }
}
