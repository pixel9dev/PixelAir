package com.pixelair.presentation

import com.pixelair.contract.CurrencyCode
import com.pixelair.database.DatabaseDriverFactory
import com.pixelair.database.OfflineBookingCache
import com.pixelair.domain.*
import com.pixelair.network.AirlineBookingRepositoryImpl
import com.pixelair.network.PixelAirBffApiClient
import com.pixelair.presentation.i18n.formatFlightDuration
import com.pixelair.presentation.state.BookStage
import com.pixelair.presentation.state.PixelAirStore
import com.pixelair.presentation.state.PixelAirTab
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class PixelAirStoreTest {

    @Test
    fun storeCompletesSearchSeatSelection3dsCheckoutAndRtlSwitch() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        val cache = OfflineBookingCache(DatabaseDriverFactory(inMemory = true))
        val unreachableClient = PixelAirBffApiClient(engine = MockEngine { respondError(HttpStatusCode.ServiceUnavailable) })
        val repo = AirlineBookingRepositoryImpl(unreachableClient, cache, dispatcher = testDispatcher)
        repo.setTransportMode(TransportMode.EMBEDDED_LOOPBACK)

        val storeScope = CoroutineScope(testDispatcher)
        val store = PixelAirStore(
            bookingRepository = repo,
            loyaltyRepository = repo,
            searchFlightsUseCase = SearchFlightsUseCase(repo),
            checkoutOrderUseCase = CheckoutOrderUseCase(repo),
            platformBridge = DefaultPlatformBridge,
            scope = storeScope
        )
        advanceUntilIdle()

        // Verify initial NDC offers loaded
        assertTrue(
            store.state.value.offers.isNotEmpty(),
            "Expected offers, got error=${store.state.value.error}, airports=${store.state.value.airports.size}, trips=${store.state.value.trips.size}, loading=${store.state.value.isLoading}"
        )
        val firstOffer = store.state.value.offers.first()
        val firstFare = firstOffer.fareOptions.first()

        // Toggle Arabic RTL and Currency
        store.toggleLanguage()
        assertEquals(AppLanguage.AR, store.state.value.language)
        assertTrue(store.state.value.language.isRtl)
        store.setCurrency(CurrencyCode.USD)
        advanceUntilIdle()

        val usdOffer = store.state.value.offers.first()
        val usdFare = usdOffer.fareOptions.first()
        assertEquals(CurrencyCode.USD, usdFare.currency)

        // Select offer -> loads seat map
        store.selectOfferAndFare(usdOffer, usdFare)
        advanceUntilIdle()
        assertEquals(BookStage.SEAT_AND_ANCILLARIES, store.state.value.bookStage)
        assertNotNull(store.state.value.seatMap)

        // Pick seat 12A and LOUNGE ancillary
        val seat12A = store.state.value.seatMap!!.cabins.flatMap { it.rows }.flatMap { it.seats }.first { it.seatNumber == "12A" }
        store.selectSeat(seat12A)
        store.toggleAncillary("LOUNGE")
        store.proceedToCheckout()
        advanceUntilIdle()
        assertEquals(BookStage.CHECKOUT, store.state.value.bookStage)

        // Initiate & submit 3DS2 OTP
        store.startPaymentAuthorization()
        advanceUntilIdle()
        assertNotNull(store.state.value.pendingThreeDs)
        store.submitThreeDsOtp("123456")
        advanceUntilIdle()

        assertEquals(BookStage.CONFIRMED, store.state.value.bookStage)
        assertNotNull(store.state.value.confirmedOrder)

        // Deep link to Trips & Check-In
        val pnr = store.state.value.confirmedOrder!!.sabrePnr.pnrLocator
        store.openDeepLinkReference(pnr)
        advanceUntilIdle()
        assertEquals(PixelAirTab.TRIPS, store.state.value.activeTab)
        store.performCheckIn(lastName = "Al Harthy", dgAccepted = true, bagCount = 1)
        advanceUntilIdle()
        assertNotNull(store.state.value.activeBoardingPass)

        // Verify duration formatting & passenger form guard
        assertEquals("7h 50m", formatFlightDuration(470, AppLanguage.EN))
        assertEquals("7 س 50 د", formatFlightDuration(470, AppLanguage.AR))

        store.updatePassenger { it.copy(firstName = "") }
        store.startPaymentAuthorization()
        assertEquals("INVALID_PASSENGER_FORM", store.state.value.error?.errorCode)

        storeScope.cancel()
    }
}
