package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AttachMoney
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.engine.EngineSnapshot
import com.example.engine.HyperliquidFormatters
import com.example.ui.theme.ApexColors
import com.example.ui.theme.MonoTabularStyle

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HeroBanner(
    soundEnabled: Boolean,
    onToggleSound: () -> Unit,
    onPreviewChaching: () -> Unit,
    onPreviewMaquinita: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp)),
        color = ApexColors.MahoganySurface,
        border = BorderStroke(1.dp, ApexColors.BorderHero),
        shape = RoundedCornerShape(8.dp)
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Image(
                painter = painterResource(id = R.drawable.img_empire_backdrop),
                contentDescription = "Fondo de consola Apex Perps",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .alpha(0.50f)
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                ApexColors.ObsidianBg.copy(alpha = 0.96f),
                                ApexColors.ObsidianBg.copy(alpha = 0.80f),
                                Color(0xFF1A0B10).copy(alpha = 0.68f)
                            )
                        )
                    )
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Radar,
                        contentDescription = null,
                        tint = ApexColors.BrassAccent,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(R.string.hero_kicker),
                        style = MaterialTheme.typography.labelMedium,
                        color = ApexColors.ZincMuted
                    )
                }

                Text(
                    text = stringResource(R.string.hero_title),
                    style = MaterialTheme.typography.displaySmall,
                    color = ApexColors.GoldPrimary
                )

                Text(
                    text = stringResource(R.string.hero_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = ApexColors.ZincLight
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onToggleSound,
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(
                            1.dp,
                            if (soundEnabled) ApexColors.BrassAccent else ApexColors.BorderCard
                        ),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (soundEnabled) ApexColors.ElevatedSurface else ApexColors.ObsidianBg,
                            contentColor = if (soundEnabled) ApexColors.GoldPrimary else ApexColors.ZincMuted
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("toggle_sound_button")
                    ) {
                        Icon(
                            imageVector = if (soundEnabled) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (soundEnabled) stringResource(R.string.audio_on) else stringResource(R.string.audio_off),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Button(
                        onClick = onPreviewChaching,
                        shape = RoundedCornerShape(6.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ApexColors.EmeraldSolid,
                            contentColor = Color.White
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("test_chaching_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AttachMoney,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.test_chaching),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Button(
                        onClick = onPreviewMaquinita,
                        shape = RoundedCornerShape(6.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ApexColors.ControlSurface,
                            contentColor = ApexColors.ZincText
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("test_maquinita_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.GraphicEq,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.test_maquinita),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccountRiskStrip(
    snapshot: EngineSnapshot,
    modifier: Modifier = Modifier
) {
    val acc = snapshot.account
    val cfg = snapshot.config
    val netPnl = acc.realizedPnl + acc.unrealizedPnl

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = ApexColors.MahoganySurface,
        border = BorderStroke(1.dp, ApexColors.BorderCard),
        shape = RoundedCornerShape(8.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = ApexColors.ObsidianBg,
                    border = BorderStroke(1.dp, ApexColors.BorderSubtle),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = ApexColors.ControlSurface,
                            shape = RoundedCornerShape(4.dp)
                        ) {
                            Text(
                                text = "PAPER",
                                style = MonoTabularStyle.copy(
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = ApexColors.GoldPrimary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                        Text(
                            text = "Solo Simulación",
                            style = MaterialTheme.typography.labelMedium,
                            color = ApexColors.ZincMuted,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (snapshot.wsConnected) "WS MAINNET ACTIVO" else "WS RECONECTANDO",
                        style = MonoTabularStyle.copy(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = if (snapshot.wsConnected) ApexColors.EmeraldText else ApexColors.CrimsonSoft
                    )
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MetricCell(
                    label = "Balance Disponible",
                    value = HyperliquidFormatters.formatUsd(acc.availableBalance),
                    valueColor = Color.White
                )
                MetricCell(
                    label = "Posiciones / Tope",
                    value = "${acc.openPositionsCount} / ${cfg.maxOpenPositions}",
                    valueColor = Color.White
                )
                MetricCell(
                    label = "Riesgo Global Activo",
                    value = "${HyperliquidFormatters.formatNum(acc.totalRiskPctActive)}% / ${HyperliquidFormatters.formatNum(cfg.maxTotalRiskPct, 1)}%",
                    valueColor = Color.White
                )
                MetricCell(
                    label = "PnL Realizado / Flotante",
                    value = "${HyperliquidFormatters.formatUsd(acc.realizedPnl, true)} / ${HyperliquidFormatters.formatUsd(acc.unrealizedPnl, true)}",
                    valueColor = if (netPnl >= 0.0) ApexColors.EmeraldText else ApexColors.CrimsonSoft
                )
                MetricCell(
                    label = "Cierres Cachín (+)",
                    value = "${acc.positiveClosedTradesCount}",
                    valueColor = ApexColors.GoldPrimary
                )
            }
        }
    }
}

@Composable
private fun MetricCell(
    label: String,
    value: String,
    valueColor: Color
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = ApexColors.ZincMuted
        )
        Text(
            text = value,
            style = MonoTabularStyle.copy(
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            ),
            color = valueColor
        )
    }
}
