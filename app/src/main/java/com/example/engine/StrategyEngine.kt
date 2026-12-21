package com.example.engine

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

interface StrategyActionDelegate {
    fun getAvailableBalance(): Double
    fun getOpenPositionsCount(): Int
    fun getTotalRiskPctActive(): Double
    fun isKillSwitchActive(): Boolean
    suspend fun armPullbackOrder(symbol: String, setup: ActiveSetup): Boolean
    suspend fun cancelPullbackOrder(symbol: String, setup: ActiveSetup, reason: String)
    suspend fun updateTrailingStopOrder(symbol: String, position: ActivePosition, newSlPrice: Double)
    fun persistState()
    fun onLog(symbol: String, category: String, severity: AuditSeverity, message: String)
}

class StrategyEngine(
    private val marketData: MarketDataEngine,
    initialConfig: EngineConfig,
    private val delegate: StrategyActionDelegate
) {
    private val states = ConcurrentHashMap<String, SymbolPersistedState>()
    @Volatile private var config: EngineConfig = initialConfig

    init {
        for (sym in initialConfig.symbols) {
            states[sym] = SymbolPersistedState(symbol = sym)
        }
    }

    fun updateConfig(next: EngineConfig) {
        config = next
    }

    fun getConfig(): EngineConfig = config

    fun getSymbolState(symbol: String): SymbolPersistedState =
        states.computeIfAbsent(symbol) { SymbolPersistedState(symbol = it) }

    fun updateSymbolState(symbol: String, transform: (SymbolPersistedState) -> SymbolPersistedState): SymbolPersistedState {
        return states.compute(symbol) { _, current ->
            transform(current ?: SymbolPersistedState(symbol = symbol))
        }!!
    }

    fun getAllStates(): List<SymbolPersistedState> = config.symbols.map { getSymbolState(it) }

    fun hydrateStates(savedStates: List<SymbolPersistedState>) {
        for (saved in savedStates) {
            val safeState = if (saved.state == StrategyState.STALE) StrategyState.IDLE else saved.state
            states[saved.symbol] = saved.copy(state = safeState)
            marketData.syncConsumedBarriers(saved.symbol, saved.consumedLevels)
        }
    }

    fun computeSignalLights(symbol: String, metrics: MarketMetrics?): SignalLights {
        if (metrics == null || metrics.atr14 <= 0.0) {
            return SignalLights(
                breakoutOk = false,
                breakoutAtrValue = 0.0,
                breakoutDirection = null,
                rvolOk = false,
                rvolValue = 0.0,
                deltaOiOk = false,
                deltaOiValue = null,
                shortSqueezeDetected = false,
                toxicFlowClean = true,
                toxicFlowReason = null,
                deltaCvdValue = metrics?.deltaCvd ?: 0.0,
                rangeAtrValue = 0.0
            )
        }

        val close = if (metrics.candleClose > 0.0) metrics.candleClose else metrics.markPx
        val atr = metrics.atr14
        val cfg = config

        var breakoutOk = false
        var breakoutAtrValue = 0.0
        var breakoutDirection: Direction? = null

        val longB = metrics.nearestLongBarrier
        val shortB = metrics.nearestShortBarrier

        if (longB != null && !longB.consumed && close > longB.level) {
            val distAtr = (close - longB.level) / atr
            breakoutAtrValue = distAtr
            breakoutDirection = Direction.LONG
            if (distAtr >= cfg.breakoutAtrMult && metrics.bodyEfficiency >= cfg.bodyEfficiencyMin) {
                breakoutOk = true
            }
        } else if (shortB != null && !shortB.consumed && close < shortB.level) {
            val distAtr = (shortB.level - close) / atr
            breakoutAtrValue = distAtr
            breakoutDirection = Direction.SHORT
            if (distAtr >= cfg.breakoutAtrMult && metrics.bodyEfficiency >= cfg.bodyEfficiencyMin) {
                breakoutOk = true
            }
        }

        val rvolOk = metrics.rvol20 >= cfg.rvolMin
        val deltaOiValue = metrics.deltaOiPct
        val shortSqueezeDetected = deltaOiValue != null && deltaOiValue < cfg.shortSqueezeOiPct
        val deltaOiOk = deltaOiValue != null && deltaOiValue > cfg.deltaOiMinPct && !shortSqueezeDetected

        val symState = getSymbolState(symbol)
        var toxicFlowClean = true
        var toxicFlowReason: String? = null

        if (metrics.rangeAtrRatio > cfg.toxicFlowRangeAtrMult) {
            val dir = symState.setup?.direction ?: breakoutDirection
            if (dir == Direction.LONG && metrics.deltaCvd < 0.0) {
                toxicFlowClean = false
                toxicFlowReason = "Rango ${HyperliquidFormatters.formatNum(metrics.rangeAtrRatio)}x ATR + ΔCVD negativo (${HyperliquidFormatters.formatNum(metrics.deltaCvd)})"
            } else if (dir == Direction.SHORT && metrics.deltaCvd > 0.0) {
                toxicFlowClean = false
                toxicFlowReason = "Rango ${HyperliquidFormatters.formatNum(metrics.rangeAtrRatio)}x ATR + ΔCVD positivo (+${HyperliquidFormatters.formatNum(metrics.deltaCvd)})"
            }
        }

        val setup = symState.setup
        if (symState.state == StrategyState.PULLBACK_ARMED &&
            setup != null &&
            setup.impulseVol > 0.0 &&
            metrics.candleVolume >= cfg.pullbackVolMaxRatio * setup.impulseVol
        ) {
            toxicFlowClean = false
            val pct = (metrics.candleVolume / setup.impulseVol * 100.0).toInt()
            val maxPct = (cfg.pullbackVolMaxRatio * 100.0).toInt()
            toxicFlowReason = "Volumen pullback $pct% >= $maxPct% impulso"
        }

        return SignalLights(
            breakoutOk = breakoutOk,
            breakoutAtrValue = breakoutAtrValue,
            breakoutDirection = breakoutDirection,
            rvolOk = rvolOk,
            rvolValue = metrics.rvol20,
            deltaOiOk = deltaOiOk,
            deltaOiValue = deltaOiValue,
            shortSqueezeDetected = shortSqueezeDetected,
            toxicFlowClean = toxicFlowClean,
            toxicFlowReason = toxicFlowReason,
            deltaCvdValue = metrics.deltaCvd,
            rangeAtrValue = metrics.rangeAtrRatio
        )
    }

    suspend fun onCandleUpdate(symbol: String, candle: Candle, isCandleClose: Boolean) {
        val metrics = marketData.getMetrics(symbol) ?: return
        val symState = getSymbolState(symbol)

        if (symState.state == StrategyState.PULLBACK_ARMED && symState.setup != null) {
            checkPullbackShield(symbol, metrics, candle, isCandleClose)
        }

        if (isCandleClose) {
            marketData.tickBarrierCooldowns(symbol)
            val refreshedMetrics = marketData.getMetrics(symbol) ?: metrics
            syncConsumedFromMarketData(symbol, refreshedMetrics.barriers)

            val latest = getSymbolState(symbol)
            if (latest.state == StrategyState.IDLE &&
                latest.lastEvaluatedCandleT != candle.t &&
                !refreshedMetrics.feedStale &&
                !delegate.isKillSwitchActive()
            ) {
                updateSymbolState(symbol) { it.copy(lastEvaluatedCandleT = candle.t) }
                evaluateBreakoutCandidate(symbol, refreshedMetrics, candle)
            }
            delegate.persistState()
        }
    }

    suspend fun onTradeTick(symbol: String, price: Double) {
        if (!price.isFinite() || price <= 0.0) return
        val metrics = marketData.getMetrics(symbol) ?: return
        val symState = getSymbolState(symbol)

        if (symState.state == StrategyState.PULLBACK_ARMED && symState.setup != null) {
            val activeCandle = Candle(
                t = metrics.candleStartMs,
                closeT = metrics.candleStartMs + 3_600_000L,
                o = metrics.candleOpen,
                h = metrics.candleHigh,
                l = metrics.candleLow,
                c = price,
                v = metrics.candleVolume,
                n = 0,
                closed = false
            )
            checkPullbackShield(symbol, metrics, activeCandle, false)
            return
        }

        if (symState.state == StrategyState.IN_POSITION && symState.position != null) {
            updateSymbolState(symbol) { st ->
                val p = st.position ?: return@updateSymbolState st
                val upnl = if (p.direction == Direction.LONG) {
                    (price - p.entryPrice) * p.remainingSize
                } else {
                    (p.entryPrice - price) * p.remainingSize
                }
                st.copy(
                    position = p.copy(
                        highestPrice = maxOf(p.highestPrice, price),
                        lowestPrice = minOf(p.lowestPrice, price),
                        unrealizedPnl = upnl
                    )
                )
            }
            return
        }

        if (symState.state == StrategyState.TRAILING && symState.position != null) {
            val updated = updateSymbolState(symbol) { st ->
                val p = st.position ?: return@updateSymbolState st
                val upnl = if (p.direction == Direction.LONG) {
                    (price - p.entryPrice) * p.remainingSize
                } else {
                    (p.entryPrice - price) * p.remainingSize
                }
                st.copy(
                    position = p.copy(
                        highestPrice = maxOf(p.highestPrice, price),
                        lowestPrice = minOf(p.lowestPrice, price),
                        unrealizedPnl = upnl
                    )
                )
            }
            val pos = updated.position ?: return
            if (metrics.atr14 > 0.0 && !metrics.feedStale) {
                val trailDist = config.trailingAtrMult * metrics.atr14
                if (pos.direction == Direction.LONG) {
                    val candidateSl = pos.highestPrice - trailDist
                    if (candidateSl > pos.slPrice && candidateSl < price) {
                        delegate.updateTrailingStopOrder(symbol, pos, candidateSl)
                    }
                } else {
                    val candidateSl = pos.lowestPrice + trailDist
                    if (candidateSl < pos.slPrice && candidateSl > price) {
                        delegate.updateTrailingStopOrder(symbol, pos, candidateSl)
                    }
                }
            }
        }
    }

    private suspend fun evaluateBreakoutCandidate(symbol: String, metrics: MarketMetrics, candle: Candle) {
        val cfg = config
        val atr = metrics.atr14
        if (!atr.isFinite() || atr <= 0.0) return

        val range = candle.h - candle.l
        if (!range.isFinite() || range <= 0.0) return

        val bodyEff = abs(candle.c - candle.o) / range
        if (bodyEff < cfg.bodyEfficiencyMin) return

        var candidateDir: Direction? = null
        var candidateBarrier: LiquidityBarrier? = null

        for (b in metrics.barriers) {
            if (b.consumed) continue
            if (b.kind == BarrierKind.PDH || b.kind == BarrierKind.SWING_HIGH) {
                if (candle.c > b.level + cfg.breakoutAtrMult * atr && candle.o <= b.level + atr) {
                    if (candidateBarrier == null || b.level > candidateBarrier.level) {
                        candidateBarrier = b
                        candidateDir = Direction.LONG
                    }
                }
            }
        }

        if (candidateBarrier == null) {
            for (b in metrics.barriers) {
                if (b.consumed) continue
                if (b.kind == BarrierKind.PDL || b.kind == BarrierKind.SWING_LOW) {
                    if (candle.c < b.level - cfg.breakoutAtrMult * atr && candle.o >= b.level - atr) {
                        if (candidateBarrier == null || b.level < candidateBarrier.level) {
                            candidateBarrier = b
                            candidateDir = Direction.SHORT
                        }
                    }
                }
            }
        }

        val barrier = candidateBarrier ?: return
        val dir = candidateDir ?: return

        if (metrics.rvol20 < cfg.rvolMin) {
            delegate.onLog(
                symbol,
                "FILTER_REJECT",
                AuditSeverity.INFO,
                "Ruptura $dir sobre ${barrier.kind} (${HyperliquidFormatters.formatNum(barrier.level)}) descartada: RVOL ${HyperliquidFormatters.formatNum(metrics.rvol20)} < ${cfg.rvolMin}."
            )
            return
        }

        val deltaOi = metrics.deltaOiPct
        if (deltaOi == null) {
            delegate.onLog(
                symbol,
                "FILTER_REJECT",
                AuditSeverity.INFO,
                "Ruptura $dir en $symbol descartada: ventana ΔOI% de 5 min acumulando (${metrics.oiSamplesCount}/30 muestras)."
            )
            return
        }

        if (deltaOi < cfg.shortSqueezeOiPct) {
            delegate.onLog(
                symbol,
                "SHORT_SQUEEZE",
                AuditSeverity.WARNING,
                "DESCARTADO Short Squeeze / Liquidaciones en $symbol: ΔOI% = ${HyperliquidFormatters.formatNum(deltaOi)}% (< ${cfg.shortSqueezeOiPct}%)."
            )
            return
        }

        if (deltaOi <= cfg.deltaOiMinPct) {
            delegate.onLog(
                symbol,
                "FILTER_REJECT",
                AuditSeverity.INFO,
                "Ruptura $dir descartada: ΔOI% = ${HyperliquidFormatters.formatNum(deltaOi)}% <= +${cfg.deltaOiMinPct}% (sin dinero nuevo)."
            )
            return
        }

        val cvdPass = if (dir == Direction.LONG) metrics.deltaCvd > 0.0 else metrics.deltaCvd < 0.0
        if (!cvdPass) {
            delegate.onLog(
                symbol,
                "FILTER_REJECT",
                AuditSeverity.INFO,
                "Ruptura $dir descartada: ΔCVD (${HyperliquidFormatters.formatNum(metrics.deltaCvd)}) no confirma presión agresiva."
            )
            return
        }

        val openPositions = delegate.getOpenPositionsCount()
        val activeRiskPct = delegate.getTotalRiskPctActive()
        if (openPositions >= cfg.maxOpenPositions) {
            delegate.onLog(
                symbol,
                "RISK_CAP",
                AuditSeverity.WARNING,
                "Entrada bloqueada: tope maxOpenPositions ($openPositions/${cfg.maxOpenPositions}) alcanzado."
            )
            return
        }
        if (activeRiskPct + cfg.riskPct > cfg.maxTotalRiskPct) {
            delegate.onLog(
                symbol,
                "RISK_CAP",
                AuditSeverity.WARNING,
                "Entrada bloqueada: riesgo global ${HyperliquidFormatters.formatNum(activeRiskPct + cfg.riskPct)}% excede maxTotalRiskPct (${cfg.maxTotalRiskPct}%)."
            )
            return
        }

        val entryZoneZ = if (dir == Direction.LONG) {
            barrier.level + cfg.pullbackZoneAtrMult * atr
        } else {
            barrier.level - cfg.pullbackZoneAtrMult * atr
        }

        val slPrice = if (dir == Direction.LONG) {
            barrier.level - cfg.slAtrMult * atr
        } else {
            barrier.level + cfg.slAtrMult * atr
        }

        val riskDistanceR = abs(entryZoneZ - slPrice)
        if (!riskDistanceR.isFinite() || riskDistanceR <= 0.0) return

        val avail = delegate.getAvailableBalance()
        if (!avail.isFinite() || avail <= 0.0) return

        val riskUsd = avail * (cfg.riskPct / 100.0)
        val plannedSize = riskUsd / riskDistanceR
        if (!plannedSize.isFinite() || plannedSize <= 0.0) return

        val tp1Price = if (dir == Direction.LONG) {
            entryZoneZ + cfg.tp1RMult * riskDistanceR
        } else {
            entryZoneZ - cfg.tp1RMult * riskDistanceR
        }

        val breakoutAtrDist = if (dir == Direction.LONG) {
            (candle.c - barrier.level) / atr
        } else {
            (barrier.level - candle.c) / atr
        }

        val setup = ActiveSetup(
            direction = dir,
            barrierId = barrier.id,
            barrierLevel = barrier.level,
            barrierKind = barrier.kind,
            entryZoneZ = entryZoneZ,
            slPrice = slPrice,
            tp1Price = tp1Price,
            riskDistanceR = riskDistanceR,
            impulseVol = candle.v,
            breakoutAtrDist = breakoutAtrDist,
            armedAtMs = System.currentTimeMillis(),
            barsWaited = 0,
            entryOrderOid = null,
            entryOrderCloid = null,
            plannedSize = plannedSize
        )

        if (delegate.armPullbackOrder(symbol, setup)) {
            updateSymbolState(symbol) {
                it.copy(state = StrategyState.PULLBACK_ARMED, setup = setup)
            }
            delegate.persistState()
        }
    }

    private suspend fun checkPullbackShield(
        symbol: String,
        metrics: MarketMetrics,
        candle: Candle,
        isCandleClose: Boolean
    ) {
        val symState = getSymbolState(symbol)
        val setup = symState.setup ?: return
        val cfg = config
        val atr = metrics.atr14
        if (!atr.isFinite() || atr <= 0.0) return

        val livePx = if (metrics.markPx > 0.0) metrics.markPx else candle.c
        val retracingTowardZ = if (setup.direction == Direction.LONG) {
            candle.l <= setup.entryZoneZ + 0.35 * atr || livePx <= setup.entryZoneZ + 0.35 * atr
        } else {
            candle.h >= setup.entryZoneZ - 0.35 * atr || livePx >= setup.entryZoneZ - 0.35 * atr
        }

        val priceInZone = if (setup.direction == Direction.LONG) {
            candle.l <= setup.entryZoneZ || livePx <= setup.entryZoneZ
        } else {
            candle.h >= setup.entryZoneZ || livePx >= setup.entryZoneZ
        }

        val rangeAtr = (candle.h - candle.l) / atr
        val adverseCvd = if (setup.direction == Direction.LONG) metrics.deltaCvd < 0.0 else metrics.deltaCvd > 0.0

        if (retracingTowardZ && rangeAtr > cfg.toxicFlowRangeAtrMult && adverseCvd) {
            val stage = if (priceInZone) "al tocar Z" else "preventivo intravela rumbo a Z"
            val reason = "TOXIC FLOW ($stage ${HyperliquidFormatters.formatNum(setup.entryZoneZ)}): rango ${HyperliquidFormatters.formatNum(rangeAtr)}x ATR (> ${cfg.toxicFlowRangeAtrMult}x) y ΔCVD adverso (${HyperliquidFormatters.formatNum(metrics.deltaCvd)})."
            abortPullbackAndConsumeBarrier(symbol, setup, reason)
            return
        }

        if (retracingTowardZ &&
            setup.impulseVol > 0.0 &&
            candle.v >= cfg.pullbackVolMaxRatio * setup.impulseVol
        ) {
            val pctMax = (cfg.pullbackVolMaxRatio * 100.0).toInt()
            val reason = "VOLUMEN PULLBACK EXCESIVO: volPullback (${HyperliquidFormatters.formatNum(candle.v)}) >= $pctMax% de impulseVol (${HyperliquidFormatters.formatNum(setup.impulseVol)})."
            abortPullbackAndConsumeBarrier(symbol, setup, reason)
            return
        }

        if (isCandleClose) {
            val nextBars = setup.barsWaited + 1
            if (nextBars > cfg.pullbackExpirationBars) {
                val reason = "EXPIRACIÓN PULLBACK: superadas ${cfg.pullbackExpirationBars} velas sin llenarse."
                delegate.cancelPullbackOrder(symbol, setup, reason)
                updateSymbolState(symbol) { it.copy(state = StrategyState.IDLE, setup = null) }
                delegate.persistState()
            } else {
                updateSymbolState(symbol) { it.copy(setup = setup.copy(barsWaited = nextBars)) }
            }
        }
    }

    private suspend fun abortPullbackAndConsumeBarrier(symbol: String, setup: ActiveSetup, reason: String) {
        delegate.cancelPullbackOrder(symbol, setup, reason)
        consumeBarrier(symbol, setup.barrierId)
        updateSymbolState(symbol) { it.copy(state = StrategyState.IDLE, setup = null) }
        delegate.persistState()
    }

    fun consumeBarrier(symbol: String, barrierId: String) {
        val cooldown = config.barrierCooldownBars
        updateSymbolState(symbol) { st ->
            st.copy(consumedLevels = st.consumedLevels + (barrierId to cooldown))
        }
        marketData.markBarrierConsumed(symbol, barrierId, cooldown)
    }

    private fun syncConsumedFromMarketData(symbol: String, barriers: List<LiquidityBarrier>) {
        val nextConsumed = barriers
            .filter { it.consumed && it.cooldownBarsRemaining > 0 }
            .associate { it.id to it.cooldownBarsRemaining }
        updateSymbolState(symbol) { it.copy(consumedLevels = nextConsumed) }
    }

    fun computeBreakEvenPrice(direction: Direction, entryPrice: Double): Double {
        val feeBuffer = HyperliquidFormatters.MAKER_FEE_RATE + HyperliquidFormatters.TAKER_FEE_RATE
        return if (direction == Direction.LONG) entryPrice * (1.0 + feeBuffer) else entryPrice * (1.0 - feeBuffer)
    }
}
