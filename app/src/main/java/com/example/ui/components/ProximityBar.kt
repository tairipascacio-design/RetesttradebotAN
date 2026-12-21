package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.Direction
import com.example.engine.HyperliquidFormatters
import com.example.engine.SymbolTelemetry
import com.example.ui.theme.ApexColors
import com.example.ui.theme.MonoTabularStyle
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

@Composable
fun ProximityBar(
    item: SymbolTelemetry,
    modifier: Modifier = Modifier
) {
    val m = item.metrics
    val markPx = m?.markPx?.takeIf { it > 0.0 && it.isFinite() }
    val atr = m?.atr14?.takeIf { it > 0.0 && it.isFinite() }
    val barrier = item.setup?.barrierLevel ?: item.position?.barrierLevel ?: item.activeBarrierLevel
    val dir = item.position?.direction ?: item.setup?.direction ?: item.signals.breakoutDirection ?: Direction.LONG

    val zoneZ = item.setup?.entryZoneZ
        ?: item.position?.entryPrice
        ?: if (barrier != null && atr != null) {
            if (dir == Direction.LONG) barrier + 0.15 * atr else barrier - 0.15 * atr
        } else null

    val slPx = item.position?.slPrice
        ?: item.setup?.slPrice
        ?: if (barrier != null && atr != null) {
            if (dir == Direction.LONG) barrier - 0.40 * atr else barrier + 0.40 * atr
        } else null

    val tp1Px = item.position?.tp1Price
        ?: item.setup?.tp1Price
        ?: if (zoneZ != null && slPx != null) {
            if (dir == Direction.LONG) zoneZ + 1.5 * abs(zoneZ - slPx) else zoneZ - 1.5 * abs(zoneZ - slPx)
        } else null

    val values = listOfNotNull(markPx, barrier, zoneZ, slPx, tp1Px).filter { it.isFinite() && it > 0.0 }

    if (values.size < 2) {
        Text(
            text = "Calculando niveles de proximidad desde velas 1h/1d en Hyperliquid Mainnet...",
            style = MaterialTheme.typography.bodySmall,
            color = ApexColors.ZincDim,
            modifier = modifier.padding(top = 8.dp)
        )
        return
    }

    val rawMin = values.minOrNull() ?: 0.0
    val rawMax = values.maxOrNull() ?: 1.0
    val span = max(rawMax - rawMin, rawMin * 0.002)
    val minVal = rawMin - span * 0.10
    val maxVal = rawMax + span * 0.10
    val totalRange = maxVal - minVal

    fun pctOf(v: Double?): Float? {
        if (v == null || totalRange <= 0.0) return null
        return ((v - minVal) / totalRange).toFloat().coerceIn(0.03f, 0.97f)
    }

    val pMark = pctOf(markPx)
    val pBarrier = pctOf(barrier)
    val pZone = pctOf(zoneZ)
    val pSl = pctOf(slPx)
    val pTp1 = pctOf(tp1Px)

    val modeLabel = if (item.position != null || item.setup != null) "Niveles Activos" else "Proyección $dir"

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Barra de Proximidad ($modeLabel)",
                style = MaterialTheme.typography.labelMedium,
                color = ApexColors.ZincMuted
            )
            Text(
                text = "ATR14: ${HyperliquidFormatters.formatDisplayPrice(atr)}",
                style = MonoTabularStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                color = ApexColors.BrassAccent
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
                .background(ApexColors.ObsidianBg, RoundedCornerShape(4.dp))
                .border(1.dp, ApexColors.BorderSubtle, RoundedCornerShape(4.dp))
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(30.dp)
            ) {
                val w = size.width
                val h = size.height
                val midY = h / 2f

                // Track between SL and TP1
                if (pSl != null && pTp1 != null) {
                    val left = min(pSl, pTp1) * w
                    val width = abs(pTp1 - pSl) * w
                    drawRect(
                        color = ApexColors.RailTrack,
                        topLeft = Offset(left, midY - 2.dp.toPx()),
                        size = Size(width, 4.dp.toPx())
                    )
                }

                // SL marker (Crimson)
                pSl?.let {
                    val x = it * w
                    drawLine(
                        color = ApexColors.CrimsonBright,
                        start = Offset(x, 0f),
                        end = Offset(x, h),
                        strokeWidth = 2.dp.toPx()
                    )
                }

                // Barrier L marker (Brass)
                pBarrier?.let {
                    val x = it * w
                    drawLine(
                        color = ApexColors.BrassAccent,
                        start = Offset(x, 0f),
                        end = Offset(x, h),
                        strokeWidth = 2.dp.toPx()
                    )
                }

                // Zone Z marker (Light steel)
                pZone?.let {
                    val x = it * w
                    drawLine(
                        color = ApexColors.ZincLight,
                        start = Offset(x, 0f),
                        end = Offset(x, h),
                        strokeWidth = 2.dp.toPx()
                    )
                }

                // TP1 marker (Emerald)
                pTp1?.let {
                    val x = it * w
                    drawLine(
                        color = ApexColors.EmeraldBar,
                        start = Offset(x, 0f),
                        end = Offset(x, h),
                        strokeWidth = 2.dp.toPx()
                    )
                }

                // Current Mark Price slug (Gold)
                pMark?.let {
                    val x = it * w
                    val slugW = 10.dp.toPx()
                    val slugH = 18.dp.toPx()
                    drawRoundRect(
                        color = ApexColors.ObsidianBg,
                        topLeft = Offset(x - slugW / 2f - 1.dp.toPx(), midY - slugH / 2f - 1.dp.toPx()),
                        size = Size(slugW + 2.dp.toPx(), slugH + 2.dp.toPx()),
                        cornerRadius = CornerRadius(3.dp.toPx())
                    )
                    drawRoundRect(
                        color = ApexColors.GoldPrimary,
                        topLeft = Offset(x - slugW / 2f, midY - slugH / 2f),
                        size = Size(slugW, slugH),
                        cornerRadius = CornerRadius(2.dp.toPx())
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            LevelReadout("SL", HyperliquidFormatters.formatDisplayPrice(slPx), ApexColors.CrimsonSoft, Modifier.weight(1f))
            LevelReadout("Barrera L", HyperliquidFormatters.formatDisplayPrice(barrier), ApexColors.GoldPrimary, Modifier.weight(1f))
            LevelReadout("Pullback Z", HyperliquidFormatters.formatDisplayPrice(zoneZ), ApexColors.ZincText, Modifier.weight(1f))
            LevelReadout("Actual", HyperliquidFormatters.formatDisplayPrice(markPx), Color.White, Modifier.weight(1f), bold = true)
            LevelReadout("TP1 1.5R", HyperliquidFormatters.formatDisplayPrice(tp1Px), ApexColors.EmeraldText, Modifier.weight(1f), alignEnd = true)
        }
    }
}

@Composable
private fun LevelReadout(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier,
    bold: Boolean = false,
    alignEnd: Boolean = false
) {
    Column(
        modifier = modifier,
        horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 10.sp),
            color = ApexColors.ZincDim,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = if (alignEnd) TextAlign.End else TextAlign.Start
        )
        Text(
            text = value,
            style = MonoTabularStyle.copy(
                fontSize = 10.5.sp,
                fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium
            ),
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = if (alignEnd) TextAlign.End else TextAlign.Start
        )
    }
}
