package com.pixelair.presentation.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pixelair.contract.BoardingPassDto
import com.pixelair.domain.BarcodeMatrixGenerator
import com.pixelair.presentation.i18n.AppStrings
import com.pixelair.presentation.theme.PixelAirColors

/**
 * Mobile Boarding Pass card rendering an IATA Resolution 792 BCBP Type M1 2D matrix barcode,
 * Sabre DCS gate/sequence/bag-tag fields, and Google Wallet save action.
 */
@Composable
fun BoardingPassCard(
    pass: BoardingPassDto,
    strings: AppStrings,
    onSaveToGoogleWallet: () -> Unit,
    modifier: Modifier = Modifier
) {
    val matrix = remember(pass.bcbpPayload) {
        BarcodeMatrixGenerator.generateMatrix(pass.bcbpPayload, size = 21)
    }

    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, PixelAirColors.OutlineSubtle, RoundedCornerShape(22.dp))
    ) {
        Column {
            // Dark teal header strip
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(PixelAirColors.DarkTeal)
                    .padding(18.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = strings.boardingPassTitle,
                        style = MaterialTheme.typography.labelLarge,
                        color = PixelAirColors.WarmGoldLight,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        text = "PNR ${pass.pnrLocator}",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = pass.origin,
                        style = MaterialTheme.typography.headlineSmall,
                        color = Color.White
                    )
                    Text(
                        text = "✈  ${pass.flightNumber}  ✈",
                        style = MaterialTheme.typography.titleMedium,
                        color = PixelAirColors.WarmGoldLight
                    )
                    Text(
                        text = pass.destination,
                        style = MaterialTheme.typography.headlineSmall,
                        color = Color.White
                    )
                }
            }

            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = pass.passengerName,
                    style = MaterialTheme.typography.titleMedium,
                    color = PixelAirColors.TextPrimary
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    PassMetric(strings.terminalLabel, pass.terminal)
                    PassMetric(strings.gateLabel, pass.gate)
                    PassMetric(strings.seatLabel, pass.seatNumber)
                    PassMetric(strings.seqLabel, pass.sequenceNumber)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    PassMetric(strings.groupLabel, pass.boardingGroup)
                    PassMetric(strings.eTicketShortLabel, pass.eTicketNumber)
                    PassMetric(strings.bagTagLabel, pass.bagTagNumber ?: strings.carryOnLabel)
                }

                HorizontalDivider(color = PixelAirColors.OutlineSubtle)

                // Vector 2D BCBP Barcode
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(124.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White)
                            .border(1.dp, PixelAirColors.OutlineSubtle, RoundedCornerShape(10.dp))
                            .padding(8.dp)
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val n = matrix.size
                            val cell = size.minDimension / n
                            for (r in 0 until n) {
                                for (c in 0 until n) {
                                    if (matrix[r][c]) {
                                        drawRect(
                                            color = PixelAirColors.TextPrimary,
                                            topLeft = Offset(c * cell, r * cell),
                                            size = Size(cell + 0.5f, cell + 0.5f)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "IATA Res. 792 M1 BCBP",
                            style = MaterialTheme.typography.labelLarge,
                            color = PixelAirColors.DeepTeal
                        )
                        Text(
                            text = pass.bcbpPayload,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = PixelAirColors.TextSecondary
                        )
                    }
                }

                Button(
                    onClick = onSaveToGoogleWallet,
                    colors = ButtonDefaults.buttonColors(containerColor = PixelAirColors.TextPrimary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(strings.addToGoogleWalletCta, color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun PassMetric(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = PixelAirColors.TextSecondary
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = PixelAirColors.TextPrimary
        )
    }
}
