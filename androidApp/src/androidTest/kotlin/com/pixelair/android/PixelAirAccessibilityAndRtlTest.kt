package com.pixelair.android

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.pixelair.database.DatabaseDriverFactory
import com.pixelair.presentation.PixelAirApp
import com.pixelair.presentation.di.PixelAirContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumentation tests verifying WCAG 2.2 AA touch targets (>= 48.dp),
 * TalkBack semantic descriptions on the aircraft seat map, and live Arabic RTL layout switching.
 */
@RunWith(AndroidJUnit4::class)
class PixelAirAccessibilityAndRtlTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun togglesArabicRtlAndVerifiesSeatMapTouchTargetAndSemantics() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val store = PixelAirContainer.createStore(
            driverFactory = DatabaseDriverFactory(ctx),
            platformBridge = AndroidPlatformBridge(ctx),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        )

        composeRule.setContent {
            PixelAirApp(store)
        }

        // Toggle Arabic RTL and verify localized search title
        composeRule.onNodeWithText("العربية").performClick()
        composeRule.onNodeWithText("البحث عن الرحلات (NDC 21.3)").assertIsDisplayed()

        // Toggle back to English and verify Search CTA meets WCAG 48dp height
        composeRule.onNodeWithText("EN").performClick()
        composeRule.onNodeWithText("Search Flights").assertIsDisplayed().assertHeightIsAtLeast(48.dp)

        // Wait for offers to load (circuit-breaker + parallel bootstrap), scroll to Economy Super Saver, and open Seat Map
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("PX101", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("offers_list").performScrollToNode(hasText("Economy Super Saver"))
        composeRule.onAllNodesWithText("Economy Super Saver")[0].performClick()

        // Assert WCAG 48dp seat target, semantic label, and sticky bar update
        composeRule.waitUntil(timeoutMillis = 8_000) {
            composeRule.onAllNodesWithContentDescription("Seat 12A", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithContentDescription("Seat 12A", substring = true)
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .performClick()

        composeRule.onNodeWithText("Seat: 12A", substring = true).assertIsDisplayed()
    }
}
