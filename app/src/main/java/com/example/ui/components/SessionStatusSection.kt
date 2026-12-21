package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.EngineSnapshot
import com.example.engine.HyperliquidFormatters
import com.example.ui.theme.ApexColors
import com.example.ui.theme.MonoTabularStyle
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val utcFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss 'UTC'").withZone(ZoneOffset.UTC)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SessionStatusSection(
    snapshot: EngineSnapshot,
    statusBanner: String?,
    onReconnect: () -> Unit,
    onResetPaper: () -> Unit,
    modifier: Modifier = Modifier
) {
    var confirmReset by remember { mutableStateOf(false) }
    val status = snapshot.connectionStatus

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            containerColor = ApexColors.MahoganySurface,
            titleContentColor = ApexColors.GoldPrimary,
            textContentColor = ApexColors.ZincText,
            title = { Text("Reiniciar cuenta PAPER", style = MaterialTheme.typography.titleMedium) },
            text = {
                Text(
                    "Se restablecerá el balance simulado a ${HyperliquidFormatters.formatUsd(snapshot.config.paperInitialBalance)} y se cerrarán todas las posiciones simuladas.",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmReset = false
                        onResetPaper()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ApexColors.CrimsonBg)
                ) {
                    Text("Reiniciar")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) {
                    Text("Cancelar", color = ApexColors.ZincMuted)
                }
            }
        )
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = ApexColors.MahoganySurface,
        border = BorderStroke(1.dp, ApexColors.BorderCard),
        shape = RoundedCornerShape(8.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Conexión Pública y Modo Simulación PAPER",
                    style = MaterialTheme.typography.headlineSmall,
                    color = ApexColors.GoldPrimary
                )
                Text(
                    text = "Esta versión Android se conecta exclusivamente a los feeds públicos de solo lectura de Hyperliquid Mainnet y ejecuta todas las estrategias en simulación PAPER local. No solicita llaves privadas, no conecta wallets cripto ni envía órdenes con dinero real.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ApexColors.ZincMuted
                )
            }

            HorizontalDivider(color = ApexColors.BorderDivider)

            InfoCard(
                title = "Endpoint REST Público (Info)",
                value = status.restEndpoint,
                caption = "Último bootstrap: ${status.lastBootstrapAt?.let { utcFormatter.format(Instant.ofEpochMilli(it)) } ?: "En curso..."}"
            )
            InfoCard(
                title = "Endpoint WebSocket Público (Mainnet)",
                value = status.wsEndpoint,
                caption = "Estado: ${if (snapshot.wsConnected) "ACTIVO" else "RECONECTANDO"} · Reconexiones: ${snapshot.wsReconnectCount}"
            )
            InfoCard(
                title = "Cuenta Simulada PAPER",
                value = "${HyperliquidFormatters.formatUsd(snapshot.account.accountValue)} (Inicial: ${HyperliquidFormatters.formatUsd(snapshot.config.paperInitialBalance)})",
                caption = "Comisiones aplicadas (Tier 0): Maker 1.5 bps · Taker 4.5 bps · Margen efectivo 5x"
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onReconnect,
                    shape = RoundedCornerShape(6.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ApexColors.EmeraldSolid,
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("reconnect_feed_button")
                ) {
                    Text("Reconectar Feed Público", fontWeight = FontWeight.SemiBold)
                }

                OutlinedButton(
                    onClick = { confirmReset = true },
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(1.dp, ApexColors.BorderHero),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = ApexColors.ControlSurface,
                        contentColor = ApexColors.ZincText
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("reset_paper_button")
                ) {
                    Text("Reiniciar Cuenta PAPER")
                }
            }

            val message = statusBanner ?: status.lastError
            if (message != null) {
                Surface(
                    color = if (status.lastError != null && statusBanner == null) ApexColors.CrimsonContainer else ApexColors.EmeraldContainer,
                    border = BorderStroke(
                        1.dp,
                        if (status.lastError != null && statusBanner == null) ApexColors.CrimsonBorder else ApexColors.EmeraldBorder
                    ),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (status.lastError != null && statusBanner == null) ApexColors.CrimsonSoft else ApexColors.EmeraldText,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun InfoCard(
    title: String,
    value: String,
    caption: String
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = ApexColors.ObsidianBg,
        border = BorderStroke(1.dp, ApexColors.BorderSubtle),
        shape = RoundedCornerShape(6.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = ApexColors.ZincMuted
            )
            Text(
                text = value,
                style = MonoTabularStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                color = ApexColors.ZincText
            )
            Text(
                text = caption,
                style = MonoTabularStyle.copy(fontSize = 11.sp),
                color = ApexColors.ZincDim
            )
        }
    }
}
