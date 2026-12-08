package com.pixelair.presentation.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FlightTakeoff
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pixelair.contract.*
import com.pixelair.domain.AppLanguage
import com.pixelair.presentation.components.InteractiveSeatMap
import com.pixelair.presentation.i18n.AppStrings
import com.pixelair.presentation.i18n.formatFlightDuration
import com.pixelair.presentation.state.BookStage
import com.pixelair.presentation.state.PixelAirStore
import com.pixelair.presentation.state.PixelAirUiState
import com.pixelair.presentation.theme.PixelAirColors

@Composable
fun BookFlowRoot(
    state: PixelAirUiState,
    strings: AppStrings,
    store: PixelAirStore
) {
    Column(modifier = Modifier.fillMaxSize()) {
        BookingJourneyStepper(stage = state.bookStage, strings = strings)
        Box(modifier = Modifier.weight(1f)) {
            when (state.bookStage) {
                BookStage.SEARCH_AND_OFFERS -> SearchAndOffersStage(state, strings, store)
                BookStage.SEAT_AND_ANCILLARIES -> SeatAndAncillariesStage(state, strings, store)
                BookStage.CHECKOUT -> CheckoutStage(state, strings, store)
                BookStage.CONFIRMED -> ConfirmedBookingStage(state, strings, store)
            }
        }
    }

    state.pendingThreeDs?.let { challenge ->
        var otp by remember { mutableStateOf("123456") }
        AlertDialog(
            onDismissRequest = { store.dismissThreeDs() },
            title = { Text(strings.threeDsDialogTitle, style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("${challenge.pspProvider} • ${challenge.challengeId}", style = MaterialTheme.typography.labelLarge, color = PixelAirColors.DeepTeal)
                    Text(strings.threeDsHint, style = MaterialTheme.typography.bodyMedium, color = PixelAirColors.TextSecondary)
                    OutlinedTextField(
                        value = otp,
                        onValueChange = { otp = it },
                        label = { Text("3DS2 OTP") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { store.submitThreeDsOtp(otp) },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(strings.verifyOtpCta)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { store.dismissThreeDs() },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(strings.cancelLabel)
                }
            }
        )
    }
}

@Composable
private fun BookingJourneyStepper(stage: BookStage, strings: AppStrings) {
    val activeIdx = when (stage) {
        BookStage.SEARCH_AND_OFFERS -> 0
        BookStage.SEAT_AND_ANCILLARIES -> 1
        BookStage.CHECKOUT -> 2
        BookStage.CONFIRMED -> 3
    }
    val labels = listOf(strings.stepSearch, strings.stepSeats, strings.stepPay, strings.stepDone)

    Surface(
        color = Color.White,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            labels.forEachIndexed { idx, label ->
                val done = idx < activeIdx
                val active = idx == activeIdx
                val circleBg = when {
                    done -> PixelAirColors.SuccessGreen
                    active -> PixelAirColors.DeepTeal
                    else -> Color(0xFFDCE4E8)
                }
                val textColor = when {
                    done -> PixelAirColors.SuccessGreen
                    active -> PixelAirColors.DeepTeal
                    else -> PixelAirColors.TextSecondary
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(circleBg)
                    ) {
                        if (done) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(14.dp)
                            )
                        } else {
                            Text(
                                text = (idx + 1).toString(),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (active) Color.White else PixelAirColors.TextPrimary,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = textColor,
                        fontWeight = if (active || done) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchAndOffersStage(
    state: PixelAirUiState,
    strings: AppStrings,
    store: PixelAirStore
) {
    val isAr = state.language == AppLanguage.AR
    val airportCodes = remember(state.airports) {
        if (state.airports.isEmpty()) listOf("MCT", "LHR", "DXB", "DOH", "RUH", "IST", "SLL")
        else state.airports.map { it.code }
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .fillMaxSize()
            .testTag("offers_list")
    ) {
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, PixelAirColors.OutlineSubtle)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = strings.searchFlightsTitle,
                        style = MaterialTheme.typography.titleLarge,
                        color = PixelAirColors.DarkTeal,
                        modifier = Modifier.semantics { heading() }
                    )

                    Text(strings.originLabel, style = MaterialTheme.typography.labelLarge, color = PixelAirColors.TextSecondary)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        airportCodes.forEach { code ->
                            FilterChip(
                                selected = state.originCode == code,
                                onClick = { store.setOrigin(code) },
                                label = { Text(code) },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(strings.destinationLabel, style = MaterialTheme.typography.labelLarge, color = PixelAirColors.TextSecondary)
                        IconButton(
                            onClick = { store.swapAirports() },
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.SwapHoriz,
                                contentDescription = strings.swapRouteCd,
                                tint = PixelAirColors.DeepTeal
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        airportCodes.forEach { code ->
                            FilterChip(
                                selected = state.destinationCode == code,
                                onClick = { store.setDestination(code) },
                                label = { Text(code) },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = state.departureDate,
                            onValueChange = { store.setDepartureDate(it) },
                            label = { Text(strings.departureDateLabel) },
                            singleLine = true,
                            modifier = Modifier.weight(1.6f)
                        )
                        OutlinedButton(
                            onClick = { store.setPassengers(if (state.passengers >= 4) 1 else state.passengers + 1) },
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 56.dp)
                        ) {
                            Text("${state.passengers} PAX")
                        }
                    }

                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = state.cabinFilter == null,
                            onClick = { store.setCabinFilter(null) },
                            label = { Text(strings.cabinAll) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        )
                        FilterChip(
                            selected = state.cabinFilter == CabinClass.ECONOMY,
                            onClick = { store.setCabinFilter(CabinClass.ECONOMY) },
                            label = { Text(strings.cabinEconomy) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        )
                        FilterChip(
                            selected = state.cabinFilter == CabinClass.BUSINESS,
                            onClick = { store.setCabinFilter(CabinClass.BUSINESS) },
                            label = { Text(strings.cabinBusiness) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        )
                    }

                    if (state.recentRoutes.isNotEmpty()) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            state.recentRoutes.forEach { (o, d) ->
                                AssistChip(
                                    onClick = { store.applyRecentRoute(o, d) },
                                    label = { Text("$o → $d") },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                )
                            }
                        }
                    }

                    Button(
                        onClick = { store.searchFlights() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                    ) {
                        Icon(Icons.Default.FlightTakeoff, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(strings.searchCta)
                    }
                }
            }
        }

        item {
            Text(
                text = "${strings.ndcOffersHeader} (${state.offers.size})",
                style = MaterialTheme.typography.titleMedium,
                color = PixelAirColors.DarkTeal,
                modifier = Modifier.semantics { heading() }
            )
        }

        items(state.offers, key = { it.offerId }) { offer ->
            val seg = offer.segments.first()
            val originName = if (isAr) seg.origin.cityAr else seg.origin.cityEn
            val destName = if (isAr) seg.destination.cityAr else seg.destination.cityEn
            val depClock = remember(seg.departureTimeIso) { seg.departureTimeIso.takeLast(8).take(5) }
            val arrClock = remember(seg.arrivalTimeIso) { seg.arrivalTimeIso.takeLast(8).take(5) }
            val durationLabel = remember(seg.durationMinutes, state.language) {
                formatFlightDuration(seg.durationMinutes, state.language)
            }

            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, PixelAirColors.OutlineSubtle)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Header: flight badge + CO2 + remaining seats
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${seg.flightNumber} • ${seg.aircraftType}",
                            style = MaterialTheme.typography.labelLarge,
                            color = PixelAirColors.DeepTeal
                        )
                        Surface(
                            color = PixelAirColors.WarningBg,
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                text = "${offer.seatsRemaining} ${strings.seatsLeft}",
                                style = MaterialTheme.typography.labelSmall,
                                color = PixelAirColors.WarningAmber,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    // Visual timeline row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(PixelAirColors.SurfaceBg, RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(depClock, style = MaterialTheme.typography.titleLarge, color = PixelAirColors.TextPrimary)
                            Text("${seg.origin.code} · $originName", style = MaterialTheme.typography.labelSmall, color = PixelAirColors.TextSecondary)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(durationLabel, style = MaterialTheme.typography.labelSmall, color = PixelAirColors.DeepTeal, fontWeight = FontWeight.Bold)
                            Text("━━ ✈ ━━", style = MaterialTheme.typography.labelSmall, color = PixelAirColors.CopperGold)
                            Text("${strings.directFlight} • ${seg.terminalOrigin}→${seg.terminalDestination}", style = MaterialTheme.typography.labelSmall, color = PixelAirColors.TextSecondary)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(arrClock, style = MaterialTheme.typography.titleLarge, color = PixelAirColors.TextPrimary)
                            Text("${seg.destination.code} · $destName", style = MaterialTheme.typography.labelSmall, color = PixelAirColors.TextSecondary)
                        }
                    }

                    offer.fareOptions.forEach { fare ->
                        val title = if (isAr) fare.familyNameAr else fare.familyNameEn
                        val refundText = if (fare.refundable) strings.refundableLabel else strings.nonRefundableLabel
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = PixelAirColors.SurfaceBg,
                            border = BorderStroke(1.dp, PixelAirColors.OutlineSubtle),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { store.selectOfferAndFare(offer, fare) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .padding(12.dp)
                                    .defaultMinSize(minHeight = 48.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(title, style = MaterialTheme.typography.titleMedium, color = PixelAirColors.TextPrimary)
                                    Text(
                                        text = "${fare.checkedBaggageKg}kg • +${fare.milesEarned} mi • $refundText",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = PixelAirColors.TextSecondary
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = IataBcbpFormatter.formatCurrency(fare.totalAmount, fare.currency),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = PixelAirColors.DeepTeal,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = strings.selectFareCta,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = PixelAirColors.CopperGold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SeatAndAncillariesStage(
    state: PixelAirUiState,
    strings: AppStrings,
    store: PixelAirStore
) {
    val isAr = state.language == AppLanguage.AR
    val seatMap = state.seatMap
    val fare = state.selectedFare

    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.weight(1f)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = { store.backToSearch() },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(strings.searchFlightsTitle)
                    }
                    Text(
                        text = state.selectedSeatNumber?.let { "${strings.seatSelected}: $it" } ?: strings.seatAvailable,
                        style = MaterialTheme.typography.labelLarge,
                        color = PixelAirColors.DeepTeal
                    )
                }
            }

            if (seatMap != null) {
                item {
                    InteractiveSeatMap(
                        seatMap = seatMap,
                        selectedSeatNumber = state.selectedSeatNumber,
                        strings = strings,
                        onSeatSelected = { store.selectSeat(it) }
                    )
                }
            }

            item {
                Text(
                    text = strings.ancillariesTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = PixelAirColors.DarkTeal,
                    modifier = Modifier.semantics { heading() }
                )
            }

            items(state.availableAncillaries, key = { it.code }) { anc ->
                val checked = anc.code in state.selectedAncillaryCodes
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (checked) PixelAirColors.SoftTealTint else Color.White,
                    border = BorderStroke(1.dp, if (checked) PixelAirColors.DeepTeal else PixelAirColors.OutlineSubtle),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { store.toggleAncillary(anc.code) }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp).defaultMinSize(minHeight = 48.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(if (isAr) anc.titleAr else anc.titleEn, style = MaterialTheme.typography.titleMedium)
                            Text(if (isAr) anc.descriptionAr else anc.descriptionEn, style = MaterialTheme.typography.bodyMedium, color = PixelAirColors.TextSecondary)
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = IataBcbpFormatter.formatCurrency(anc.price, anc.currency),
                                style = MaterialTheme.typography.labelLarge,
                                color = PixelAirColors.DeepTeal
                            )
                            Checkbox(checked = checked, onCheckedChange = { store.toggleAncillary(anc.code) })
                        }
                    }
                }
            }
        }

        // Sticky bottom summary & checkout CTA
        Surface(
            color = Color.White,
            shadowElevation = 6.dp,
            border = BorderStroke(1.dp, PixelAirColors.OutlineSubtle),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = fare?.let { if (isAr) it.familyNameAr else it.familyNameEn } ?: "",
                        style = MaterialTheme.typography.labelLarge,
                        color = PixelAirColors.TextPrimary
                    )
                    Text(
                        text = "${strings.seatLabel}: ${state.selectedSeatNumber ?: "Auto"} • +${state.selectedAncillaryCodes.size}",
                        style = MaterialTheme.typography.labelSmall,
                        color = PixelAirColors.TextSecondary
                    )
                }
                Button(
                    onClick = { store.proceedToCheckout() },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(strings.reviewAndPriceCta)
                }
            }
        }
    }
}

@Composable
private fun CheckoutStage(
    state: PixelAirUiState,
    strings: AppStrings,
    store: PixelAirStore
) {
    val isAr = state.language == AppLanguage.AR
    val priced = state.pricedOffer ?: return

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .fillMaxSize()
            .testTag("offers_list")
    ) {
        item {
            TextButton(
                onClick = { store.backToSeatSelection() },
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(strings.seatMapTitle)
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, PixelAirColors.OutlineSubtle)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(strings.checkoutTitle, style = MaterialTheme.typography.titleLarge, color = PixelAirColors.DarkTeal)
                    Text("OfferPrice Guarantee: ${priced.fareGuaranteeToken}", style = MaterialTheme.typography.labelSmall, color = PixelAirColors.TextSecondary)
                    HorizontalDivider()
                    priced.breakdown.forEach { line ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(if (isAr) line.labelAr else line.labelEn, style = MaterialTheme.typography.bodyMedium)
                            Text(IataBcbpFormatter.formatCurrency(line.amount, line.currency), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    HorizontalDivider()
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(strings.totalLabel, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = IataBcbpFormatter.formatCurrency(priced.totalAmount, priced.currency),
                            style = MaterialTheme.typography.titleLarge,
                            color = PixelAirColors.DeepTeal
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(strings.applyMilesToggle, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Switch(
                            checked = state.applyMilesDiscount,
                            onCheckedChange = { store.toggleApplyMilesDiscount(it) }
                        )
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
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(strings.passengerDetailsTitle, style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = state.passengerInput.firstName,
                            onValueChange = { v -> store.updatePassenger { it.copy(firstName = v) } },
                            label = { Text(strings.firstNameLabel) },
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = state.passengerInput.lastName,
                            onValueChange = { v -> store.updatePassenger { it.copy(lastName = v) } },
                            label = { Text(strings.lastNameLabel) },
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                    }
                    OutlinedTextField(
                        value = state.passengerInput.passportNumber,
                        onValueChange = { v -> store.updatePassenger { it.copy(passportNumber = v) } },
                        label = { Text(strings.passportLabel) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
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
                    Text(strings.paymentMethodTitle, style = MaterialTheme.typography.titleMedium)
                    listOf(
                        PaymentMethodType.CARD_3DS to strings.card3dsLabel,
                        PaymentMethodType.GOOGLE_PAY to strings.googlePayLabel,
                        PaymentMethodType.MILES_PLUS_CARD to strings.milesPlusCardLabel
                    ).forEach { (method, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .clickable { store.selectPaymentMethod(method) },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = state.selectedPaymentMethod == method, onClick = { store.selectPaymentMethod(method) })
                            Text(label, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                    Button(
                        onClick = { store.startPaymentAuthorization() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text(strings.payAndBookCta)
                    }
                }
            }
        }
    }
}

@Composable
private fun ConfirmedBookingStage(
    state: PixelAirUiState,
    strings: AppStrings,
    store: PixelAirStore
) {
    val order = state.confirmedOrder ?: return
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .fillMaxSize()
            .testTag("offers_list")
    ) {
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = PixelAirColors.SuccessBg),
                border = BorderStroke(1.dp, PixelAirColors.SuccessGreen)
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(strings.bookingConfirmedTitle, style = MaterialTheme.typography.titleLarge, color = PixelAirColors.SuccessGreen)
                    Text("${strings.accelyaOrderLabel}: ${order.orderId}", style = MaterialTheme.typography.titleMedium)
                    Text("${strings.sabrePnrLabel}: ${order.sabrePnr.pnrLocator}", style = MaterialTheme.typography.titleMedium, color = PixelAirColors.DarkTeal)
                    Text("${strings.eTicketLabel}: ${order.sabrePnr.eTicketNumber}", style = MaterialTheme.typography.bodyMedium)
                    Text("PSS Sync State: ${order.syncState}", style = MaterialTheme.typography.labelLarge, color = PixelAirColors.DeepTeal)
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { store.openConfirmedInTrips() },
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(strings.manageBookingCta)
                }
                OutlinedButton(
                    onClick = { store.backToSearch() },
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(strings.bookAnotherCta)
                }
            }
        }
    }
}
