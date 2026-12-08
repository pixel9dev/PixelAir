package com.pixelair.presentation.state

import com.pixelair.contract.*
import com.pixelair.domain.*
import com.pixelair.presentation.PlatformIntegrationBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.random.Random

enum class PixelAirTab {
    BOOK,
    TRIPS,
    LOYALTY,
    ARCHITECTURE
}

enum class BookStage {
    SEARCH_AND_OFFERS,
    SEAT_AND_ANCILLARIES,
    CHECKOUT,
    CONFIRMED
}

data class PixelAirUiState(
    val language: AppLanguage = AppLanguage.EN,
    val currency: CurrencyCode = CurrencyCode.OMR,
    val activeTab: PixelAirTab = PixelAirTab.BOOK,
    val bookStage: BookStage = BookStage.SEARCH_AND_OFFERS,
    val isLoading: Boolean = false,
    val error: BffErrorDto? = null,
    val infoBanner: String? = null,
    val transportSnapshot: TransportSnapshot = TransportSnapshot(),
    val simulationMode: FailureSimulationMode = FailureSimulationMode.NONE,

    // Airports & Search
    val airports: List<AirportDto> = emptyList(),
    val originCode: String = "MCT",
    val destinationCode: String = "LHR",
    val departureDate: String = "2026-12-22",
    val passengers: Int = 1,
    val cabinFilter: CabinClass? = null,
    val recentRoutes: List<Pair<String, String>> = emptyList(),
    val offers: List<FlightOfferDto> = emptyList(),
    val availableAncillaries: List<AncillaryOptionDto> = emptyList(),

    // Selection & Booking Flow
    val selectedOffer: FlightOfferDto? = null,
    val selectedFare: FareOptionDto? = null,
    val seatMap: SeatMapResponse? = null,
    val selectedSeatNumber: String? = null,
    val selectedAncillaryCodes: Set<String> = emptySet(),
    val applyMilesDiscount: Boolean = false,
    val pricedOffer: OfferPriceResponse? = null,
    val passengerInput: PassengerInputDto = PassengerInputDto(
        title = "Mr",
        firstName = "Omar",
        lastName = "Al Harthy",
        email = "omar.alharthy@pixelair.example",
        phone = "+96891234567",
        passportNumber = "N09841234",
        nationality = "OM",
        loyaltyNumber = "PX-8840129"
    ),
    val selectedPaymentMethod: PaymentMethodType = PaymentMethodType.CARD_3DS,
    val pendingThreeDs: ThreeDsInitResponse? = null,
    val pendingIdempotencyKey: String = "IDEM-INIT",
    val confirmedOrder: BookingOrderDto? = null,

    // Manage My Booking & DCS Check-in
    val trips: List<BookingOrderDto> = emptyList(),
    val lookupQuery: String = "OMX92K",
    val activeTrip: BookingOrderDto? = null,
    val activeSeatChangeMap: SeatMapResponse? = null,
    val activeBoardingPass: BoardingPassDto? = null,
    val cancelResult: OrderCancelResponse? = null,
    val walletPassPreview: GoogleWalletPassResponse? = null,
    val walletBannerMessage: String = "",

    // Loyalty
    val loyaltySignedIn: Boolean = true,
    val loyaltyProfile: LoyaltyProfileDto? = null,

    // Diagnostics
    val showTraceModal: Boolean = false,
    val traces: List<BffTraceEventDto> = emptyList()
)

class PixelAirStore(
    private val bookingRepository: AirlineBookingRepository,
    private val loyaltyRepository: LoyaltyRepository,
    private val searchFlightsUseCase: SearchFlightsUseCase,
    private val checkoutOrderUseCase: CheckoutOrderUseCase,
    private val platformBridge: PlatformIntegrationBridge,
    private val scope: CoroutineScope
) {
    private val _state = MutableStateFlow(PixelAirUiState())
    val state: StateFlow<PixelAirUiState> = _state.asStateFlow()
    private var searchJob: Job? = null
    private var seatMapJob: Job? = null

    init {
        scope.launch {
            bookingRepository.transportSnapshot.collect { snap ->
                _state.update { it.copy(transportSnapshot = snap) }
            }
        }
        bootstrapInitialData()
    }

    private fun bootstrapInitialData() {
        scope.launch {
            coroutineScope {
                launch {
                    val airportsRes = bookingRepository.getAirports()
                    if (airportsRes is AirlineResult.Success) {
                        _state.update { it.copy(airports = airportsRes.data) }
                    }
                }
                launch { refreshTrips() }
                launch { refreshLoyalty() }
                launch { searchFlightsInternal() }
            }
            refreshTraces()
        }
    }

    fun selectTab(tab: PixelAirTab) {
        _state.update { it.copy(activeTab = tab, error = null) }
        if (tab == PixelAirTab.TRIPS) {
            scope.launch { refreshTrips() }
        } else if (tab == PixelAirTab.ARCHITECTURE) {
            scope.launch { refreshTraces() }
        }
    }

    fun toggleLanguage() {
        _state.update {
            val next = if (it.language == AppLanguage.EN) AppLanguage.AR else AppLanguage.EN
            it.copy(language = next)
        }
    }

    fun setCurrency(currency: CurrencyCode) {
        _state.update { it.copy(currency = currency) }
        searchFlights()
    }

    fun setOrigin(code: String) = _state.update { it.copy(originCode = code) }

    fun setDestination(code: String) = _state.update { it.copy(destinationCode = code) }

    fun swapAirports() {
        _state.update { it.copy(originCode = it.destinationCode, destinationCode = it.originCode) }
    }

    fun setDepartureDate(date: String) = _state.update { it.copy(departureDate = date) }

    fun setPassengers(count: Int) = _state.update { it.copy(passengers = count.coerceIn(1, 4)) }

    fun setCabinFilter(cabin: CabinClass?) {
        _state.update { it.copy(cabinFilter = cabin) }
        searchFlights()
    }

    fun applyRecentRoute(origin: String, destination: String) {
        _state.update { it.copy(originCode = origin, destinationCode = destination) }
        searchFlights()
    }

    fun searchFlights() {
        searchJob?.cancel()
        searchJob = scope.launch { searchFlightsInternal() }
    }

    private suspend fun searchFlightsInternal() {
        val current = _state.value
        _state.update { it.copy(isLoading = true, error = null, bookStage = BookStage.SEARCH_AND_OFFERS) }
        val res = searchFlightsUseCase(
            AirShoppingRequest(
                origin = current.originCode,
                destination = current.destinationCode,
                departureDate = current.departureDate,
                passengers = current.passengers,
                cabinPreference = current.cabinFilter,
                currency = current.currency,
                includeMilesPricing = true,
                loyaltyTier = current.loyaltyProfile?.tier
            )
        )
        val recent = bookingRepository.getRecentSearchRoutes()
        when (res) {
            is AirlineResult.Success -> {
                _state.update {
                    it.copy(
                        isLoading = false,
                        offers = res.data.offers,
                        availableAncillaries = res.data.ancillaries,
                        recentRoutes = recent
                    )
                }
            }
            is AirlineResult.Failure -> {
                _state.update { it.copy(isLoading = false, error = res.error) }
            }
        }
        refreshTraces()
    }

    fun selectOfferAndFare(offer: FlightOfferDto, fare: FareOptionDto) {
        seatMapJob?.cancel()
        seatMapJob = scope.launch {
            _state.update {
                it.copy(
                    isLoading = true,
                    error = null,
                    selectedOffer = offer,
                    selectedFare = fare,
                    selectedSeatNumber = null,
                    selectedAncillaryCodes = emptySet(),
                    pricedOffer = null
                )
            }
            when (val seatRes = bookingRepository.getSeatMap(offer.offerId, _state.value.currency)) {
                is AirlineResult.Success -> {
                    _state.update {
                        it.copy(
                            isLoading = false,
                            seatMap = seatRes.data,
                            bookStage = BookStage.SEAT_AND_ANCILLARIES
                        )
                    }
                }
                is AirlineResult.Failure -> {
                    _state.update { it.copy(isLoading = false, error = seatRes.error) }
                }
            }
            refreshTraces()
        }
    }

    fun selectSeat(seat: SeatDto) {
        if (seat.status == SeatAvailabilityStatus.OCCUPIED || seat.status == SeatAvailabilityStatus.BLOCKED) return
        _state.update { it.copy(selectedSeatNumber = seat.seatNumber) }
    }

    fun toggleAncillary(code: String) {
        _state.update { st ->
            val next = if (code in st.selectedAncillaryCodes) {
                st.selectedAncillaryCodes - code
            } else {
                st.selectedAncillaryCodes + code
            }
            st.copy(selectedAncillaryCodes = next)
        }
    }

    fun backToSearch() = _state.update { it.copy(bookStage = BookStage.SEARCH_AND_OFFERS, error = null) }

    fun backToSeatSelection() = _state.update { it.copy(bookStage = BookStage.SEAT_AND_ANCILLARIES, error = null) }

    fun proceedToCheckout() {
        val current = _state.value
        val offer = current.selectedOffer ?: return
        val fare = current.selectedFare ?: return
        scope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            val priceRes = bookingRepository.priceOffer(
                OfferPriceRequest(
                    offerId = offer.offerId,
                    offerItemId = fare.offerItemId,
                    selectedSeatNumber = current.selectedSeatNumber,
                    ancillaryCodes = current.selectedAncillaryCodes.toList(),
                    applyMilesDiscount = current.applyMilesDiscount,
                    loyaltyNumber = current.loyaltyProfile?.membershipNumber,
                    currency = current.currency,
                    simulationMode = current.simulationMode
                )
            )
            when (priceRes) {
                is AirlineResult.Success -> {
                    _state.update {
                        it.copy(
                            isLoading = false,
                            pricedOffer = priceRes.data,
                            pendingIdempotencyKey = "IDEM-${Random.nextInt(100000, 999999)}",
                            bookStage = BookStage.CHECKOUT
                        )
                    }
                }
                is AirlineResult.Failure -> {
                    _state.update { it.copy(isLoading = false, error = priceRes.error) }
                }
            }
            refreshTraces()
        }
    }

    fun toggleApplyMilesDiscount(enabled: Boolean) {
        _state.update { it.copy(applyMilesDiscount = enabled) }
        if (_state.value.bookStage == BookStage.CHECKOUT) {
            proceedToCheckout()
        }
    }

    fun updatePassenger(transform: (PassengerInputDto) -> PassengerInputDto) {
        _state.update { it.copy(passengerInput = transform(it.passengerInput)) }
    }

    fun selectPaymentMethod(method: PaymentMethodType) {
        _state.update { it.copy(selectedPaymentMethod = method) }
    }

    fun startPaymentAuthorization() {
        val current = _state.value
        val priced = current.pricedOffer ?: return
        val pax = current.passengerInput
        if (pax.firstName.isBlank() || pax.lastName.isBlank() || pax.passportNumber.trim().length < 4) {
            _state.update {
                it.copy(
                    error = BffErrorDto(
                        errorCode = "INVALID_PASSENGER_FORM",
                        httpStatus = 400,
                        title = "Complete Passenger Details",
                        detail = "First name, last name, and passport/ID (min 4 chars) are required.",
                        retryable = false,
                        correlationId = "LOCAL-CHECK",
                        suggestedAction = "Fill in passenger information before 3DS verification."
                    )
                )
            }
            return
        }
        scope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            val initRes = bookingRepository.initiateThreeDs(
                ThreeDsInitRequest(
                    pricedOfferId = priced.pricedOfferId,
                    amount = priced.totalAmount,
                    currency = priced.currency,
                    paymentMethod = current.selectedPaymentMethod
                )
            )
            when (initRes) {
                is AirlineResult.Failure -> _state.update { it.copy(isLoading = false, error = initRes.error) }
                is AirlineResult.Success -> {
                    if (current.selectedPaymentMethod == PaymentMethodType.GOOGLE_PAY) {
                        val gpayToken = platformBridge.requestGooglePayToken() ?: "GPAY_BIOMETRIC_OK"
                        completeOrderCreation(initRes.data.challengeId, gpayToken)
                    } else {
                        _state.update { it.copy(isLoading = false, pendingThreeDs = initRes.data) }
                    }
                }
            }
        }
    }

    fun dismissThreeDs() = _state.update { it.copy(pendingThreeDs = null) }

    fun submitThreeDsOtp(otp: String) {
        val challenge = _state.value.pendingThreeDs ?: return
        _state.update { it.copy(pendingThreeDs = null, isLoading = true, error = null) }
        scope.launch {
            completeOrderCreation(challenge.challengeId, otp)
        }
    }

    private suspend fun completeOrderCreation(challengeId: String, otpOrToken: String) {
        val current = _state.value
        val offer = current.selectedOffer ?: return
        val priced = current.pricedOffer ?: return
        val orderRes = checkoutOrderUseCase.verifyAndCreateOrder(
            offerId = offer.offerId,
            pricedOffer = priced,
            passenger = current.passengerInput,
            selectedSeatNumber = current.selectedSeatNumber,
            ancillaryCodes = current.selectedAncillaryCodes.toList(),
            paymentMethod = current.selectedPaymentMethod,
            threeDsChallengeId = challengeId,
            otpOrToken = otpOrToken,
            idempotencyKey = current.pendingIdempotencyKey,
            simulationMode = current.simulationMode
        )
        when (orderRes) {
            is AirlineResult.Success -> {
                _state.update {
                    it.copy(
                        isLoading = false,
                        confirmedOrder = orderRes.data,
                        activeTrip = orderRes.data,
                        lookupQuery = orderRes.data.sabrePnr.pnrLocator,
                        bookStage = BookStage.CONFIRMED
                    )
                }
                refreshTrips()
                refreshLoyalty()
            }
            is AirlineResult.Failure -> {
                _state.update { it.copy(isLoading = false, error = orderRes.error) }
            }
        }
        refreshTraces()
    }

    fun openConfirmedInTrips() {
        val order = _state.value.confirmedOrder
        _state.update {
            it.copy(
                activeTab = PixelAirTab.TRIPS,
                activeTrip = order,
                lookupQuery = order?.sabrePnr?.pnrLocator ?: it.lookupQuery
            )
        }
    }

    fun openDeepLinkReference(reference: String) {
        _state.update {
            it.copy(
                activeTab = PixelAirTab.TRIPS,
                lookupQuery = reference.uppercase()
            )
        }
        retrieveOrder(reference)
    }

    fun setLookupQuery(q: String) = _state.update { it.copy(lookupQuery = q) }

    fun retrieveOrder(reference: String = _state.value.lookupQuery) {
        scope.launch {
            _state.update { it.copy(isLoading = true, error = null, cancelResult = null, activeSeatChangeMap = null) }
            when (val res = bookingRepository.retrieveOrder(reference)) {
                is AirlineResult.Success -> {
                    val cachedPass = bookingRepository.getCachedBoardingPass(res.data.orderId)
                    _state.update {
                        it.copy(
                            isLoading = false,
                            activeTrip = res.data,
                            activeBoardingPass = cachedPass,
                            lookupQuery = res.data.sabrePnr.pnrLocator
                        )
                    }
                    refreshTrips()
                }
                is AirlineResult.Failure -> {
                    _state.update { it.copy(isLoading = false, error = res.error) }
                }
            }
            refreshTraces()
        }
    }

    fun openTrip(order: BookingOrderDto) {
        scope.launch {
            val cachedPass = bookingRepository.getCachedBoardingPass(order.orderId)
            _state.update {
                it.copy(
                    activeTrip = order,
                    lookupQuery = order.sabrePnr.pnrLocator,
                    activeBoardingPass = cachedPass,
                    activeSeatChangeMap = null,
                    cancelResult = null
                )
            }
        }
    }

    fun loadSeatMapForExistingTrip() {
        val trip = _state.value.activeTrip ?: return
        scope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            val offerId = "OFFER-${trip.segments.first().flightNumber}-${trip.segments.first().origin.code}-${trip.segments.first().destination.code}"
            when (val res = bookingRepository.getSeatMap(offerId, trip.currency)) {
                is AirlineResult.Success -> _state.update { it.copy(isLoading = false, activeSeatChangeMap = res.data) }
                is AirlineResult.Failure -> _state.update { it.copy(isLoading = false, error = res.error) }
            }
        }
    }

    fun changeExistingSeat(newSeat: SeatDto) {
        val trip = _state.value.activeTrip ?: return
        if (newSeat.status == SeatAvailabilityStatus.OCCUPIED) return
        scope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            when (val res = bookingRepository.changeSeat(trip.orderId, newSeat.seatNumber)) {
                is AirlineResult.Success -> {
                    _state.update {
                        it.copy(
                            isLoading = false,
                            activeTrip = res.data,
                            activeSeatChangeMap = null,
                            infoBanner = "Seat updated to ${newSeat.seatNumber} (Accelya OrderChange + Sabre PSS)"
                        )
                    }
                    refreshTrips()
                }
                is AirlineResult.Failure -> _state.update { it.copy(isLoading = false, error = res.error) }
            }
            refreshTraces()
        }
    }

    fun acceptScheduleChange() {
        val trip = _state.value.activeTrip ?: return
        scope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            when (val res = bookingRepository.acceptReaccommodation(trip.orderId)) {
                is AirlineResult.Success -> {
                    _state.update {
                        it.copy(
                            isLoading = false,
                            activeTrip = res.data,
                            infoBanner = "Schedule change confirmed across Accelya & Sabre PSS"
                        )
                    }
                    refreshTrips()
                }
                is AirlineResult.Failure -> _state.update { it.copy(isLoading = false, error = res.error) }
            }
            refreshTraces()
        }
    }

    fun performCheckIn(lastName: String, dgAccepted: Boolean, bagCount: Int) {
        val trip = _state.value.activeTrip ?: return
        scope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            val res = bookingRepository.checkIn(
                CheckInRequest(
                    orderId = trip.orderId,
                    pnrLocator = trip.sabrePnr.pnrLocator,
                    passengerLastName = lastName,
                    dangerousGoodsAcknowledged = dgAccepted,
                    bagCount = bagCount
                )
            )
            when (res) {
                is AirlineResult.Success -> {
                    _state.update {
                        it.copy(
                            isLoading = false,
                            activeBoardingPass = res.data
                        )
                    }
                    retrieveOrder(trip.sabrePnr.pnrLocator)
                }
                is AirlineResult.Failure -> _state.update { it.copy(isLoading = false, error = res.error) }
            }
            refreshTraces()
        }
    }

    fun cancelActiveTrip() {
        val trip = _state.value.activeTrip ?: return
        scope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            when (val res = bookingRepository.cancelOrder(trip.orderId)) {
                is AirlineResult.Success -> {
                    _state.update {
                        it.copy(
                            isLoading = false,
                            cancelResult = res.data,
                            activeBoardingPass = null
                        )
                    }
                    retrieveOrder(trip.orderId)
                }
                is AirlineResult.Failure -> _state.update { it.copy(isLoading = false, error = res.error) }
            }
            refreshTraces()
        }
    }

    fun saveBoardingPassToGoogleWallet() {
        val pass = _state.value.activeBoardingPass ?: return
        scope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            when (val res = bookingRepository.getGoogleWalletPass(pass.passId, pass.orderId)) {
                is AirlineResult.Success -> {
                    val outcome = platformBridge.saveToGoogleWallet(res.data)
                    val msg = if (_state.value.language == AppLanguage.AR) outcome.messageAr else outcome.messageEn
                    _state.update {
                        it.copy(
                            isLoading = false,
                            walletPassPreview = res.data,
                            walletBannerMessage = msg
                        )
                    }
                }
                is AirlineResult.Failure -> _state.update { it.copy(isLoading = false, error = res.error) }
            }
        }
    }

    fun dismissWalletPreview() = _state.update { it.copy(walletPassPreview = null) }

    fun signInLoyalty(membershipId: String, passcode: String) {
        scope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            when (val res = loyaltyRepository.login(membershipId, passcode)) {
                is AirlineResult.Success -> _state.update { it.copy(isLoading = false, loyaltySignedIn = true, loyaltyProfile = res.data) }
                is AirlineResult.Failure -> _state.update { it.copy(isLoading = false, error = res.error) }
            }
        }
    }

    fun signOutLoyalty() = _state.update { it.copy(loyaltySignedIn = false) }

    fun setTransportMode(mode: TransportMode) {
        bookingRepository.setTransportMode(mode)
        scope.launch { refreshTraces() }
    }

    fun setSimulationMode(mode: FailureSimulationMode) {
        _state.update { it.copy(simulationMode = mode) }
    }

    fun openTraceModal() {
        scope.launch {
            refreshTraces()
            _state.update { it.copy(showTraceModal = true) }
        }
    }

    fun dismissTraceModal() = _state.update { it.copy(showTraceModal = false) }

    fun clearError() = _state.update { it.copy(error = null) }

    fun clearBanner() = _state.update { it.copy(infoBanner = null) }

    private suspend fun refreshTrips() {
        when (val res = bookingRepository.listOrders()) {
            is AirlineResult.Success -> {
                val active = _state.value.activeTrip ?: res.data.firstOrNull()
                val pass = active?.let { bookingRepository.getCachedBoardingPass(it.orderId) }
                _state.update { it.copy(trips = res.data, activeTrip = active, activeBoardingPass = it.activeBoardingPass ?: pass) }
            }
            is AirlineResult.Failure -> Unit
        }
    }

    private suspend fun refreshLoyalty() {
        val res = loyaltyRepository.getProfile()
        if (res is AirlineResult.Success) {
            _state.update { it.copy(loyaltyProfile = res.data) }
        }
    }

    private suspend fun refreshTraces() {
        val list = bookingRepository.getRecentTraces()
        _state.update { it.copy(traces = list) }
    }
}
