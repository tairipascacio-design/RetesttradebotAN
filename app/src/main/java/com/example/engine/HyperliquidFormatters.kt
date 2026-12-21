package com.example.engine

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max

object HyperliquidFormatters {
    const val MIN_NOTIONAL_USD = 10.0
    const val TP1_SAFE_MIN_NOTIONAL_USD = 10.5
    const val MAKER_FEE_RATE = 0.00015 // 1.5 bps Tier 0
    const val TAKER_FEE_RATE = 0.00045 // 4.5 bps Tier 0

    private val defaultSzDecimals = mapOf(
        "BTC" to 5,
        "ETH" to 4,
        "SOL" to 2,
        "HYPE" to 2,
        "ARB" to 1
    )

    fun fallbackSzDecimals(symbol: String): Int = defaultSzDecimals[symbol] ?: 2

    /**
     * Hyperliquid perp price formatting:
     * Up to 5 significant figures, max (6 - szDecimals) decimal places.
     * Integer prices are always allowed.
     */
    fun formatOrderPrice(price: Double, szDecimals: Int): String? {
        if (!price.isFinite() || price <= 0.0) return null
        val maxDecimals = max(0, 6 - szDecimals)
        val rounded = if (price >= 100_000.0) {
            BigDecimal.valueOf(price).setScale(0, RoundingMode.HALF_UP)
        } else {
            val magnitude = floor(log10(abs(price))).toInt()
            val sigScale = max(0, 4 - magnitude)
            val targetScale = sigScale.coerceAtMost(maxDecimals)
            BigDecimal.valueOf(price).setScale(targetScale, RoundingMode.HALF_UP)
        }
        return rounded.stripTrailingZeros().toPlainString()
    }

    fun formatOrderSize(size: Double, szDecimals: Int): String? {
        if (!size.isFinite() || size <= 0.0) return null
        val rounded = BigDecimal.valueOf(size).setScale(max(0, szDecimals), RoundingMode.DOWN)
        if (rounded.compareTo(BigDecimal.ZERO) <= 0) return null
        return rounded.stripTrailingZeros().toPlainString()
    }

    fun formatDisplayPrice(value: Double?): String {
        if (value == null || !value.isFinite() || value <= 0.0) return "—"
        return when {
            value >= 1000.0 -> String.format(Locale.US, "%,.1f", value)
            value >= 10.0 -> String.format(Locale.US, "%,.2f", value)
            else -> String.format(Locale.US, "%,.4f", value)
        }
    }

    fun formatUsd(value: Double, signed: Boolean = false): String {
        val absText = String.format(Locale.US, "%,.2f", abs(value))
        return when {
            signed && value >= 0 -> "+$$absText"
            value < 0 -> "-$$absText"
            else -> "$$absText"
        }
    }

    fun formatNum(value: Double, decimals: Int = 2, signed: Boolean = false): String {
        val pattern = "%.${decimals}f"
        val txt = String.format(Locale.US, pattern, value)
        return if (signed && value > 0) "+$txt" else txt
    }
}
