package com.pixelair.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.AirplaneTicket
import androidx.compose.material.icons.filled.Architecture
import androidx.compose.material.icons.filled.CardMembership
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.pixelair.contract.CurrencyCode
import com.pixelair.domain.AppLanguage
import com.pixelair.domain.DataProvenance
import com.pixelair.presentation.components.BffTraceModal
import com.pixelair.presentation.i18n.stringsFor
import com.pixelair.presentation.screens.ArchitectureScreen
import com.pixelair.presentation.screens.BookFlowRoot
import com.pixelair.presentation.screens.LoyaltyScreen
import com.pixelair.presentation.screens.TripsCheckInScreen
import com.pixelair.presentation.state.PixelAirStore
import com.pixelair.presentation.state.PixelAirTab
import com.pixelair.presentation.theme.PixelAirColors
import com.pixelair.presentation.theme.PixelAirTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PixelAirApp(store: PixelAirStore) {
    val state by store.state.collectAsState()
    val strings = remember(state.language) { stringsFor(state.language) }
    val layoutDir = if (state.language.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr

    CompositionLocalProvider(LocalLayoutDirection provides layoutDir) {
        PixelAirTheme {
            Scaffold(
                containerColor = PixelAirColors.SurfaceBg,
                topBar = {
                    Column(modifier = Modifier.background(PixelAirColors.DarkTeal)) {
                        TopAppBar(
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = PixelAirColors.DarkTeal,
                                titleContentColor = Color.White,
                                actionIconContentColor = Color.White
                            ),
                            title = {
                                Column {
                                    Text(strings.appTitle, style = MaterialTheme.typography.titleLarge)
                                    Text(
                                        text = strings.appSubtitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = PixelAirColors.WarmGoldLight
                                    )
                                }
                            },
                            actions = {
                                // Currency cycler
                                TextButton(
                                    onClick = {
                                        val next = when (state.currency) {
                                            CurrencyCode.OMR -> CurrencyCode.USD
                                            CurrencyCode.USD -> CurrencyCode.AED
                                            CurrencyCode.AED -> CurrencyCode.OMR
                                        }
                                        store.setCurrency(next)
                                    },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text(state.currency.name, color = PixelAirColors.WarmGoldLight, fontWeight = FontWeight.Bold)
                                }
                                // Live RTL/LTR Bilingual toggle
                                TextButton(
                                    onClick = { store.toggleLanguage() },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text(
                                        text = if (state.language == AppLanguage.EN) "العربية" else "EN",
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                IconButton(
                                    onClick = { store.openTraceModal() },
                                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                ) {
                                    Icon(Icons.Default.Terminal, contentDescription = strings.bffInspectorCta)
                                }
                            }
                        )
                        // Provenance strip
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFF00252C))
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val badge = when (state.transportSnapshot.lastProvenance) {
                                DataProvenance.LIVE_BFF_HTTP -> "● LIVE KTOR BFF"
                                DataProvenance.EMBEDDED_LOOPBACK -> "● SANDBOX LOOPBACK"
                                DataProvenance.OFFLINE_SQLDELIGHT_CACHE -> "● OFFLINE SQLDELIGHT"
                            }
                            Text(badge, style = MaterialTheme.typography.labelSmall, color = PixelAirColors.WarmGoldLight)
                            Text(
                                text = "Sim: ${state.simulationMode.name}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFFB2DFDB)
                            )
                        }
                    }
                },
                bottomBar = {
                    NavigationBar(containerColor = Color.White) {
                        NavigationBarItem(
                            selected = state.activeTab == PixelAirTab.BOOK,
                            onClick = { store.selectTab(PixelAirTab.BOOK) },
                            icon = { Icon(Icons.Default.Flight, contentDescription = null) },
                            label = { Text(strings.tabBook) }
                        )
                        NavigationBarItem(
                            selected = state.activeTab == PixelAirTab.TRIPS,
                            onClick = { store.selectTab(PixelAirTab.TRIPS) },
                            icon = { Icon(Icons.AutoMirrored.Filled.AirplaneTicket, contentDescription = null) },
                            label = { Text(strings.tabTrips) }
                        )
                        NavigationBarItem(
                            selected = state.activeTab == PixelAirTab.LOYALTY,
                            onClick = { store.selectTab(PixelAirTab.LOYALTY) },
                            icon = { Icon(Icons.Default.CardMembership, contentDescription = null) },
                            label = { Text(strings.tabLoyalty) }
                        )
                        NavigationBarItem(
                            selected = state.activeTab == PixelAirTab.ARCHITECTURE,
                            onClick = { store.selectTab(PixelAirTab.ARCHITECTURE) },
                            icon = { Icon(Icons.Default.Architecture, contentDescription = null) },
                            label = { Text(strings.tabArch) }
                        )
                    }
                }
            ) { paddingValues ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues)
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        state.error?.let { err ->
                            Surface(
                                color = PixelAirColors.ErrorBg,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 8.dp)
                                    .semantics { liveRegion = LiveRegionMode.Polite }
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("${err.title} (${err.httpStatus})", style = MaterialTheme.typography.labelLarge, color = PixelAirColors.ErrorCrimson)
                                        Text("${err.detail} — ${err.suggestedAction}", style = MaterialTheme.typography.bodyMedium, color = PixelAirColors.TextPrimary)
                                    }
                                    TextButton(onClick = { store.clearError() }) {
                                        Text(strings.closeLabel)
                                    }
                                }
                            }
                        }

                        state.infoBanner?.let { banner ->
                            Surface(
                                color = PixelAirColors.SuccessBg,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 6.dp)
                                    .semantics { liveRegion = LiveRegionMode.Polite }
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(banner, style = MaterialTheme.typography.bodyMedium, color = PixelAirColors.SuccessGreen, modifier = Modifier.weight(1f))
                                    TextButton(onClick = { store.clearBanner() }) {
                                        Text(strings.closeLabel)
                                    }
                                }
                            }
                        }

                        if (state.isLoading) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }

                        Box(modifier = Modifier.weight(1f)) {
                            when (state.activeTab) {
                                PixelAirTab.BOOK -> BookFlowRoot(state, strings, store)
                                PixelAirTab.TRIPS -> TripsCheckInScreen(state, strings, store)
                                PixelAirTab.LOYALTY -> LoyaltyScreen(state, strings, store)
                                PixelAirTab.ARCHITECTURE -> ArchitectureScreen(state, strings, store)
                            }
                        }
                    }
                }

                if (state.showTraceModal) {
                    BffTraceModal(
                        traces = state.traces,
                        strings = strings,
                        onDismiss = { store.dismissTraceModal() }
                    )
                }
            }
        }
    }
}
