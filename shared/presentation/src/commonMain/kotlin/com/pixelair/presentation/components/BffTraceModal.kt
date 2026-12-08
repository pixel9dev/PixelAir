package com.pixelair.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pixelair.contract.BffTraceEventDto
import com.pixelair.contract.GoogleWalletPassResponse
import com.pixelair.presentation.i18n.AppStrings
import com.pixelair.presentation.theme.PixelAirColors

@Composable
fun BffTraceModal(
    traces: List<BffTraceEventDto>,
    strings: AppStrings,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                Text(strings.closeLabel)
            }
        },
        title = {
            Text(strings.traceTimelineTitle, style = MaterialTheme.typography.titleLarge)
        },
        text = {
            if (traces.isEmpty()) {
                Text("Perform a flight search, OrderCreate, or OrderRetrieve to inspect upstream Accelya NDC 21.3 & Sabre PSS calls.")
            } else {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(traces) { event ->
                        TraceEventCard(event)
                    }
                }
            }
        }
    )
}

@Composable
fun TraceEventCard(event: BffTraceEventDto) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(PixelAirColors.SurfaceBg, RoundedCornerShape(12.dp))
            .border(1.dp, PixelAirColors.OutlineSubtle, RoundedCornerShape(12.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${event.upstreamSystem} • ${event.operation}",
                style = MaterialTheme.typography.labelLarge,
                color = PixelAirColors.DeepTeal
            )
            Text(
                text = "HTTP ${event.statusCode} (${event.latencyMs}ms)",
                style = MaterialTheme.typography.labelSmall,
                color = if (event.statusCode < 400) PixelAirColors.SuccessGreen else PixelAirColors.ErrorCrimson,
                fontWeight = FontWeight.Bold
            )
        }
        Text(
            text = "${event.protocol} | ${event.correlationId}",
            style = MaterialTheme.typography.labelSmall,
            color = PixelAirColors.TextSecondary
        )
        Text(
            text = event.summary,
            style = MaterialTheme.typography.bodyMedium,
            color = PixelAirColors.TextPrimary
        )
        if (event.payloadPreview.isNotBlank()) {
            Text(
                text = event.payloadPreview,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = PixelAirColors.TextSecondary
            )
        }
    }
}

@Composable
fun WalletJwtPreviewDialog(
    walletPass: GoogleWalletPassResponse,
    bannerMessage: String,
    strings: AppStrings,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                Text(strings.closeLabel)
            }
        },
        title = { Text(strings.walletPayloadTitle, style = MaterialTheme.typography.titleLarge) },
        text = {
            LazyColumn(
                modifier = Modifier.heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    Text(
                        text = bannerMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = PixelAirColors.SuccessGreen,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                item {
                    Surface(
                        color = Color(0xFF102027),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = walletPass.jsonPayloadPretty,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = Color(0xFFE0F2F1),
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }
        }
    )
}
