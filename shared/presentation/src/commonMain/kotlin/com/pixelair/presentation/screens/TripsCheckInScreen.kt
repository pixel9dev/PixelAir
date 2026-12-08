package com.pixelair.presentation.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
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
import com.pixelair.contract.IataBcbpFormatter
import com.pixelair.contract.OrderSyncState
import com.pixelair.domain.AppLanguage
import com.pixelair.presentation.components.BoardingPassCard
import com.pixelair.presentation.components.InteractiveSeatMap
import com.pixelair.presentation.components.WalletJwtPreviewDialog
import com.pixelair.presentation.i18n.AppStrings
import com.pixelair.presentation.state.PixelAirStore
import com.pixelair.presentation.state.PixelAirUiState
import com.pixelair.presentation.theme.PixelAirColors

@Composable
fun TripsCheckInScreen(
    state: PixelAirUiState,
    strings: AppStrings,
    store: PixelAirStore
) {
    val isAr = state.language == AppLanguage.AR
    var dgChecked by remember { mutableStateOf(true) }
    var lastNameInput by remember(state.activeTrip?.orderId) {
        mutableStateOf(state.activeTrip?.passenger?.lastName ?: "Al Harthy")
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, PixelAirColors.OutlineSubtle)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = strings.tripsTitle,
                        style = MaterialTheme.typography.titleLarge,
                        color = PixelAirColors.DarkTeal,
                        modifier = Modifier.semantics { heading() }
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = state.lookupQuery,
                            onValueChange = { store.setLookupQuery(it) },
                            label = { Text(strings.lookupPlaceholder) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = { store.retrieveOrder() },
                            modifier = Modifier.defaultMinSize(minHeight = 56.dp)
                        ) {
                            Text(strings.retrieveCta)
                        }
                    }

                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        state.trips.forEach { trip ->
                            FilterChip(
                                selected = state.activeTrip?.orderId == trip.orderId,
                                onClick = { store.openTrip(trip) },
                                label = {
                                    Text("${trip.sabrePnr.pnrLocator} (${trip.segments.first().origin.code}-${trip.segments.first().destination.code})")
                                },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            )
                        }
                    }
                }
            }
        }

        state.cancelResult?.let { cancel ->
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = PixelAirColors.WarningBg),
                    border = BorderStroke(1.dp, PixelAirColors.WarningAmber)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("OrderCancel + Sabre PNR Voided (${cancel.pnrLocator})", style = MaterialTheme.typography.titleMedium, color = PixelAirColors.WarningAmber)
                        Text("Refundable: ${IataBcbpFormatter.formatCurrency(cancel.refundableAmount, cancel.currency)} • Ref: ${cancel.refundReference}", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        state.activeTrip?.let { trip ->
            val seg = trip.segments.first()
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(1.dp, PixelAirColors.OutlineSubtle)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${seg.flightNumber} • ${seg.origin.code} → ${seg.destination.code}", style = MaterialTheme.typography.titleLarge)
                                Text("${strings.accelyaOrderLabel}: ${trip.orderId}", style = MaterialTheme.typography.bodyMedium, color = PixelAirColors.TextSecondary)
                                Text("${strings.sabrePnrLabel}: ${trip.sabrePnr.pnrLocator} • ${trip.sabrePnr.eTicketNumber}", style = MaterialTheme.typography.bodyMedium, color = PixelAirColors.DeepTeal)
                            }
                            Surface(
                                color = when (trip.syncState) {
                                    OrderSyncState.SYNCED, OrderSyncState.CHECKED_IN -> PixelAirColors.SuccessBg
                                    OrderSyncState.REACCOMMODATION_REQUIRED, OrderSyncState.PENDING_PSS_SYNC -> PixelAirColors.WarningBg
                                    else -> PixelAirColors.ErrorBg
                                },
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    text = trip.syncState.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = PixelAirColors.TextPrimary,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }

                        Text(
                            text = "Seat: ${trip.selectedSeat ?: "Unassigned"} • Paid: ${IataBcbpFormatter.formatCurrency(trip.totalPaid, trip.currency)}",
                            style = MaterialTheme.typography.bodyMedium
                        )

                        trip.reaccommodation?.let { notice ->
                            if (!notice.accepted) {
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = PixelAirColors.WarningBg),
                                    border = BorderStroke(1.dp, PixelAirColors.WarningAmber)
                                ) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(strings.scheduleChangeBanner, style = MaterialTheme.typography.titleMedium, color = PixelAirColors.WarningAmber)
                                        Text(if (isAr) notice.reasonAr else notice.reasonEn, style = MaterialTheme.typography.bodyMedium)
                                        Text("${notice.oldDepartureIso} → ${notice.newDepartureIso} (Gate ${notice.newGate})", style = MaterialTheme.typography.labelLarge)
                                        Button(
                                            onClick = { store.acceptScheduleChange() },
                                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                        ) {
                                            Text(strings.acceptReaccommodationCta)
                                        }
                                    }
                                }
                            }
                        }

                        if (trip.syncState != OrderSyncState.CANCELLED) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(
                                    onClick = { store.loadSeatMapForExistingTrip() },
                                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text(strings.changeSeatCta)
                                }
                                OutlinedButton(
                                    onClick = { store.cancelActiveTrip() },
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = PixelAirColors.ErrorCrimson),
                                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text(strings.cancelOrderCta)
                                }
                            }
                        }
                    }
                }
            }

            state.activeSeatChangeMap?.let { seatMap ->
                item {
                    InteractiveSeatMap(
                        seatMap = seatMap,
                        selectedSeatNumber = trip.selectedSeat,
                        strings = strings,
                        onSeatSelected = { store.changeExistingSeat(it) }
                    )
                }
            }

            if (trip.syncState != OrderSyncState.CANCELLED && state.activeBoardingPass == null) {
                item {
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = Color.White),
                        border = BorderStroke(1.dp, PixelAirColors.OutlineSubtle)
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(strings.checkInCta, style = MaterialTheme.typography.titleMedium, color = PixelAirColors.DarkTeal)
                            OutlinedTextField(
                                value = lastNameInput,
                                onValueChange = { lastNameInput = it },
                                label = { Text(strings.passengerLastNameLabel) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = dgChecked, onCheckedChange = { dgChecked = it })
                                Text(strings.dangerousGoodsAck, style = MaterialTheme.typography.bodyMedium)
                            }
                            Button(
                                onClick = { store.performCheckIn(lastNameInput, dgChecked, bagCount = 1) },
                                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                            ) {
                                Text(strings.confirmCheckInCta)
                            }
                        }
                    }
                }
            }

            state.activeBoardingPass?.let { pass ->
                item {
                    BoardingPassCard(
                        pass = pass,
                        strings = strings,
                        onSaveToGoogleWallet = { store.saveBoardingPassToGoogleWallet() }
                    )
                }
            }
        }
    }

    state.walletPassPreview?.let { walletPass ->
        WalletJwtPreviewDialog(
            walletPass = walletPass,
            bannerMessage = state.walletBannerMessage,
            strings = strings,
            onDismiss = { store.dismissWalletPreview() }
        )
    }
}
