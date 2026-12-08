package com.pixelair.presentation.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pixelair.contract.FailureSimulationMode
import com.pixelair.domain.AppLanguage
import com.pixelair.domain.TransportMode
import com.pixelair.presentation.components.TraceEventCard
import com.pixelair.presentation.i18n.AppStrings
import com.pixelair.presentation.state.PixelAirStore
import com.pixelair.presentation.state.PixelAirUiState
import com.pixelair.presentation.theme.PixelAirColors

@Composable
fun LoyaltyScreen(
    state: PixelAirUiState,
    strings: AppStrings,
    store: PixelAirStore
) {
    val isAr = state.language == AppLanguage.AR
    var memberId by remember { mutableStateOf("PX-8840129") }
    var pin by remember { mutableStateOf("2026") }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Text(
                text = strings.loyaltyTitle,
                style = MaterialTheme.typography.titleLarge,
                color = PixelAirColors.DarkTeal,
                modifier = Modifier.semantics { heading() }
            )
        }

        if (!state.loyaltySignedIn || state.loyaltyProfile == null) {
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(1.dp, PixelAirColors.OutlineSubtle)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = memberId,
                            onValueChange = { memberId = it },
                            label = { Text("Membership ID") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = pin,
                            onValueChange = { pin = it },
                            label = { Text("PIN") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        Button(
                            onClick = { store.signInLoyalty(memberId, pin) },
                            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                        ) {
                            Text(strings.signInLoyaltyCta)
                        }
                    }
                }
            }
        } else {
            val profile = state.loyaltyProfile
            item {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = PixelAirColors.DarkTeal)
                ) {
                    Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = if (isAr) profile.memberNameAr else profile.memberNameEn,
                                    style = MaterialTheme.typography.titleLarge,
                                    color = Color.White
                                )
                                Text(
                                    text = "${profile.membershipNumber} • ${profile.tier.name} TIER",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = PixelAirColors.WarmGoldLight
                                )
                            }
                            TextButton(
                                onClick = { store.signOutLoyalty() },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Text(strings.signOutLabel, color = Color.White)
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column {
                                Text(strings.redeemableMilesLabel, style = MaterialTheme.typography.labelSmall, color = Color(0xFFB2DFDB))
                                Text("${profile.redeemableMiles}", style = MaterialTheme.typography.headlineSmall, color = Color.White)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(strings.tierPointsLabel, style = MaterialTheme.typography.labelSmall, color = Color(0xFFB2DFDB))
                                Text("${profile.tierPoints} pts", style = MaterialTheme.typography.headlineSmall, color = PixelAirColors.WarmGoldLight)
                            }
                        }
                        LinearProgressIndicator(
                            progress = { (profile.tierPoints.toFloat() / (profile.tierPoints + profile.tierPointsToNext)).coerceIn(0f, 1f) },
                            color = PixelAirColors.WarmGoldLight,
                            trackColor = Color(0xFF005B6A),
                            modifier = Modifier.fillMaxWidth().height(8.dp)
                        )
                        Text(
                            text = "${profile.tierPointsToNext} pts to ${profile.nextTierName}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                    }
                }
            }

            item {
                Text(strings.recentActivityTitle, style = MaterialTheme.typography.titleMedium, color = PixelAirColors.DarkTeal)
            }

            items(profile.recentActivity, key = { it.id }) { act ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(1.dp, PixelAirColors.OutlineSubtle)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(if (isAr) act.descriptionAr else act.descriptionEn, style = MaterialTheme.typography.bodyLarge)
                            Text(act.dateIso, style = MaterialTheme.typography.labelSmall, color = PixelAirColors.TextSecondary)
                        }
                        Text(
                            text = "+${act.milesDelta} mi",
                            style = MaterialTheme.typography.titleMedium,
                            color = PixelAirColors.SuccessGreen,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ArchitectureScreen(
    state: PixelAirUiState,
    strings: AppStrings,
    store: PixelAirStore
) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Text(
                text = strings.archTitle,
                style = MaterialTheme.typography.titleLarge,
                color = PixelAirColors.DarkTeal,
                modifier = Modifier.semantics { heading() }
            )
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, PixelAirColors.OutlineSubtle)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(strings.transportModeTitle, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Active Provenance: ${state.transportSnapshot.lastProvenance.name} (${state.transportSnapshot.baseUrl.ifBlank { "loopback" }})",
                        style = MaterialTheme.typography.labelLarge,
                        color = PixelAirColors.DeepTeal
                    )
                    listOf(
                        TransportMode.AUTO_LIVE_WITH_FALLBACK to "Auto (Live Ktor BFF -> Embedded Sandbox Fallback)",
                        TransportMode.LIVE_BFF_HTTP to "Strict Live Ktor BFF HTTP (:bff-server + SQLDelight offline cache)",
                        TransportMode.EMBEDDED_LOOPBACK to "Embedded KMP Loopback Sandbox"
                    ).forEach { (mode, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .clickable { store.setTransportMode(mode) },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = state.transportSnapshot.mode == mode,
                                onClick = { store.setTransportMode(mode) }
                            )
                            Text(label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, PixelAirColors.OutlineSubtle)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(strings.simulationModeTitle, style = MaterialTheme.typography.titleMedium)
                    listOf(
                        FailureSimulationMode.NONE to "Normal Dual-System Sync (Accelya Order + Sabre PNR)",
                        FailureSimulationMode.PSS_SYNC_DELAY to "PSS Sync Lag (PENDING_PSS_SYNC -> settles on OrderRetrieve)",
                        FailureSimulationMode.FARE_EXPIRED_409 to "NDC Offer Expired (409 Conflict before OrderCreate)",
                        FailureSimulationMode.THREE_DS_DECLINED to "3DS2 Authorization Declined (402 Payment Guard)",
                        FailureSimulationMode.SCHEDULE_CHANGE to "Involuntary Schedule Change (Sabre Reaccommodation Banner)"
                    ).forEach { (mode, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .clickable { store.setSimulationMode(mode) },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = state.simulationMode == mode,
                                onClick = { store.setSimulationMode(mode) }
                            )
                            Text(label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }

        item {
            Text(strings.traceTimelineTitle, style = MaterialTheme.typography.titleMedium, color = PixelAirColors.DarkTeal)
        }

        items(state.traces) { trace ->
            TraceEventCard(trace)
        }
    }
}
