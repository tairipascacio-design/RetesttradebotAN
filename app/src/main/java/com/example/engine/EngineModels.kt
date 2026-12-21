package com.example.engine

import kotlinx.serialization.Serializable

@Serializable
enum class TradingMode { PAPER }

@Serializable
enum class StrategyState { IDLE, PULLBACK_ARMED, IN_POSITION, TRAILING, STALE }

@Serializable
enum class Direction { LONG, SHORT }

@Serializable
enum class BarrierKind { PDH, PDL, SWING_HIGH, SWING_LOW }

@Serializable
enum class AuditSeverity { INFO, SIGNAL, EXECUTION, WARNING, CRITICAL }

@Serializable
data class Candle(
    val t: Long,
    val closeT: Long,
    val o: Double,
    val h: Double,
    val l: Double,
    val c: Double,
    val v: Double,
    val n: Int,
    val closed: Boolean
)

@Serializable
data class LiquidityBarrier(
    val id: String,
    val symbol: String,
    val kind: BarrierKind,
    val level: Double,
    val timestamp: Long,
    val consumed: Boolean,
    val cooldownBarsRemaining: Int
)

@Serializable
data class OpenInterestSnapshot(
    val timestamp: Long,
    val oi: Double
)

data class MarketMetrics(
    val symbol: String,
    val markPx: Double,
    val midPx: Double,
    val bestBid: Double,
    val bestAsk: Double,
    val atr14: Double,
    val rvol20: Double,
    val smaVol20: Double,
    val deltaCvd: Double,
    val deltaOiPct: Double?,
    val oiActual: Double,
    val oi5mAgo: Double?,
    val fundingRate: Double,
    val dayNtlVlm: Double,
    val candleOpen: Double,
    val candleHigh: Double,
    val candleLow: Double,
    val candleClose: Double,
    val candleVolume: Double,
    val candleStartMs: Long,
    val bodyEfficiency: Double,
    val rangeAtrRatio: Double,
    val barriers: List<LiquidityBarrier>,
    val nearestLongBarrier: LiquidityBarrier?,
    val nearestShortBarrier: LiquidityBarrier?,
    val lastMsgAt: Long,
    val feedStale: Boolean,
    val candleCount1h: Int,
    val oiSamplesCount: Int
)

@Serializable
data class ActiveSetup(
    val direction: Direction,
    val barrierId: String,
    val barrierLevel: Double,
    val barrierKind: BarrierKind,
    val entryZoneZ: Double,
    val slPrice: Double,
    val tp1Price: Double,
    val riskDistanceR: Double,
    val impulseVol: Double,
    val breakoutAtrDist: Double,
    val armedAtMs: Long,
    val barsWaited: Int,
    val entryOrderOid: Long?,
    val entryOrderCloid: String?,
    val plannedSize: Double
)

@Serializable
data class ActivePosition(
    val direction: Direction,
    val entryPrice: Double,
    val initialSize: Double,
    val remainingSize: Double,
    val slPrice: Double,
    val tp1Price: Double,
    val riskDistanceR: Double,
    val tp1Hit: Boolean,
    val collapsedTp1: Boolean,
    val highestPrice: Double,
    val lowestPrice: Double,
    val slOrderOid: Long?,
    val tp1OrderOid: Long?,
    val openedAtMs: Long,
    val barrierId: String,
    val barrierLevel: Double,
    val riskPctUsed: Double,
    val unrealizedPnl: Double,
    val feesPaid: Double
)

@Serializable
data class SymbolPersistedState(
    val symbol: String,
    val state: StrategyState = StrategyState.IDLE,
    val setup: ActiveSetup? = null,
    val position: ActivePosition? = null,
    val consumedLevels: Map<String, Int> = emptyMap(),
    val lastEvaluatedCandleT: Long = 0L
)

@Serializable
data class EngineConfig(
    val symbols: List<String> = listOf("BTC", "ETH", "SOL", "HYPE", "ARB"),
    val mode: TradingMode = TradingMode.PAPER,
    val riskPct: Double = 0.5,
    val maxOpenPositions: Int = 2,
    val maxTotalRiskPct: Double = 1.5,
    val breakoutAtrMult: Double = 0.25,
    val bodyEfficiencyMin: Double = 0.60,
    val pullbackZoneAtrMult: Double = 0.15,
    val slAtrMult: Double = 0.40,
    val tp1RMult: Double = 1.5,
    val trailingAtrMult: Double = 1.2,
    val toxicFlowRangeAtrMult: Double = 1.2,
    val pullbackVolMaxRatio: Double = 0.60,
    val rvolMin: Double = 1.8,
    val deltaOiMinPct: Double = 0.5,
    val shortSqueezeOiPct: Double = -0.5,
    val pullbackExpirationBars: Int = 6,
    val barrierCooldownBars: Int = 12,
    val paperInitialBalance: Double = 10_000.0
)

data class SignalLights(
    val breakoutOk: Boolean,
    val breakoutAtrValue: Double,
    val breakoutDirection: Direction?,
    val rvolOk: Boolean,
    val rvolValue: Double,
    val deltaOiOk: Boolean,
    val deltaOiValue: Double?,
    val shortSqueezeDetected: Boolean,
    val toxicFlowClean: Boolean,
    val toxicFlowReason: String?,
    val deltaCvdValue: Double,
    val rangeAtrValue: Double
)

data class SymbolTelemetry(
    val symbol: String,
    val effectiveState: StrategyState,
    val feedStale: Boolean,
    val lastMsgAgeMs: Long,
    val metrics: MarketMetrics?,
    val signals: SignalLights,
    val setup: ActiveSetup?,
    val position: ActivePosition?,
    val activeBarrierLevel: Double?,
    val szDecimals: Int,
    val assetId: Int?
)

@Serializable
data class AuditLogEntry(
    val id: String,
    val timestamp: Long,
    val symbol: String,
    val category: String,
    val severity: AuditSeverity,
    val message: String
)

data class AccountSummary(
    val mode: TradingMode,
    val availableBalance: Double,
    val accountValue: Double,
    val totalMarginUsed: Double,
    val realizedPnl: Double,
    val unrealizedPnl: Double,
    val openPositionsCount: Int,
    val totalRiskPctActive: Double,
    val makerFeeRate: Double,
    val takerFeeRate: Double,
    val positiveClosedTradesCount: Int,
    val lastPositiveTradePnl: Double
)

data class ConnectionStatus(
    val restEndpoint: String = "https://api.hyperliquid.xyz/info",
    val wsEndpoint: String = "wss://api.hyperliquid.xyz/ws",
    val readOnlyPublicFeed: Boolean = true,
    val simulationOnly: Boolean = true,
    val lastBootstrapAt: Long? = null,
    val lastOiPollAt: Long? = null,
    val lastError: String? = null
)

data class EngineSnapshot(
    val serverTimeMs: Long = System.currentTimeMillis(),
    val wsConnected: Boolean = false,
    val wsReconnectCount: Int = 0,
    val anyFeedStale: Boolean = true,
    val killSwitchActive: Boolean = false,
    val config: EngineConfig = EngineConfig(),
    val account: AccountSummary = AccountSummary(
        mode = TradingMode.PAPER,
        availableBalance = 10_000.0,
        accountValue = 10_000.0,
        totalMarginUsed = 0.0,
        realizedPnl = 0.0,
        unrealizedPnl = 0.0,
        openPositionsCount = 0,
        totalRiskPctActive = 0.0,
        makerFeeRate = HyperliquidFormatters.MAKER_FEE_RATE,
        takerFeeRate = HyperliquidFormatters.TAKER_FEE_RATE,
        positiveClosedTradesCount = 0,
        lastPositiveTradePnl = 0.0
    ),
    val connectionStatus: ConnectionStatus = ConnectionStatus(),
    val symbols: List<SymbolTelemetry> = emptyList(),
    val auditLog: List<AuditLogEntry> = emptyList(),
    val loading: Boolean = true
)

@Serializable
data class PersistedEngineFile(
    val version: Int = 1,
    val savedAtMs: Long,
    val killSwitchActive: Boolean,
    val config: EngineConfig,
    val paperBalance: Double,
    val paperRealizedPnl: Double,
    val positiveClosedTradesCount: Int = 0,
    val lastPositiveTradePnl: Double = 0.0,
    val symbols: List<SymbolPersistedState>,
    val auditLog: List<AuditLogEntry>
)
