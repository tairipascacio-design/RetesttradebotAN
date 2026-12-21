package com.example.engine

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

class ExecutionEngine(
    private val context: Context,
    private val marketData: MarketDataEngine,
    initialConfig: EngineConfig,
    private val scope: CoroutineScope
) : StrategyActionDelegate {

    companion object {
        private const val STATE_FILE = "engine_state.json"
        private const val SWEEPER_INTERVAL_MS = 20_000L
        private const val MAX_AUDIT_LOGS = 200
    }

    private val json = Json {
        prettyPrint = false
        ignoreUnknownKeys = true
    }
    private val random = SecureRandom()
    private val symbolLocks = ConcurrentHashMap<String, Mutex>()
    private val auditLog = CopyOnWriteArrayList<AuditLogEntry>()

    @Volatile private var config: EngineConfig = initialConfig
    @Volatile private var killSwitchActive = false
    @Volatile private var paperBalance = initialConfig.paperInitialBalance
    @Volatile private var paperRealizedPnl = 0.0
    @Volatile private var positiveClosedTradesCount = 0
    @Volatile private var lastPositiveTradePnl = 0.0

    private var strategy: StrategyEngine? = null
    private var onStateBroadcast: (() -> Unit)? = null
    private var sweeperJob: Job? = null

    private fun lockFor(symbol: String): Mutex = symbolLocks.computeIfAbsent(symbol) { Mutex() }

    private fun generateCloid(): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        return "0x" + bytes.joinToString("") { "%02x".format(it) }
    }

    fun bindStrategy(strategy: StrategyEngine, onStateBroadcast: () -> Unit) {
        this.strategy = strategy
        this.onStateBroadcast = onStateBroadcast
    }

    fun initialize() {
        loadPersistedState()
        if (auditLog.isEmpty()) {
            onLog(
                "GLOBAL",
                "ENGINE_BOOT",
                AuditSeverity.INFO,
                "Motor Apex Perps iniciado en modo PAPER (simulación segura con datos públicos de Hyperliquid Mainnet)."
            )
        }
        sweeperJob?.cancel()
        sweeperJob = scope.launch(Dispatchers.Default) {
            while (isActive) {
                delay(SWEEPER_INTERVAL_MS)
                runSweeper()
            }
        }
    }

    fun stop() {
        sweeperJob?.cancel()
        persistState()
    }

    fun getConfig(): EngineConfig = config

    fun updateConfig(
        riskPct: Double,
        maxOpenPositions: Int,
        maxTotalRiskPct: Double,
        breakoutAtrMult: Double,
        rvolMin: Double,
        deltaOiMinPct: Double,
        pullbackExpirationBars: Int,
        barrierCooldownBars: Int
    ): EngineConfig {
        val current = config
        val next = current.copy(
            riskPct = riskPct.coerceIn(0.05, 5.0),
            maxOpenPositions = maxOpenPositions.coerceIn(1, 10),
            maxTotalRiskPct = maxTotalRiskPct.coerceIn(0.1, 10.0),
            breakoutAtrMult = breakoutAtrMult.coerceIn(0.05, 3.0),
            rvolMin = rvolMin.coerceIn(0.5, 10.0),
            deltaOiMinPct = deltaOiMinPct.coerceIn(0.05, 20.0),
            pullbackExpirationBars = pullbackExpirationBars.coerceIn(1, 24),
            barrierCooldownBars = barrierCooldownBars.coerceIn(1, 72)
        )
        config = next
        strategy?.updateConfig(next)
        persistState()
        onLog(
            "GLOBAL",
            "CONFIG",
            AuditSeverity.INFO,
            "Parámetros actualizados: Riesgo ${HyperliquidFormatters.formatNum(next.riskPct)}%, MaxPos ${next.maxOpenPositions}, RiesgoGlobal ${HyperliquidFormatters.formatNum(next.maxTotalRiskPct)}%, RVOL>=${HyperliquidFormatters.formatNum(next.rvolMin, 1)}, ΔOI%>${HyperliquidFormatters.formatNum(next.deltaOiMinPct)}%."
        )
        onStateBroadcast?.invoke()
        return next
    }

    fun resetPaperAccount() {
        paperBalance = config.paperInitialBalance
        paperRealizedPnl = 0.0
        positiveClosedTradesCount = 0
        lastPositiveTradePnl = 0.0
        strategy?.let { st ->
            for (sym in config.symbols) {
                st.updateSymbolState(sym) {
                    SymbolPersistedState(symbol = sym)
                }
            }
        }
        killSwitchActive = false
        persistState()
        onLog(
            "GLOBAL",
            "PAPER_RESET",
            AuditSeverity.EXECUTION,
            "Cuenta de simulación PAPER reiniciada a ${HyperliquidFormatters.formatUsd(config.paperInitialBalance)}."
        )
        onStateBroadcast?.invoke()
    }

    override fun isKillSwitchActive(): Boolean = killSwitchActive

    fun resetKillSwitch() {
        killSwitchActive = false
        persistState()
        onLog(
            "GLOBAL",
            "KILL_SWITCH",
            AuditSeverity.WARNING,
            "Kill Switch desactivado manualmente. Motor listo para evaluar nuevas rupturas."
        )
        onStateBroadcast?.invoke()
    }

    override fun getAvailableBalance(): Double = max(0.0, paperBalance - getPaperMarginUsed())

    private fun getPaperMarginUsed(): Double {
        val st = strategy ?: return 0.0
        var margin = 0.0
        for (symState in st.getAllStates()) {
            val pos = symState.position ?: continue
            margin += (pos.entryPrice * pos.remainingSize) / 5.0
        }
        return margin
    }

    override fun getOpenPositionsCount(): Int {
        val st = strategy ?: return 0
        return st.getAllStates().count { it.state == StrategyState.IN_POSITION || it.state == StrategyState.TRAILING }
    }

    override fun getTotalRiskPctActive(): Double {
        val st = strategy ?: return 0.0
        var total = 0.0
        for (s in st.getAllStates()) {
            if ((s.state == StrategyState.IN_POSITION || s.state == StrategyState.TRAILING) && s.position != null) {
                total += s.position.riskPctUsed
            } else if (s.state == StrategyState.PULLBACK_ARMED && s.setup != null) {
                total += config.riskPct
            }
        }
        return total
    }

    fun getAccountSummary(): AccountSummary {
        var paperUnrealized = 0.0
        strategy?.getAllStates()?.forEach { s ->
            paperUnrealized += s.position?.unrealizedPnl ?: 0.0
        }
        val marginUsed = getPaperMarginUsed()
        return AccountSummary(
            mode = TradingMode.PAPER,
            availableBalance = max(0.0, paperBalance - marginUsed),
            accountValue = paperBalance + paperUnrealized,
            totalMarginUsed = marginUsed,
            realizedPnl = paperRealizedPnl,
            unrealizedPnl = paperUnrealized,
            openPositionsCount = getOpenPositionsCount(),
            totalRiskPctActive = getTotalRiskPctActive(),
            makerFeeRate = HyperliquidFormatters.MAKER_FEE_RATE,
            takerFeeRate = HyperliquidFormatters.TAKER_FEE_RATE,
            positiveClosedTradesCount = positiveClosedTradesCount,
            lastPositiveTradePnl = lastPositiveTradePnl
        )
    }

    fun getAuditLog(): List<AuditLogEntry> = auditLog.toList()

    override fun onLog(symbol: String, category: String, severity: AuditSeverity, message: String) {
        val entry = AuditLogEntry(
            id = "${System.currentTimeMillis()}-${random.nextInt(1_000_000)}",
            timestamp = System.currentTimeMillis(),
            symbol = symbol,
            category = category,
            severity = severity,
            message = message
        )
        auditLog.add(0, entry)
        while (auditLog.size > MAX_AUDIT_LOGS) {
            try {
                auditLog.removeAt(auditLog.size - 1)
            } catch (_: IndexOutOfBoundsException) {
                break
            }
        }
        onStateBroadcast?.invoke()
    }

    override suspend fun armPullbackOrder(symbol: String, setup: ActiveSetup): Boolean {
        return lockFor(symbol).withLock {
            if (killSwitchActive) return@withLock false
            val metrics = marketData.getMetrics(symbol)
            if (metrics == null || metrics.feedStale) {
                onLog(symbol, "EXECUTION", AuditSeverity.WARNING, "Orden Post-Only abortada: feed $symbol en estado STALE.")
                return@withLock false
            }

            val szDec = marketData.getSzDecimals(symbol)
            val pxStr = HyperliquidFormatters.formatOrderPrice(setup.entryZoneZ, szDec)
            val szStr = HyperliquidFormatters.formatOrderSize(setup.plannedSize, szDec)
            if (pxStr == null || szStr == null) {
                onLog(symbol, "EXECUTION", AuditSeverity.WARNING, "Error de precisión en $symbol: precio=${setup.entryZoneZ}, size=${setup.plannedSize}.")
                return@withLock false
            }

            val pxNum = pxStr.toDoubleOrNull() ?: return@withLock false
            val szNum = szStr.toDoubleOrNull() ?: return@withLock false
            val notional = pxNum * szNum

            if (!notional.isFinite() || notional < HyperliquidFormatters.MIN_NOTIONAL_USD) {
                onLog(
                    symbol,
                    "PRE_ORDER_ABORT",
                    AuditSeverity.WARNING,
                    "Orden abortada en $symbol: notional ${HyperliquidFormatters.formatUsd(notional)} < mínimo $${HyperliquidFormatters.MIN_NOTIONAL_USD} USD."
                )
                return@withLock false
            }

            val updatedSetup = setup.copy(
                entryZoneZ = pxNum,
                plannedSize = szNum,
                entryOrderCloid = generateCloid(),
                entryOrderOid = System.currentTimeMillis() % 1_000_000_000L
            )
            strategy?.updateSymbolState(symbol) {
                it.copy(state = StrategyState.PULLBACK_ARMED, setup = updatedSetup)
            }
            onLog(
                symbol,
                "PULLBACK_ARMED",
                AuditSeverity.SIGNAL,
                "[PAPER] Límite Post-Only (Alo) ${updatedSetup.direction} armada en Z=$pxStr | sz=$szStr (${HyperliquidFormatters.formatUsd(notional)}) | SL=${HyperliquidFormatters.formatNum(updatedSetup.slPrice)} | TP1=${HyperliquidFormatters.formatNum(updatedSetup.tp1Price)}."
            )
            true
        }
    }

    override suspend fun cancelPullbackOrder(symbol: String, setup: ActiveSetup, reason: String) {
        lockFor(symbol).withLock {
            onLog(symbol, "PULLBACK_CANCEL", AuditSeverity.WARNING, "[PAPER] $reason")
        }
    }

    suspend fun onMarketTickForPaperExecution(symbol: String, price: Double) {
        val st = strategy ?: return
        if (!price.isFinite() || price <= 0.0) return
        val symState = st.getSymbolState(symbol)

        if (symState.state == StrategyState.PULLBACK_ARMED && symState.setup != null) {
            val setup = symState.setup
            val crossed = if (setup.direction == Direction.LONG) price <= setup.entryZoneZ else price >= setup.entryZoneZ
            if (crossed) {
                onEntryFilled(symbol, setup.entryZoneZ, setup.plannedSize)
            }
            return
        }

        if ((symState.state == StrategyState.IN_POSITION || symState.state == StrategyState.TRAILING) && symState.position != null) {
            val pos = symState.position
            val hitSl = if (pos.direction == Direction.LONG) price <= pos.slPrice else price >= pos.slPrice
            if (hitSl) {
                closePaperPosition(symbol, pos, pos.slPrice, if (pos.tp1Hit) "TRAILING_SL" else "INITIAL_SL")
                return
            }
            if (!pos.tp1Hit) {
                val hitTp1 = if (pos.direction == Direction.LONG) price >= pos.tp1Price else price <= pos.tp1Price
                if (hitTp1) {
                    handlePaperTp1Hit(symbol, pos)
                }
            }
        }
    }

    private suspend fun onEntryFilled(symbol: String, fillPrice: Double, fillSize: Double) {
        lockFor(symbol).withLock {
            val st = strategy ?: return@withLock
            val symState = st.getSymbolState(symbol)
            if (symState.state != StrategyState.PULLBACK_ARMED) return@withLock
            val setup = symState.setup ?: return@withLock

            val entryFee = fillPrice * fillSize * HyperliquidFormatters.MAKER_FEE_RATE
            paperBalance -= entryFee

            val riskDistanceR = abs(fillPrice - setup.slPrice)
            val tp1Price = if (setup.direction == Direction.LONG) {
                fillPrice + config.tp1RMult * riskDistanceR
            } else {
                fillPrice - config.tp1RMult * riskDistanceR
            }

            val szDec = marketData.getSzDecimals(symbol)
            val halfSz = HyperliquidFormatters.formatOrderSize(fillSize * 0.5, szDec)?.toDoubleOrNull() ?: 0.0
            val remSz = HyperliquidFormatters.formatOrderSize(max(0.0, fillSize - halfSz), szDec)?.toDoubleOrNull() ?: 0.0

            val collapseTp1 = halfSz <= 0.0 ||
                remSz <= 0.0 ||
                halfSz * tp1Price < HyperliquidFormatters.TP1_SAFE_MIN_NOTIONAL_USD ||
                remSz * fillPrice < HyperliquidFormatters.TP1_SAFE_MIN_NOTIONAL_USD

            val pos = ActivePosition(
                direction = setup.direction,
                entryPrice = fillPrice,
                initialSize = fillSize,
                remainingSize = fillSize,
                slPrice = setup.slPrice,
                tp1Price = tp1Price,
                riskDistanceR = riskDistanceR,
                tp1Hit = false,
                collapsedTp1 = collapseTp1,
                highestPrice = fillPrice,
                lowestPrice = fillPrice,
                slOrderOid = null,
                tp1OrderOid = null,
                openedAtMs = System.currentTimeMillis(),
                barrierId = setup.barrierId,
                barrierLevel = setup.barrierLevel,
                riskPctUsed = config.riskPct,
                unrealizedPnl = 0.0,
                feesPaid = entryFee
            )

            st.updateSymbolState(symbol) {
                it.copy(state = StrategyState.IN_POSITION, setup = null, position = pos)
            }
            st.consumeBarrier(symbol, pos.barrierId)

            val tpMode = if (collapseTp1) "COLAPSADO 100% por minNotional" else "50% parcial + BE"
            onLog(
                symbol,
                "ENTRY_FILLED",
                AuditSeverity.EXECUTION,
                "[PAPER] Entrada ${pos.direction} ejecutada @ ${HyperliquidFormatters.formatNum(fillPrice)} | sz=$fillSize | SL=${HyperliquidFormatters.formatNum(pos.slPrice)} | TP1=${HyperliquidFormatters.formatNum(pos.tp1Price)} ($tpMode)."
            )
            persistState()
        }
    }

    private suspend fun handlePaperTp1Hit(symbol: String, pos: ActivePosition) {
        lockFor(symbol).withLock {
            val st = strategy ?: return@withLock
            if (pos.tp1Hit) return@withLock

            if (pos.collapsedTp1) {
                val gross = if (pos.direction == Direction.LONG) {
                    (pos.tp1Price - pos.entryPrice) * pos.remainingSize
                } else {
                    (pos.entryPrice - pos.tp1Price) * pos.remainingSize
                }
                val fee = pos.tp1Price * pos.remainingSize * HyperliquidFormatters.MAKER_FEE_RATE
                val net = gross - fee
                paperBalance += net
                paperRealizedPnl += net
                if (net > 0.0) {
                    positiveClosedTradesCount += 1
                    lastPositiveTradePnl = net
                }
                onLog(
                    symbol,
                    "TP1_COLLAPSED_EXIT",
                    AuditSeverity.EXECUTION,
                    "[PAPER] TP1 (100% colapsado) cobrado @ ${HyperliquidFormatters.formatNum(pos.tp1Price)} | PnL neto: ${HyperliquidFormatters.formatUsd(net, true)}."
                )
                st.updateSymbolState(symbol) { it.copy(state = StrategyState.IDLE, position = null) }
                persistState()
                return@withLock
            }

            val szDec = marketData.getSzDecimals(symbol)
            val closedSz = HyperliquidFormatters.formatOrderSize(pos.remainingSize * 0.5, szDec)?.toDoubleOrNull()
                ?: (pos.remainingSize * 0.5)
            val remSz = max(0.0, pos.remainingSize - closedSz)

            val gross = if (pos.direction == Direction.LONG) {
                (pos.tp1Price - pos.entryPrice) * closedSz
            } else {
                (pos.entryPrice - pos.tp1Price) * closedSz
            }
            val fee = pos.tp1Price * closedSz * HyperliquidFormatters.MAKER_FEE_RATE
            val net = gross - fee
            paperBalance += net
            paperRealizedPnl += net
            if (net > 0.0) {
                positiveClosedTradesCount += 1
                lastPositiveTradePnl = net
            }

            val beSl = st.computeBreakEvenPrice(pos.direction, pos.entryPrice)
            st.updateSymbolState(symbol) {
                it.copy(
                    state = StrategyState.TRAILING,
                    position = pos.copy(
                        tp1Hit = true,
                        remainingSize = remSz,
                        feesPaid = pos.feesPaid + fee,
                        slPrice = beSl
                    )
                )
            }
            onLog(
                symbol,
                "TP1_PARTIAL",
                AuditSeverity.EXECUTION,
                "[PAPER] TP1 (50%, sz=$closedSz) cobrado @ ${HyperliquidFormatters.formatNum(pos.tp1Price)} (${HyperliquidFormatters.formatUsd(net, true)}). SL movido a Break-Even (${HyperliquidFormatters.formatNum(beSl)}). Modo TRAILING activo."
            )
            persistState()
        }
    }

    private suspend fun closePaperPosition(symbol: String, pos: ActivePosition, exitPrice: Double, reason: String) {
        lockFor(symbol).withLock {
            val st = strategy ?: return@withLock
            if (st.getSymbolState(symbol).position == null) return@withLock
            val gross = if (pos.direction == Direction.LONG) {
                (exitPrice - pos.entryPrice) * pos.remainingSize
            } else {
                (pos.entryPrice - exitPrice) * pos.remainingSize
            }
            val fee = exitPrice * pos.remainingSize * HyperliquidFormatters.TAKER_FEE_RATE
            val net = gross - fee
            paperBalance += net
            paperRealizedPnl += net
            if (net > 0.0) {
                positiveClosedTradesCount += 1
                lastPositiveTradePnl = net
            }
            onLog(
                symbol,
                reason,
                if (net >= 0.0) AuditSeverity.EXECUTION else AuditSeverity.WARNING,
                "[PAPER] Posición cerrada ($reason) @ ${HyperliquidFormatters.formatNum(exitPrice)} | sz=${pos.remainingSize} | PnL neto: ${HyperliquidFormatters.formatUsd(net, true)}."
            )
            st.updateSymbolState(symbol) { it.copy(state = StrategyState.IDLE, position = null) }
            persistState()
        }
    }

    override suspend fun updateTrailingStopOrder(symbol: String, position: ActivePosition, newSlPrice: Double) {
        lockFor(symbol).withLock {
            val st = strategy ?: return@withLock
            val szDec = marketData.getSzDecimals(symbol)
            val rounded = HyperliquidFormatters.formatOrderPrice(newSlPrice, szDec)?.toDoubleOrNull() ?: return@withLock
            if (position.direction == Direction.LONG && rounded <= position.slPrice) return@withLock
            if (position.direction == Direction.SHORT && rounded >= position.slPrice) return@withLock
            if (abs(rounded - position.slPrice) / position.slPrice < 0.0005) return@withLock

            val prevSl = position.slPrice
            st.updateSymbolState(symbol) { s ->
                val curPos = s.position ?: return@updateSymbolState s
                s.copy(position = curPos.copy(slPrice = rounded))
            }
            onLog(
                symbol,
                "TRAILING_MOVE",
                AuditSeverity.INFO,
                "[PAPER] Trailing SL movido a favor: ${HyperliquidFormatters.formatNum(prevSl)} -> ${HyperliquidFormatters.formatNum(rounded)}."
            )
            persistState()
        }
    }

    private suspend fun runSweeper() {
        val st = strategy ?: return
        val now = System.currentTimeMillis()
        for (symState in st.getAllStates()) {
            val setup = symState.setup ?: continue
            if (symState.state == StrategyState.PULLBACK_ARMED) {
                val ageMs = now - setup.armedAtMs
                if (setup.barsWaited > config.pullbackExpirationBars || ageMs > config.pullbackExpirationBars * 3_600_000L) {
                    cancelPullbackOrder(
                        symState.symbol,
                        setup,
                        "ESCOBA 20s: orden pullback expirada tras ${setup.barsWaited} velas."
                    )
                    st.updateSymbolState(symState.symbol) { it.copy(state = StrategyState.IDLE, setup = null) }
                    persistState()
                }
            }
        }
    }

    suspend fun executeKillSwitch() {
        killSwitchActive = true
        onLog(
            "GLOBAL",
            "KILL_SWITCH",
            AuditSeverity.CRITICAL,
            "KILL SWITCH ACTIVADO: cancelando todas las órdenes simuladas y cerrando posiciones a mercado inmediatamente."
        )
        val st = strategy
        if (st != null) {
            for (symState in st.getAllStates()) {
                when (symState.state) {
                    StrategyState.PULLBACK_ARMED -> {
                        val setup = symState.setup
                        if (setup != null) {
                            cancelPullbackOrder(symState.symbol, setup, "KILL SWITCH: orden pullback cancelada.")
                        }
                        st.updateSymbolState(symState.symbol) { it.copy(state = StrategyState.IDLE, setup = null) }
                    }
                    StrategyState.IN_POSITION, StrategyState.TRAILING -> {
                        val pos = symState.position
                        if (pos != null) {
                            val m = marketData.getMetrics(symState.symbol)
                            val exitPx = if (m != null && m.markPx > 0.0) m.markPx else pos.entryPrice
                            closePaperPosition(symState.symbol, pos, exitPx, "KILL_SWITCH_MARKET")
                        }
                    }
                    else -> {}
                }
            }
        }
        persistState()
        onStateBroadcast?.invoke()
    }

    /**
     * Triggers a simulated winning paper close strictly for testing the cash register audio & counter.
     * Wait — only keep features from the original app! In the original app audio preview buttons
     * play sound directly without modifying trade count; we keep that exact behavior.
     */
    override fun persistState() {
        val st = strategy ?: return
        try {
            val payload = PersistedEngineFile(
                version = 1,
                savedAtMs = System.currentTimeMillis(),
                killSwitchActive = killSwitchActive,
                config = config,
                paperBalance = paperBalance,
                paperRealizedPnl = paperRealizedPnl,
                positiveClosedTradesCount = positiveClosedTradesCount,
                lastPositiveTradePnl = lastPositiveTradePnl,
                symbols = st.getAllStates(),
                auditLog = auditLog.take(MAX_AUDIT_LOGS)
            )
            val file = File(context.filesDir, STATE_FILE)
            val tmp = File(context.filesDir, "$STATE_FILE.tmp")
            tmp.writeText(json.encodeToString(payload))
            if (!tmp.renameTo(file)) {
                file.writeText(json.encodeToString(payload))
                tmp.delete()
            }
        } catch (_: Throwable) {
            // Never throw during state transition
        }
    }

    private fun loadPersistedState() {
        val st = strategy ?: return
        val file = File(context.filesDir, STATE_FILE)
        if (!file.exists()) return
        try {
            val parsed = json.decodeFromString<PersistedEngineFile>(file.readText())
            killSwitchActive = parsed.killSwitchActive
            paperBalance = if (parsed.paperBalance.isFinite()) parsed.paperBalance else config.paperInitialBalance
            paperRealizedPnl = if (parsed.paperRealizedPnl.isFinite()) parsed.paperRealizedPnl else 0.0
            positiveClosedTradesCount = max(0, parsed.positiveClosedTradesCount)
            lastPositiveTradePnl = if (parsed.lastPositiveTradePnl.isFinite()) parsed.lastPositiveTradePnl else 0.0
            config = parsed.config.copy(mode = TradingMode.PAPER)
            st.updateConfig(config)
            st.hydrateStates(parsed.symbols)
            auditLog.clear()
            auditLog.addAll(parsed.auditLog.take(MAX_AUDIT_LOGS))
        } catch (_: Throwable) {
            // Corrupt state falls back to clean defaults
        }
    }
}
