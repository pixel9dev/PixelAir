package com.pixelair.presentation.di

import com.pixelair.database.DatabaseDriverFactory
import com.pixelair.database.OfflineBookingCache
import com.pixelair.domain.AirlineBookingRepository
import com.pixelair.domain.CheckoutOrderUseCase
import com.pixelair.domain.LoyaltyRepository
import com.pixelair.domain.SearchFlightsUseCase
import com.pixelair.network.AirlineBookingRepositoryImpl
import com.pixelair.network.PixelAirBffApiClient
import com.pixelair.presentation.DefaultPlatformBridge
import com.pixelair.presentation.PlatformIntegrationBridge
import com.pixelair.presentation.state.PixelAirStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Clean KMP dependency graph factory usable on Android, Desktop JVM, iOS, and HarmonyOS C-interop boundaries.
 */
object PixelAirContainer {
    fun createStore(
        driverFactory: DatabaseDriverFactory,
        platformBridge: PlatformIntegrationBridge = DefaultPlatformBridge,
        scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    ): PixelAirStore {
        val cache = OfflineBookingCache(driverFactory)
        val apiClient = PixelAirBffApiClient()
        val repo = AirlineBookingRepositoryImpl(apiClient = apiClient, cache = cache)
        val bookingRepo: AirlineBookingRepository = repo
        val loyaltyRepo: LoyaltyRepository = repo

        return PixelAirStore(
            bookingRepository = bookingRepo,
            loyaltyRepository = loyaltyRepo,
            searchFlightsUseCase = SearchFlightsUseCase(bookingRepo),
            checkoutOrderUseCase = CheckoutOrderUseCase(bookingRepo),
            platformBridge = platformBridge,
            scope = scope
        )
    }
}
