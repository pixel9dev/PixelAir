package com.pixelair.network

import com.pixelair.contract.*
import com.pixelair.database.OfflineBookingCache
import com.pixelair.domain.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Coordinates Live Ktor BFF HTTP calls, seamless In-Process Loopback Sandbox fallback,
 * and offline-first SQLDelight caching for unstable airport/in-flight connectivity.
 */
class AirlineBookingRepositoryImpl(
    private val apiClient: PixelAirBffApiClient,
    private val cache: OfflineBookingCache,
    private val loopback: InProcessBffLoopbackEngine = InProcessBffLoopbackEngine()
) : AirlineBookingRepository, LoyaltyRepository {

    private val _transportSnapshot = MutableStateFlow(
        TransportSnapshot(
            mode = TransportMode.AUTO_LIVE_WITH_FALLBACK,
            lastProvenance = DataProvenance.EMBEDDED_LOOPBACK,
            baseUrl = apiClient.baseUrl
        )
    )
    override val transportSnapshot: Flow<TransportSnapshot> = _transportSnapshot.asStateFlow()

    override fun setTransportMode(mode: TransportMode) {
        _transportSnapshot.value = _transportSnapshot.value.copy(mode = mode)
    }

    override suspend fun getAirports(): AirlineResult<List<AirportDto>> =
        executeWithPolicy(
            remote = { apiClient.getAirports() },
            local = { loopback.getAirports() }
        )

    override suspend fun searchFlights(request: AirShoppingRequest): AirlineResult<AirShoppingResponse> {
        cache.saveRecentSearch(request.origin, request.destination)
        return executeWithPolicy(
            remote = { apiClient.searchFlights(request) },
            local = { loopback.searchFlights(request) }
        )
    }

    override suspend fun getSeatMap(offerId: String, currency: CurrencyCode): AirlineResult<SeatMapResponse> =
        executeWithPolicy(
            remote = { apiClient.getSeatMap(offerId, currency) },
            local = { loopback.getSeatMap(offerId, currency) }
        )

    override suspend fun priceOffer(request: OfferPriceRequest): AirlineResult<OfferPriceResponse> =
        executeWithPolicy(
            remote = { apiClient.priceOffer(request) },
            local = { loopback.priceOffer(request) }
        )

    override suspend fun initiateThreeDs(request: ThreeDsInitRequest): AirlineResult<ThreeDsInitResponse> =
        executeWithPolicy(
            remote = { apiClient.initiateThreeDs(request) },
            local = { loopback.initiate3ds(request) }
        )

    override suspend fun verifyThreeDs(request: ThreeDsVerifyRequest): AirlineResult<ThreeDsVerifyResponse> =
        executeWithPolicy(
            remote = { apiClient.verifyThreeDs(request) },
            local = { loopback.verify3ds(request) }
        )

    override suspend fun createOrder(request: OrderCreateRequest): AirlineResult<BookingOrderDto> {
        val result = executeWithPolicy(
            remote = { apiClient.createOrder(request) },
            local = { loopback.createOrder(request) }
        )
        if (result is AirlineResult.Success) {
            cache.saveOrder(result.data)
        }
        return result
    }

    override suspend fun listOrders(): AirlineResult<List<BookingOrderDto>> {
        val result = executeWithPolicy(
            remote = { apiClient.listOrders() },
            local = { loopback.listOrders() }
        )
        return when (result) {
            is AirlineResult.Success -> {
                cache.saveOrders(result.data)
                result
            }
            is AirlineResult.Failure -> {
                val offline = cache.getAllOrders()
                if (offline.isNotEmpty()) {
                    updateProvenance(DataProvenance.OFFLINE_SQLDELIGHT_CACHE)
                    AirlineResult.Success(offline, DataProvenance.OFFLINE_SQLDELIGHT_CACHE)
                } else {
                    result
                }
            }
        }
    }

    override suspend fun retrieveOrder(reference: String): AirlineResult<BookingOrderDto> {
        val result = executeWithPolicy(
            remote = { apiClient.retrieveOrder(reference) },
            local = { loopback.retrieveOrder(reference) }
        )
        return when (result) {
            is AirlineResult.Success -> {
                cache.saveOrder(result.data)
                result
            }
            is AirlineResult.Failure -> {
                val cached = cache.findOrderByReference(reference)
                if (cached != null) {
                    updateProvenance(DataProvenance.OFFLINE_SQLDELIGHT_CACHE)
                    AirlineResult.Success(cached, DataProvenance.OFFLINE_SQLDELIGHT_CACHE)
                } else {
                    result
                }
            }
        }
    }

    override suspend fun changeSeat(orderId: String, newSeatNumber: String): AirlineResult<BookingOrderDto> {
        val result = executeWithPolicy(
            remote = { apiClient.changeSeat(orderId, newSeatNumber) },
            local = { loopback.changeSeat(orderId, newSeatNumber) }
        )
        if (result is AirlineResult.Success) {
            cache.saveOrder(result.data)
        }
        return result
    }

    override suspend fun acceptReaccommodation(orderId: String): AirlineResult<BookingOrderDto> {
        val result = executeWithPolicy(
            remote = { apiClient.acceptReaccommodation(orderId) },
            local = { loopback.acceptReaccommodation(orderId) }
        )
        if (result is AirlineResult.Success) {
            cache.saveOrder(result.data)
        }
        return result
    }

    override suspend fun cancelOrder(orderId: String): AirlineResult<OrderCancelResponse> {
        val result = executeWithPolicy(
            remote = { apiClient.cancelOrder(orderId) },
            local = { loopback.cancelOrder(orderId) }
        )
        if (result is AirlineResult.Success) {
            cache.findOrderByReference(orderId)?.let { cached ->
                cache.saveOrder(cached.copy(syncState = OrderSyncState.CANCELLED))
            }
        }
        return result
    }

    override suspend fun checkIn(request: CheckInRequest): AirlineResult<BoardingPassDto> {
        val result = executeWithPolicy(
            remote = { apiClient.checkIn(request) },
            local = { loopback.checkIn(request) }
        )
        if (result is AirlineResult.Success) {
            cache.saveBoardingPass(result.data)
            cache.findOrderByReference(result.data.orderId)?.let { cached ->
                cache.saveOrder(cached.copy(syncState = OrderSyncState.CHECKED_IN, boardingPassAvailable = true))
            }
        }
        return result
    }

    override suspend fun getCachedBoardingPass(orderId: String): BoardingPassDto? =
        cache.getBoardingPass(orderId)

    override suspend fun getGoogleWalletPass(passId: String, orderId: String): AirlineResult<GoogleWalletPassResponse> =
        executeWithPolicy(
            remote = { apiClient.getGoogleWalletPass(passId, orderId) },
            local = { loopback.getGoogleWalletPass(orderId) }
        )

    override suspend fun getRecentTraces(): List<BffTraceEventDto> {
        return when (_transportSnapshot.value.mode) {
            TransportMode.EMBEDDED_LOOPBACK -> loopback.getRecentTraces()
            TransportMode.LIVE_BFF_HTTP -> runCatching { apiClient.getRecentTraces() }.getOrDefault(emptyList())
            TransportMode.AUTO_LIVE_WITH_FALLBACK -> {
                if (_transportSnapshot.value.lastProvenance == DataProvenance.LIVE_BFF_HTTP) {
                    runCatching { apiClient.getRecentTraces() }.getOrElse { loopback.getRecentTraces() }
                } else {
                    loopback.getRecentTraces()
                }
            }
        }
    }

    override suspend fun getRecentSearchRoutes(): List<Pair<String, String>> =
        cache.getRecentSearches()

    override suspend fun login(membershipNumber: String, passcode: String): AirlineResult<LoyaltyProfileDto> =
        executeWithPolicy(
            remote = { apiClient.loginLoyalty(LoyaltyLoginRequest(membershipNumber, passcode)) },
            local = { loopback.loginLoyalty(LoyaltyLoginRequest(membershipNumber, passcode)) }
        )

    override suspend fun getProfile(): AirlineResult<LoyaltyProfileDto> =
        executeWithPolicy(
            remote = { apiClient.getLoyaltyProfile() },
            local = { loopback.getLoyaltyProfile() }
        )

    private suspend inline fun <T> executeWithPolicy(
        remote: () -> T,
        local: () -> T
    ): AirlineResult<T> {
        val mode = _transportSnapshot.value.mode
        if (mode == TransportMode.EMBEDDED_LOOPBACK) {
            return runLocal(local)
        }
        return try {
            val data = remote()
            updateProvenance(DataProvenance.LIVE_BFF_HTTP)
            AirlineResult.Success(data, DataProvenance.LIVE_BFF_HTTP)
        } catch (httpErr: BffHttpException) {
            // Preserve business/domain errors returned by the real BFF!
            AirlineResult.Failure(httpErr.error)
        } catch (networkErr: Throwable) {
            if (mode == TransportMode.AUTO_LIVE_WITH_FALLBACK) {
                runLocal(local)
            } else {
                AirlineResult.Failure(
                    BffErrorDto(
                        errorCode = "NETWORK_UNREACHABLE",
                        httpStatus = 503,
                        title = "BFF Middleware Unreachable",
                        detail = networkErr.message ?: "Unable to connect to ${apiClient.baseUrl}",
                        retryable = true,
                        correlationId = "NET-ERR",
                        suggestedAction = "Start :bff-server or switch to Auto/Embedded Loopback."
                    )
                )
            }
        }
    }

    private inline fun <T> runLocal(local: () -> T): AirlineResult<T> {
        return try {
            val data = local()
            updateProvenance(DataProvenance.EMBEDDED_LOOPBACK)
            AirlineResult.Success(data, DataProvenance.EMBEDDED_LOOPBACK)
        } catch (httpErr: BffHttpException) {
            AirlineResult.Failure(httpErr.error)
        } catch (t: Throwable) {
            AirlineResult.Failure(
                BffErrorDto(
                    errorCode = "LOOPBACK_ERROR",
                    httpStatus = 500,
                    title = "Simulation Error",
                    detail = t.message ?: "Unknown loopback failure",
                    retryable = false,
                    correlationId = "LB-ERR",
                    suggestedAction = "Check input parameters."
                )
            )
        }
    }

    private fun updateProvenance(provenance: DataProvenance) {
        _transportSnapshot.value = _transportSnapshot.value.copy(lastProvenance = provenance)
    }
}
