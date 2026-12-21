export type StrategyState = 'IDLE' | 'PULLBACK_ARMED' | 'IN_POSITION' | 'TRAILING' | 'STALE';
export type Direction = 'LONG' | 'SHORT';
export type BarrierKind = 'PDH' | 'PDL' | 'SWING_HIGH' | 'SWING_LOW';
export type AuditSeverity = 'INFO' | 'SIGNAL' | 'EXECUTION' | 'WARNING' | 'CRITICAL';
export type ConsoleTab = 'telemetry' | 'audit' | 'controls' | 'session';

export interface Candle {
  t: number;
  T: number;
  o: number;
  h: number;
  l: number;
  c: number;
  v: number;
  n: number;
  closed: boolean;
}

export interface LiquidityBarrier {
  id: string;
  symbol: string;
  kind: BarrierKind;
  level: number;
  timestamp: number;
  consumed: boolean;
  cooldownBarsRemaining: number;
}

export interface OpenInterestSnapshot {
  timestamp: number;
  oi: number;
}

export interface MarketMetrics {
  symbol: string;
  markPx: number;
  midPx: number;
  atr14: number;
  rvol20: number;
  deltaCvd: number;
  deltaOiPct: number | null;
  oiSamplesCount: number;
  candleOpen: number;
  candleHigh: number;
  candleLow: number;
  candleClose: number;
  candleVolume: number;
  candleStartMs: number;
  bodyEfficiency: number;
  rangeAtrRatio: number;
  barriers: LiquidityBarrier[];
  nearestLongBarrier: LiquidityBarrier | null;
  nearestShortBarrier: LiquidityBarrier | null;
  lastMsgAt: number;
  feedStale: boolean;
}

export interface ActiveSetup {
  direction: Direction;
  barrierId: string;
  barrierLevel: number;
  entryZoneZ: number;
  slPrice: number;
  tp1Price: number;
  riskDistanceR: number;
  impulseVol: number;
  armedAtMs: number;
  barsWaited: number;
  plannedSize: number;
}

export interface ActivePosition {
  direction: Direction;
  entryPrice: number;
  remainingSize: number;
  slPrice: number;
  tp1Price: number;
  tp1Hit: boolean;
  collapsedTp1: boolean;
  highestPrice: number;
  lowestPrice: number;
  barrierId: string;
  barrierLevel: number;
  riskPctUsed: number;
  unrealizedPnl: number;
}

export interface SymbolState {
  symbol: string;
  state: Exclude<StrategyState, 'STALE'>;
  setup: ActiveSetup | null;
  position: ActivePosition | null;
  consumedLevels: Record<string, number>;
  lastEvaluatedCandleT: number;
}

export interface EngineConfig {
  symbols: string[];
  riskPct: number;
  maxOpenPositions: number;
  maxTotalRiskPct: number;
  breakoutAtrMult: number;
  bodyEfficiencyMin: number;
  pullbackZoneAtrMult: number;
  slAtrMult: number;
  tp1RMult: number;
  trailingAtrMult: number;
  toxicFlowRangeAtrMult: number;
  pullbackVolMaxRatio: number;
  rvolMin: number;
  deltaOiMinPct: number;
  shortSqueezeOiPct: number;
  pullbackExpirationBars: number;
  barrierCooldownBars: number;
  paperInitialBalance: number;
}

export interface SignalLights {
  breakoutOk: boolean;
  breakoutAtrValue: number;
  breakoutDirection: Direction | null;
  rvolOk: boolean;
  rvolValue: number;
  deltaOiOk: boolean;
  deltaOiValue: number | null;
  shortSqueezeDetected: boolean;
  toxicFlowClean: boolean;
  toxicFlowReason: string | null;
  deltaCvdValue: number;
  rangeAtrValue: number;
}

export interface SymbolTelemetry {
  symbol: string;
  effectiveState: StrategyState;
  feedStale: boolean;
  lastMsgAgeMs: number;
  metrics: MarketMetrics | null;
  signals: SignalLights;
  setup: ActiveSetup | null;
  position: ActivePosition | null;
  activeBarrierLevel: number | null;
  szDecimals: number;
}

export interface AuditLogEntry {
  id: string;
  timestamp: number;
  symbol: string;
  category: string;
  severity: AuditSeverity;
  message: string;
}

export interface EngineSnapshot {
  wsConnected: boolean;
  wsReconnectCount: number;
  killSwitchActive: boolean;
  config: EngineConfig;
  availableBalance: number;
  accountValue: number;
  realizedPnl: number;
  unrealizedPnl: number;
  openPositionsCount: number;
  totalRiskPctActive: number;
  positiveClosedTradesCount: number;
  lastBootstrapAt: number | null;
  lastError: string | null;
  symbols: SymbolTelemetry[];
  auditLog: AuditLogEntry[];
}
