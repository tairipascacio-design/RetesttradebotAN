package com.example.engine

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max

class TradingBotWorker(context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val initialConfig = EngineConfig()

    val marketData: MarketDataEngine
    val executor: ExecutionEngine
    val strategy: StrategyEngine

    private val _snapshot = MutableStateFlow(EngineSnapshot(config = initialConfig, loading = true))
    val snapshot: StateFlow<EngineSnapshot> = _snapshot.asStateFlow()

    private val lastBroadcastMs = AtomicLong(0L)
    private var heartbeatJob: Job? = null
    private var started = false

    init {
        lateinit var execRef: ExecutionEngine
        lateinit var stratRef: StrategyEngine

        marketData = MarketDataEngine(
            symbols = initialConfig.symbols,
            callbacks = object : MarketDataCallbacks {
                override fun onCandleUpdate(symbol: String, candle: Candle, isNewCandleClose: Boolean) {
                    scope.launch {
                        stratRef.onCandleUpdate(symbol, candle, isNewCandleClose)
                        scheduleBroadcast(immediate = isNewCandleClose)
                    }
                }

                override fun onTradeTick(symbol: String, price: Double, size: Double, side: String, time: Long) {
                    scope.launch {
                        stratRef.onTradeTick(symbol, price)
                        execRef.onMarketTickForPaperExecution(symbol, price)
                        scheduleBroadcast(immediate = false)
                    }
                }

                override fun onStaleChange(symbol: String, isStale: Boolean, ageMs: Long) {
                    scheduleBroadcast(immediate = true)
                }

                override fun onLog(symbol: String, category: String, severity: AuditSeverity, message: String) {
                    execRef.onLog(symbol, category, severity, message)
                }
            },
            scope = scope
        )

        execRef = ExecutionEngine(context.applicationContext, marketData, initialConfig, scope)
        stratRef = StrategyEngine(marketData, initialConfig, execRef)
        execRef.bindStrategy(stratRef) { scheduleBroadcast(immediate = true) }

        executor = execRef
        strategy = stratRef
    }

    fun start() {
        if (started) return
        started = true
        executor.initialize()
        emitSnapshot()
        scope.launch(Dispatchers.IO) {
            marketData.start()
            emitSnapshot()
        }
        heartbeatJob = scope.launch {
            while (isActive) {
                delay(1_000L)
                emitSnapshot()
            }
        }
    }

    fun stop() {
        started = false
        heartbeatJob?.cancel()
        executor.stop()
        marketData.stop()
        scope.cancel()
    }

    fun refreshNow() {
        scope.launch(Dispatchers.IO) {
            marketData.pollOpenInterestSnapshot()
            marketData.forceReconnect()
            emitSnapshot()
        }
    }

    private fun scheduleBroadcast(immediate: Boolean) {
        val now = System.currentTimeMillis()
        val prev = lastBroadcastMs.get()
        if (immediate || now - prev >= 250L) {
            if (lastBroadcastMs.compareAndSet(prev, now) || immediate) {
                lastBroadcastMs.set(now)
                emitSnapshot()
            }
        }
    }

    fun emitSnapshot() {
        val now = System.currentTimeMillis()
        val cfg = executor.getConfig()
        val symbolTelemetries = cfg.symbols.map { sym ->
            val symState = strategy.getSymbolState(sym)
            val metrics = marketData.getMetrics(sym)
            val feedStale = metrics?.feedStale ?: true
            val signals = strategy.computeSignalLights(sym, metrics)
            val effectiveState = if (feedStale) StrategyState.STALE else symState.state
            val activeBarrierLevel = symState.setup?.barrierLevel
                ?: symState.position?.barrierLevel
                ?: if (signals.breakoutDirection == Direction.SHORT) {
                    metrics?.nearestShortBarrier?.level
                } else {
                    metrics?.nearestLongBarrier?.level
                }
                ?: metrics?.nearestLongBarrier?.level

            SymbolTelemetry(
                symbol = sym,
                effectiveState = effectiveState,
                feedStale = feedStale,
                lastMsgAgeMs = if (metrics != null && metrics.lastMsgAt > 0L) max(0L, now - metrics.lastMsgAt) else -1L,
                metrics = metrics,
                signals = signals,
                setup = symState.setup,
                position = symState.position,
                activeBarrierLevel = activeBarrierLevel,
                szDecimals = marketData.getSzDecimals(sym),
                assetId = marketData.getAssetId(sym)
            )
        }

        _snapshot.value = EngineSnapshot(
            serverTimeMs = now,
            wsConnected = marketData.isWsConnected(),
            wsReconnectCount = marketData.getReconnectCount(),
            anyFeedStale = marketData.isAnyFeedStale(),
            killSwitchActive = executor.isKillSwitchActive(),
            config = cfg,
            account = executor.getAccountSummary(),
            connectionStatus = marketData.getConnectionStatus(),
            symbols = symbolTelemetries,
            auditLog = executor.getAuditLog(),
            loading = false
        )
    }
}
