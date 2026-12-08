package com.pixelair.desktop

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.pixelair.database.DatabaseDriverFactory
import com.pixelair.presentation.PixelAirApp
import com.pixelair.presentation.di.PixelAirContainer

fun main() = application {
    Window(
        onCloseRequest = ::exitApplication,
        title = "PixelAir — SabreSonic PSS & Accelya FLX ONE KMP Showcase",
        state = rememberWindowState(width = 460.dp, height = 860.dp)
    ) {
        val scope = rememberCoroutineScope()
        val store = remember {
            PixelAirContainer.createStore(
                driverFactory = DatabaseDriverFactory(inMemory = false),
                scope = scope
            )
        }
        PixelAirApp(store)
    }
}
