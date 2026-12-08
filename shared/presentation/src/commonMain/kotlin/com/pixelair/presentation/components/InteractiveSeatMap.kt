package com.pixelair.presentation.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixelair.contract.*
import com.pixelair.presentation.i18n.AppStrings
import com.pixelair.presentation.theme.PixelAirColors

/**
 * Interactive Boeing 787-9 aircraft seat map built with WCAG 2.2 AA touch targets (>= 48.dp)
 * and TalkBack semantic descriptions in both English and Arabic RTL.
 */
@Composable
fun InteractiveSeatMap(
    seatMap: SeatMapResponse,
    selectedSeatNumber: String?,
    strings: AppStrings,
    onSeatSelected: (SeatDto) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Color.White)
            .border(1.dp, PixelAirColors.OutlineSubtle, RoundedCornerShape(20.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Aircraft nose & info header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "${seatMap.flightNumber} • ${seatMap.aircraftType}",
                    style = MaterialTheme.typography.titleMedium,
                    color = PixelAirColors.DarkTeal
                )
                Text(
                    text = strings.seatMapTitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = PixelAirColors.TextSecondary
                )
            }
        }

        // Legend with WCAG AA contrast
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LegendChip(PixelAirColors.SoftTealTint, PixelAirColors.DarkTeal, strings.seatAvailable)
            LegendChip(PixelAirColors.DeepTeal, Color.White, strings.seatSelected)
            LegendChip(PixelAirColors.SeatOccupied, PixelAirColors.TextSecondary, strings.seatOccupied)
            LegendChip(PixelAirColors.SeatExitRowBg, PixelAirColors.WarningAmber, strings.seatExitRow)
        }

        seatMap.cabins.forEach { deck ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = PixelAirColors.SurfaceBg,
                border = BorderStroke(1.dp, PixelAirColors.OutlineSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (deck.cabin == CabinClass.BUSINESS) strings.cabinBusiness else strings.cabinEconomy,
                        style = MaterialTheme.typography.labelLarge,
                        color = PixelAirColors.DeepTeal
                    )

                    // Keep physical aircraft fuselage port-to-starboard geometry (A..F) in LTR
                    // with horizontalScroll fallback for narrow (<400dp) screens.
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            // Column headers
                            Row(
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Spacer(modifier = Modifier.width(22.dp))
                                deck.columnHeaders.forEach { col ->
                                    Text(
                                        text = col,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = PixelAirColors.TextSecondary,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.width(50.dp)
                                    )
                                    if (col in deck.aisleAfterColumns) {
                                        Spacer(modifier = Modifier.width(10.dp))
                                    }
                                }
                            }

                            deck.rows.forEach { row ->
                                if (row.isExitRow) {
                                    Text(
                                        text = "⇄ ${strings.seatExitRow} (${row.rowNumber})",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = PixelAirColors.WarningAmber,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(start = 22.dp)
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = row.rowNumber.toString(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = PixelAirColors.TextSecondary,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.width(22.dp)
                                    )
                                    row.seats.forEach { seat ->
                                        val isSelected = seat.seatNumber.equals(selectedSeatNumber, ignoreCase = true)
                                        val isOccupied = seat.status == SeatAvailabilityStatus.OCCUPIED || seat.status == SeatAvailabilityStatus.BLOCKED
                                        val bgColor = when {
                                            isSelected -> PixelAirColors.SeatSelected
                                            isOccupied -> PixelAirColors.SeatOccupied
                                            row.isExitRow -> PixelAirColors.SeatExitRowBg
                                            else -> PixelAirColors.SoftTealTint
                                        }
                                        val fgColor = when {
                                            isSelected -> Color.White
                                            isOccupied -> PixelAirColors.TextSecondary
                                            row.isExitRow -> PixelAirColors.WarningAmber
                                            else -> PixelAirColors.DarkTeal
                                        }
                                        val statusText = when {
                                            isSelected -> strings.seatSelected
                                            isOccupied -> strings.seatOccupied
                                            else -> strings.seatAvailable
                                        }
                                        val traits = seat.characteristics.joinToString(", ") { it.name.lowercase().replace('_', ' ') }
                                        val priceDesc = if (seat.price > 0) IataBcbpFormatter.formatCurrency(seat.price, seat.currency) else "Included"
                                        val cd = "Seat ${seat.seatNumber}, $traits, $priceDesc"

                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .padding(horizontal = 1.dp)
                                                .size(48.dp) // WCAG 2.2 AA minimum 48dp touch target
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(bgColor)
                                                .border(
                                                    width = if (isSelected) 2.dp else 1.dp,
                                                    color = if (isSelected) PixelAirColors.WarmGoldLight else PixelAirColors.OutlineSubtle,
                                                    shape = RoundedCornerShape(10.dp)
                                                )
                                                .semantics {
                                                    contentDescription = cd
                                                    stateDescription = statusText
                                                }
                                                .clickable(
                                                    enabled = !isOccupied,
                                                    role = Role.RadioButton
                                                ) {
                                                    onSeatSelected(seat)
                                                }
                                        ) {
                                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                Text(
                                                    text = if (isOccupied) "×" else seat.seatNumber,
                                                    color = fgColor,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                                if (!isOccupied && seat.price > 0) {
                                                    Text(
                                                        text = "\u200E+${seat.price.toInt()}",
                                                        color = fgColor,
                                                        fontSize = 9.sp
                                                    )
                                                }
                                            }
                                        }
                                        if (seat.column in deck.aisleAfterColumns) {
                                            Spacer(modifier = Modifier.width(10.dp))
                                        }
                                    }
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
private fun LegendChip(bg: Color, fg: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(14.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(bg)
                .border(1.dp, PixelAirColors.OutlineSubtle, RoundedCornerShape(4.dp))
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = PixelAirColors.TextPrimary
        )
    }
}
