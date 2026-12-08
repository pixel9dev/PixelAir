package com.pixelair.android

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.pixelair.database.DatabaseDriverFactory
import com.pixelair.presentation.PixelAirApp
import com.pixelair.presentation.di.PixelAirContainer
import com.pixelair.presentation.state.PixelAirStore

class MainActivity : ComponentActivity() {

    private lateinit var store: PixelAirStore

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        val bridge = AndroidPlatformBridge(applicationContext)
        bridge.ensureNotificationChannel()

        store = PixelAirContainer.createStore(
            driverFactory = DatabaseDriverFactory(applicationContext),
            platformBridge = bridge,
            scope = lifecycleScope
        )

        handleDeepLink(intent)

        setContent {
            PixelAirApp(store)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDeepLink(intent)
    }

    private fun handleDeepLink(intent: Intent?) {
        val ref = DeepLinkParser.extractBookingReference(intent?.dataString) ?: return
        store.openDeepLinkReference(ref)
    }
}
