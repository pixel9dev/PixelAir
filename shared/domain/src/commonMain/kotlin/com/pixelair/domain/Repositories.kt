package com.pixelair.domain

import com.pixelair.contract.*
import kotlinx.coroutines.flow.Flow

interface AirlineBookingRepository {
    val transportSnapshot: Flow<TransportSnapshot>

    fun setTransportMode(mode: TransportMode)

    suspend fun getAirports(): AirlineResult<List<AirportDto>>

    suspend fun searchFlights(request: AirShoppingRequest): AirlineResult<AirShoppingResponse>

    suspend fun getSeatMap(offerId: String, currency: CurrencyCode): AirlineResult<SeatMapResponse>

    suspend fun priceOffer(request: OfferPriceRequest): AirlineResult<OfferPriceResponse>

    suspend fun initiateThreeDs(request: ThreeDsInitRequest): AirlineResult<ThreeDsInitResponse>

    suspend fun verifyThreeDs(request: ThreeDsVerifyRequest): AirlineResult<ThreeDsVerifyResponse>

    suspend fun createOrder(request: OrderCreateRequest): AirlineResult<BookingOrderDto>

    suspend fun listOrders(): AirlineResult<List<BookingOrderDto>>

    suspend fun retrieveOrder(reference: String): AirlineResult<BookingOrderDto>

    suspend fun changeSeat(orderId: String, newSeatNumber: String): AirlineResult<BookingOrderDto>

    suspend fun acceptReaccommodation(orderId: String): AirlineResult<BookingOrderDto>

    suspend fun cancelOrder(orderId: String): AirlineResult<OrderCancelResponse>

    suspend fun checkIn(request: CheckInRequest): AirlineResult<BoardingPassDto>

    suspend fun getCachedBoardingPass(orderId: String): BoardingPassDto?

    suspend fun getGoogleWalletPass(passId: String, orderId: String): AirlineResult<GoogleWalletPassResponse>

    suspend fun getRecentTraces(): List<BffTraceEventDto>

    suspend fun getRecentSearchRoutes(): List<Pair<String, String>>
}

interface LoyaltyRepository {
    suspend fun login(membershipNumber: String, passcode: String): AirlineResult<LoyaltyProfileDto>
    suspend fun getProfile(): AirlineResult<LoyaltyProfileDto>
}
