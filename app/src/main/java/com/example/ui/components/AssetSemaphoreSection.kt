package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.EngineConfig
import com.example.engine.HyperliquidFormatters
import com.example.engine.StrategyState
import com.example.engine.SymbolTelemetry
import com.example.ui.theme.ApexColors
import com.example.ui.theme.MonoTabularStyle

private fun stateColor(state: StrategyState): Color = when (state) {
    StrategyState.IN_POSITION, StrategyState.TRAILING -> ApexColors.EmeraldText
    StrategyState.PULLBACK_ARMED -> ApexColors.GoldPrimary
    StrategyState.STALE -> ApexColors.CrimsonSoft
    StrategyState.IDLE -> ApexColors.ZincLight
}

@Composable
fun AssetSemaphoreList(
    symbols: List<SymbolTelemetry>,
    config: EngineConfig,
    modifier: Modifier = Modifier
) {
    if (symbols.isEmpty()) {
        Surface(
            modifier = modifier.fillMaxWidth(),
            color = ApexColors.MahoganySurface,
            border = BorderStroke(1.dp, ApexColors.BorderSubtle),
            shape = RoundedCornerShape(8.dp)
        ) {
            Text(
                text = "Esperando inicialización de activos desde Hyperliquid Mainnet...",
                style = MaterialTheme.typography.bodyMedium,
                color = ApexColors.ZincMuted,
                modifier = Modifier.padding(28.dp)
            )
        }
        return
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        symbols.forEach { item ->
            AssetSemaphoreCard(item = item, config = config)
        }
    }
}

@Composable
fun AssetSemaphoreCard(
    item: SymbolTelemetry,
    config: EngineConfig
) {
    val m = item.metrics
    val s = item.signals
    val ageSec = if (item.lastMsgAgeMs >= 0L) HyperliquidFormatters.formatNum(item.lastMsgAgeMs / 1000.0, 1) + "s" else "—"

    val breakoutVal = if (s.breakoutDirection != null) {
        "${HyperliquidFormatters.formatNum(s.breakoutAtrValue)}x ATR (${s.breakoutDirection})"
    } else {
        "${HyperliquidFormatters.formatNum(s.breakoutAtrValue)}x ATR"
    }

    val deltaOiText = if (s.deltaOiValue == null) {
        "Acumulando (${m?.oiSamplesCount ?: 0}/30)"
    } else {
        "${HyperliquidFormatters.formatNum(s.deltaOiValue, 2, signed = true)}%"
    }

    val deltaOiStatus = when {
        s.shortSqueezeDetected -> "SHORT SQUEEZE"
        s.deltaOiOk -> "> +${HyperliquidFormatters.formatNum(config.deltaOiMinPct, 1)}%"
        else -> "< +${HyperliquidFormatters.formatNum(config.deltaOiMinPct, 1)}%"
    }

    val toxicValue = "ΔCVD ${HyperliquidFormatters.formatNum(s.deltaCvdValue, 2, signed = true)} · Rango ${HyperliquidFormatters.formatNum(s.rangeAtrValue)}x"

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = ApexColors.MahoganySurface,
        border = BorderStroke(1.dp, ApexColors.BorderCard),
        shape = RoundedCornerShape(8.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "${item.symbol}-PERP",
                        style = MaterialTheme.typography.titleMedium,
                        color = ApexColors.GoldPrimary
                    )
                    val markStr = if (m != null && m.markPx > 0.0) "$${HyperliquidFormatters.formatDisplayPrice(m.markPx)}" else "—"
                    val bodyStr = if (m != null) "${(m.bodyEfficiency * 100.0).toInt()}%" else "—"
                    Text(
                        text = "Mark $markStr · szDec ${item.szDecimals} · Feed ${if (item.feedStale) "STALE" else ageSec} · Cuerpo $bodyStr",
                        style = MonoTabularStyle.copy(fontSize = 11.sp),
                        color = ApexColors.ZincMuted
                    )
                }

                Text(
                    text = item.effectiveState.name,
                    style = MonoTabularStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                    color = stateColor(item.effectiveState)
                )
            }

            item.position?.let { pos ->
                Text(
                    text = "${pos.direction} ${pos.remainingSize} @ ${HyperliquidFormatters.formatDisplayPrice(pos.entryPrice)} · uPnL ${HyperliquidFormatters.formatUsd(pos.unrealizedPnl, true)}",
                    style = MonoTabularStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                    color = if (pos.unrealizedPnl >= 0.0) ApexColors.EmeraldText else ApexColors.CrimsonSoft,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
            item.setup?.let { setup ->
                Text(
                    text = "Límite ${setup.direction} ${setup.plannedSize} @ ${HyperliquidFormatters.formatDisplayPrice(setup.entryZoneZ)} · Velas ${setup.barsWaited}/${config.pullbackExpirationBars}",
                    style = MonoTabularStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                    color = ApexColors.GoldPrimary,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }

            HorizontalDivider(
                color = ApexColors.BorderDivider,
                modifier = Modifier.padding(vertical = 12.dp)
            )

            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val wide = maxWidth >= 680.dp
                if (wide) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SignalLightCard("1. Ruptura", s.breakoutOk, breakoutVal, ">= ${config.breakoutAtrMult}x", Modifier.weight(1f))
                        SignalLightCard("2. RVOL (20)", s.rvolOk, "${HyperliquidFormatters.formatNum(s.rvolValue)}x", ">= ${HyperliquidFormatters.formatNum(config.rvolMin, 1)}x", Modifier.weight(1f))
                        SignalLightCard("3. ΔOI% (5m)", s.deltaOiOk, deltaOiText, deltaOiStatus, Modifier.weight(1f))
                        SignalLightCard("4. Toxic Flow", s.toxicFlowClean, toxicValue, if (s.toxicFlowClean) "LIMPIO" else "TOXICO", Modifier.weight(1f))
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SignalLightCard("1. Ruptura", s.breakoutOk, breakoutVal, ">= ${config.breakoutAtrMult}x", Modifier.weight(1f))
                            SignalLightCard("2. RVOL (20)", s.rvolOk, "${HyperliquidFormatters.formatNum(s.rvolValue)}x", ">= ${HyperliquidFormatters.formatNum(config.rvolMin, 1)}x", Modifier.weight(1f))
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SignalLightCard("3. ΔOI% (5m)", s.deltaOiOk, deltaOiText, deltaOiStatus, Modifier.weight(1f))
                            SignalLightCard("4. Toxic Flow", s.toxicFlowClean, toxicValue, if (s.toxicFlowClean) "LIMPIO" else "TOXICO", Modifier.weight(1f))
                        }
                    }
                }
            }

            if (s.toxicFlowReason != null) {
                Text(
                    text = "Escudo activado: ${s.toxicFlowReason}",
                    style = MonoTabularStyle.copy(fontSize = 11.sp),
                    color = ApexColors.CrimsonSoft,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }

            ProximityBar(item = item)
        }
    }
}

@Composable
private fun SignalLightCard(
    label: String,
    ok: Boolean,
    valueText: String,
    statusText: String,
    modifier: Modifier = Modifier
) {
    val dotColor = if (ok) ApexColors.BrassAccent else ApexColors.CrimsonBright
    val statusColor = if (ok) ApexColors.EmeraldText else ApexColors.CrimsonSoft

    Column(
        modifier = modifier
            .background(ApexColors.ObsidianBg, RoundedCornerShape(4.dp))
            .border(1.dp, ApexColors.BorderSubtle, RoundedCornerShape(4.dp))
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f, fill = false)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .background(dotColor, CircleShape)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = ApexColors.ZincMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = if (ok) "VERDE" else "ROJO",
                style = MonoTabularStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                color = statusColor
            )
        }
        Text(
            text = valueText,
            style = MonoTabularStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
            color = ApexColors.ZincText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = statusText,
            style = MonoTabularStyle.copy(fontSize = 10.sp),
            color = ApexColors.ZincDim,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
