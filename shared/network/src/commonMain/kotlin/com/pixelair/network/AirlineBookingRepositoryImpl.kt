package com.pixelair.network

import com.pixelair.contract.*
import com.pixelair.database.OfflineBookingCache
import com.pixelair.domain.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock
import kotlin.concurrent.Volatile

/**
 * Coordinates Live Ktor BFF HTTP calls, seamless In-Process Loopback Sandbox fallback,
 * and offline-first SQLDelight caching for unstable airport/in-flight connectivity.
 * All network and SQLite work is dispatched off the UI main thread via [dispatcher].
 */
class AirlineBookingRepositoryImpl(
    private val apiClient: PixelAirBffApiClient,
    private val cache: OfflineBookingCache,
    loopbackProvider: () -> InProcessBffLoopbackEngine = { InProcessBffLoopbackEngine() },
    private val dispatcher: CoroutineDispatcher = ioDispatcher
) : AirlineBookingRepository, LoyaltyRepository {

    private val loopback by lazy(loopbackProvider)

    private val _transportSnapshot = MutableStateFlow(
        TransportSnapshot(
            mode = TransportMode.AUTO_LIVE_WITH_FALLBACK,
            lastProvenance = DataProvenance.EMBEDDED_LOOPBACK,
            baseUrl = apiClient.baseUrl
        )
    )
    override val transportSnapshot: Flow<TransportSnapshot> = _transportSnapshot.asStateFlow()

    @Volatile
    private var fallbackCooldownUntilMs: Long = 0L

    override fun setTransportMode(mode: TransportMode) {
        fallbackCooldownUntilMs = 0L
        _transportSnapshot.value = _transportSnapshot.value.copy(mode = mode)
    }

    override suspend fun getAirports(): AirlineResult<List<AirportDto>> =
        executeWithPolicy(
            remote = { apiClient.getAirports() },
            local = { loopback.getAirports() }
        )

    override suspend fun searchFlights(request: AirShoppingRequest): AirlineResult<AirShoppingResponse> {
        withContext(dispatcher) {
            cache.saveRecentSearch(request.origin, request.destination)
        }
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
            withContext(dispatcher) { cache.saveOrder(result.data) }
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
                withContext(dispatcher) { cache.saveOrders(result.data) }
                result
            }
            is AirlineResult.Failure -> {
                val offline = withContext(dispatcher) { cache.getAllOrders() }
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
                withContext(dispatcher) { cache.saveOrder(result.data) }
                result
            }
            is AirlineResult.Failure -> {
                val cached = withContext(dispatcher) { cache.findOrderByReference(reference) }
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
            withContext(dispatcher) { cache.saveOrder(result.data) }
        }
        return result
    }

    override suspend fun acceptReaccommodation(orderId: String): AirlineResult<BookingOrderDto> {
        val result = executeWithPolicy(
            remote = { apiClient.acceptReaccommodation(orderId) },
            local = { loopback.acceptReaccommodation(orderId) }
        )
        if (result is AirlineResult.Success) {
            withContext(dispatcher) { cache.saveOrder(result.data) }
        }
        return result
    }

    override suspend fun cancelOrder(orderId: String): AirlineResult<OrderCancelResponse> {
        val result = executeWithPolicy(
            remote = { apiClient.cancelOrder(orderId) },
            local = { loopback.cancelOrder(orderId) }
        )
        if (result is AirlineResult.Success) {
            withContext(dispatcher) {
                cache.findOrderByReference(orderId)?.let { cached ->
                    cache.saveOrder(cached.copy(syncState = OrderSyncState.CANCELLED))
                }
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
            withContext(dispatcher) {
                cache.saveBoardingPass(result.data)
                cache.findOrderByReference(result.data.orderId)?.let { cached ->
                    cache.saveOrder(cached.copy(syncState = OrderSyncState.CHECKED_IN, boardingPassAvailable = true))
                }
            }
        }
        return result
    }

    override suspend fun getCachedBoardingPass(orderId: String): BoardingPassDto? =
        withContext(dispatcher) { cache.getBoardingPass(orderId) }

    override suspend fun getGoogleWalletPass(passId: String, orderId: String): AirlineResult<GoogleWalletPassResponse> =
        executeWithPolicy(
            remote = { apiClient.getGoogleWalletPass(passId, orderId) },
            local = { loopback.getGoogleWalletPass(orderId) }
        )

    override suspend fun getRecentTraces(): List<BffTraceEventDto> = withContext(dispatcher) {
        when (_transportSnapshot.value.mode) {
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
        withContext(dispatcher) { cache.getRecentSearches() }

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
        crossinline remote: suspend () -> T,
        crossinline local: () -> T
    ): AirlineResult<T> = withContext(dispatcher) {
        val mode = _transportSnapshot.value.mode
        val nowMs = Clock.System.now().toEpochMilliseconds()
        if (mode == TransportMode.EMBEDDED_LOOPBACK ||
            (mode == TransportMode.AUTO_LIVE_WITH_FALLBACK && nowMs < fallbackCooldownUntilMs)
        ) {
            return@withContext runLocal(local)
        }
        try {
            val data = remote()
            fallbackCooldownUntilMs = 0L
            updateProvenance(DataProvenance.LIVE_BFF_HTTP)
            AirlineResult.Success(data, DataProvenance.LIVE_BFF_HTTP)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (httpErr: BffHttpException) {
            AirlineResult.Failure(httpErr.error)
        } catch (networkErr: Throwable) {
            if (mode == TransportMode.AUTO_LIVE_WITH_FALLBACK) {
                fallbackCooldownUntilMs = Clock.System.now().toEpochMilliseconds() + 15_000L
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
