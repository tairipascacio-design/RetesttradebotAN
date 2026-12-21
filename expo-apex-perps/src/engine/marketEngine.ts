import AsyncStorage from '@react-native-async-storage/async-storage';
import type {
  ActivePosition,
  ActiveSetup,
  AuditLogEntry,
  AuditSeverity,
  Candle,
  Direction,
  EngineConfig,
  EngineSnapshot,
  LiquidityBarrier,
  MarketMetrics,
  OpenInterestSnapshot,
  SignalLights,
  SymbolState,
  SymbolTelemetry,
} from './types';

const INFO_URL = 'https://api.hyperliquid.xyz/info';
const WS_URL = 'wss://api.hyperliquid.xyz/ws';
const STORAGE_KEY = 'apex_perps_engine_state_v1';
const MAX_1H_CANDLES = 160;
const MAX_1D_CANDLES = 20;
const MAX_OI_SNAPSHOTS = 30;
const STALE_TIMEOUT_MS = 15_000;
const MAKER_FEE_RATE = 0.00015;
const TAKER_FEE_RATE = 0.00045;
const MIN_NOTIONAL_USD = 10;
const TP1_SAFE_MIN_NOTIONAL_USD = 10.5;

export const DEFAULT_CONFIG: EngineConfig = {
  symbols: ['BTC', 'ETH', 'SOL', 'HYPE', 'ARB'],
  riskPct: 0.5,
  maxOpenPositions: 2,
  maxTotalRiskPct: 1.5,
  breakoutAtrMult: 0.25,
  bodyEfficiencyMin: 0.6,
  pullbackZoneAtrMult: 0.15,
  slAtrMult: 0.4,
  tp1RMult: 1.5,
  trailingAtrMult: 1.2,
  toxicFlowRangeAtrMult: 1.2,
  pullbackVolMaxRatio: 0.6,
  rvolMin: 1.8,
  deltaOiMinPct: 0.5,
  shortSqueezeOiPct: -0.5,
  pullbackExpirationBars: 6,
  barrierCooldownBars: 12,
  paperInitialBalance: 10_000,
};

interface SymbolBuffer {
  symbol: string;
  candles1h: Candle[];
  candles1d: Candle[];
  activeCandle1h: Candle | null;
  oiSnapshots: OpenInterestSnapshot[];
  barriers: LiquidityBarrier[];
  deltaCvd: number;
  markPx: number;
  midPx: number;
  lastMsgAt: number;
  feedStale: boolean;
  lastTradeKey: string | null;
  szDecimals: number;
}

const DEFAULT_SZ_DEC: Record<string, number> = {
  BTC: 5,
  ETH: 4,
  SOL: 2,
  HYPE: 2,
  ARB: 1,
};

function fmtPx(val: number | null | undefined, decimals = 2): string {
  if (val === null || val === undefined || !Number.isFinite(val)) return '—';
  return val.toFixed(decimals);
}

export function formatDisplayPrice(val: number | null | undefined): string {
  if (val === null || val === undefined || !Number.isFinite(val) || val <= 0) return '—';
  if (val >= 1000) return val.toLocaleString('en-US', { minimumFractionDigits: 1, maximumFractionDigits: 1 });
  if (val >= 10) return val.toLocaleString('en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
  return val.toLocaleString('en-US', { minimumFractionDigits: 4, maximumFractionDigits: 4 });
}

export class ApexPaperEngine {
  private config: EngineConfig = { ...DEFAULT_CONFIG };
  private buffers = new Map<string, SymbolBuffer>();
  private states = new Map<string, SymbolState>();
  private auditLog: AuditLogEntry[] = [];
  private ws: WebSocket | null = null;
  private wsConnected = false;
  private wsReconnectCount = 0;
  private reconnectTimer: ReturnType<typeof setTimeout> | null = null;
  private oiTimer: ReturnType<typeof setInterval> | null = null;
  private watchdogTimer: ReturnType<typeof setInterval> | null = null;
  private heartbeatTimer: ReturnType<typeof setInterval> | null = null;
  private started = false;
  private startedAtMs = 0;
  private lastBootstrapAt: number | null = null;
  private lastError: string | null = null;

  private killSwitchActive = false;
  private paperBalance = DEFAULT_CONFIG.paperInitialBalance;
  private paperRealizedPnl = 0;
  private positiveClosedTradesCount = 0;
  private listeners = new Set<(snap: EngineSnapshot) => void>();

  constructor() {
    for (const sym of this.config.symbols) {
      this.buffers.set(sym, {
        symbol: sym,
        candles1h: [],
        candles1d: [],
        activeCandle1h: null,
        oiSnapshots: [],
        barriers: [],
        deltaCvd: 0,
        markPx: 0,
        midPx: 0,
        lastMsgAt: 0,
        feedStale: true,
        lastTradeKey: null,
        szDecimals: DEFAULT_SZ_DEC[sym] ?? 2,
      });
      this.states.set(sym, {
        symbol: sym,
        state: 'IDLE',
        setup: null,
        position: null,
        consumedLevels: {},
        lastEvaluatedCandleT: 0,
      });
    }
  }

  public subscribe(listener: (snap: EngineSnapshot) => void): () => void {
    this.listeners.add(listener);
    listener(this.getSnapshot());
    return () => {
      this.listeners.delete(listener);
    };
  }

  private emit(): void {
    const snap = this.getSnapshot();
    this.listeners.forEach((fn) => fn(snap));
  }

  private log(symbol: string, category: string, severity: AuditSeverity, message: string): void {
    this.auditLog.unshift({
      id: `${Date.now()}-${Math.floor(Math.random() * 1_000_000)}`,
      timestamp: Date.now(),
      symbol,
      category,
      severity,
      message,
    });
    if (this.auditLog.length > 200) this.auditLog.length = 200;
    this.emit();
  }

  public async start(): Promise<void> {
    if (this.started) return;
    this.started = true;
    this.startedAtMs = Date.now();
    await this.loadState();

    if (this.auditLog.length === 0) {
      this.log(
        'GLOBAL',
        'ENGINE_BOOT',
        'INFO',
        'Motor Apex Perps (Expo) iniciado en modo PAPER con datos públicos de Hyperliquid Mainnet.'
      );
    }

    await this.pollOpenInterest();
    await this.bootstrapHistorical();
    this.connectWs();

    this.oiTimer = setInterval(() => void this.pollOpenInterest(), 10_000);
    this.watchdogTimer = setInterval(() => this.runWatchdog(), 1_000);
    this.heartbeatTimer = setInterval(() => this.emit(), 1_000);
  }

  public stop(): void {
    this.started = false;
    if (this.oiTimer) clearInterval(this.oiTimer);
    if (this.watchdogTimer) clearInterval(this.watchdogTimer);
    if (this.heartbeatTimer) clearInterval(this.heartbeatTimer);
    if (this.reconnectTimer) clearTimeout(this.reconnectTimer);
    this.ws?.close();
    this.ws = null;
    this.wsConnected = false;
    void this.persistState();
  }

  public reconnectNow(): void {
    void this.pollOpenInterest();
    this.scheduleReconnect(true);
    this.log('GLOBAL', 'WEBSOCKET', 'INFO', 'Reconexión manual solicitada a Hyperliquid Mainnet.');
  }

  public updateConfig(partial: Partial<EngineConfig>): void {
    this.config = {
      ...this.config,
      ...partial,
      symbols: this.config.symbols,
      riskPct: Math.min(5, Math.max(0.05, Number(partial.riskPct ?? this.config.riskPct) || 0.5)),
      maxOpenPositions: Math.min(10, Math.max(1, Math.round(Number(partial.maxOpenPositions ?? this.config.maxOpenPositions) || 2))),
      maxTotalRiskPct: Math.min(10, Math.max(0.1, Number(partial.maxTotalRiskPct ?? this.config.maxTotalRiskPct) || 1.5)),
      breakoutAtrMult: Math.min(3, Math.max(0.05, Number(partial.breakoutAtrMult ?? this.config.breakoutAtrMult) || 0.25)),
      rvolMin: Math.min(10, Math.max(0.5, Number(partial.rvolMin ?? this.config.rvolMin) || 1.8)),
      deltaOiMinPct: Math.min(20, Math.max(0.05, Number(partial.deltaOiMinPct ?? this.config.deltaOiMinPct) || 0.5)),
      pullbackExpirationBars: Math.min(24, Math.max(1, Math.round(Number(partial.pullbackExpirationBars ?? this.config.pullbackExpirationBars) || 6))),
      barrierCooldownBars: Math.min(72, Math.max(1, Math.round(Number(partial.barrierCooldownBars ?? this.config.barrierCooldownBars) || 12))),
    };
    void this.persistState();
    this.log(
      'GLOBAL',
      'CONFIG',
      'INFO',
      `Parámetros actualizados: Riesgo ${this.config.riskPct}%, MaxPos ${this.config.maxOpenPositions}, RVOL>=${this.config.rvolMin}, ΔOI%>${this.config.deltaOiMinPct}%.`
    );
  }

  public executeKillSwitch(): void {
    this.killSwitchActive = true;
    this.log('GLOBAL', 'KILL_SWITCH', 'CRITICAL', 'KILL SWITCH ACTIVADO: órdenes simuladas canceladas y posiciones cerradas.');
    for (const sym of this.config.symbols) {
      const st = this.states.get(sym);
      const buf = this.buffers.get(sym);
      if (!st) continue;
      if (st.state === 'PULLBACK_ARMED') {
        st.state = 'IDLE';
        st.setup = null;
      } else if ((st.state === 'IN_POSITION' || st.state === 'TRAILING') && st.position) {
        const px = buf && buf.markPx > 0 ? buf.markPx : st.position.entryPrice;
        this.closePaperPosition(sym, st, st.position, px, 'KILL_SWITCH_MARKET');
      }
    }
    void this.persistState();
    this.emit();
  }

  public resetKillSwitch(): void {
    this.killSwitchActive = false;
    void this.persistState();
    this.log('GLOBAL', 'KILL_SWITCH', 'WARNING', 'Kill Switch desactivado manualmente. Motor listo.');
  }

  public resetPaperAccount(): void {
    this.paperBalance = this.config.paperInitialBalance;
    this.paperRealizedPnl = 0;
    this.positiveClosedTradesCount = 0;
    this.killSwitchActive = false;
    for (const sym of this.config.symbols) {
      this.states.set(sym, {
        symbol: sym,
        state: 'IDLE',
        setup: null,
        position: null,
        consumedLevels: {},
        lastEvaluatedCandleT: 0,
      });
    }
    void this.persistState();
    this.log('GLOBAL', 'PAPER_RESET', 'EXECUTION', `Cuenta PAPER reiniciada a $${this.config.paperInitialBalance.toLocaleString('en-US')}.`);
  }

  private async postInfo(body: Record<string, unknown>): Promise<unknown | null> {
    try {
      const res = await fetch(INFO_URL, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(body),
      });
      if (!res.ok) {
        this.lastError = `HTTP ${res.status} en /info`;
        return null;
      }
      return await res.json();
    } catch (err) {
      this.lastError = err instanceof Error ? err.message : String(err);
      return null;
    }
  }

  private async pollOpenInterest(): Promise<void> {
    const raw = (await this.postInfo({ type: 'metaAndAssetCtxs' })) as
      | [{ universe: Array<{ name: string; szDecimals: number }> }, Array<{ openInterest: string; markPx: string; midPx: string }>]
      | null;
    if (!raw || !Array.isArray(raw) || raw.length < 2) return;
    const [meta, ctxs] = raw;
    const now = Date.now();
    for (let i = 0; i < meta.universe.length; i++) {
      const u = meta.universe[i];
      const buf = this.buffers.get(u.name);
      const ctx = ctxs[i];
      if (!buf || !ctx) continue;
      buf.szDecimals = u.szDecimals;
      const oi = Number(ctx.openInterest);
      const mark = Number(ctx.markPx);
      const mid = Number(ctx.midPx);
      if (Number.isFinite(oi) && oi >= 0) {
        buf.oiSnapshots.push({ timestamp: now, oi });
        if (buf.oiSnapshots.length > MAX_OI_SNAPSHOTS) buf.oiSnapshots.shift();
      }
      if (Number.isFinite(mark) && mark > 0) buf.markPx = mark;
      if (Number.isFinite(mid) && mid > 0) buf.midPx = mid;
    }
    this.lastError = null;
  }

  private async bootstrapHistorical(): Promise<void> {
    const now = Date.now();
    const start1h = now - MAX_1H_CANDLES * 3_600_000;
    const start1d = now - MAX_1D_CANDLES * 86_400_000;

    for (const sym of this.config.symbols) {
      const buf = this.buffers.get(sym);
      if (!buf) continue;
      const [raw1h, raw1d] = await Promise.all([
        this.postInfo({ type: 'candleSnapshot', req: { coin: sym, interval: '1h', startTime: start1h, endTime: now } }),
        this.postInfo({ type: 'candleSnapshot', req: { coin: sym, interval: '1d', startTime: start1d, endTime: now } }),
      ]);
      const p1h = this.parseCandles(raw1h, now);
      const p1d = this.parseCandles(raw1d, now);
      if (p1h.length > 0) {
        buf.candles1h = p1h.filter((c) => c.closed).slice(-MAX_1H_CANDLES);
        buf.activeCandle1h = p1h.find((c) => !c.closed) ?? buf.candles1h[buf.candles1h.length - 1] ?? null;
        if (buf.activeCandle1h && buf.markPx <= 0) buf.markPx = buf.activeCandle1h.c;
      }
      if (p1d.length > 0) {
        buf.candles1d = p1d.filter((c) => c.closed).slice(-MAX_1D_CANDLES);
      }
      this.recomputeBarriers(buf);
      this.lastBootstrapAt = now;
      this.log(sym, 'MARKET_DATA', 'INFO', `Bootstrap: ${buf.candles1h.length} velas 1h, ${buf.candles1d.length} velas 1d, ${buf.barriers.length} barreras L.`);
    }
  }

  private parseCandles(raw: unknown, nowMs: number): Candle[] {
    if (!Array.isArray(raw)) return [];
    const out: Candle[] = [];
    for (const item of raw) {
      const c = item as Record<string, unknown>;
      const t = Number(c.t);
      const T = Number(c.T);
      const o = Number(c.o);
      const h = Number(c.h);
      const l = Number(c.l);
      const cl = Number(c.c);
      const v = Number(c.v);
      const n = Number(c.n) || 0;
      if ([t, T, o, h, l, cl, v].every(Number.isFinite) && o > 0 && h > 0 && l > 0 && cl > 0) {
        out.push({ t, T, o, h, l, c: cl, v: Math.max(0, v), n, closed: T <= nowMs });
      }
    }
    return out.sort((a, b) => a.t - b.t);
  }

  private connectWs(): void {
    try {
      this.ws?.close();
    } catch {
      // ignore
    }
    const ws = new WebSocket(WS_URL);
    this.ws = ws;

    ws.onopen = () => {
      this.wsConnected = true;
      this.lastError = null;
      const send = (subscription: Record<string, unknown>) => ws.send(JSON.stringify({ method: 'subscribe', subscription }));
      send({ type: 'allMids' });
      for (const sym of this.config.symbols) {
        send({ type: 'candle', coin: sym, interval: '1h' });
        send({ type: 'trades', coin: sym });
        send({ type: 'bbo', coin: sym });
      }
      this.log('GLOBAL', 'WEBSOCKET', 'INFO', `Conectado a ${WS_URL}`);
    };

    ws.onmessage = (event) => {
      try {
        const parsed = JSON.parse(String(event.data)) as { channel?: string; data?: unknown };
        if (parsed.channel === 'allMids') {
          const mids = (parsed.data as { mids?: Record<string, string> })?.mids ?? {};
          for (const sym of this.config.symbols) {
            const buf = this.buffers.get(sym);
            const m = Number(mids[sym]);
            if (buf && Number.isFinite(m) && m > 0) {
              buf.midPx = m;
              if (buf.markPx <= 0) buf.markPx = m;
            }
          }
        } else if (parsed.channel === 'bbo') {
          const d = parsed.data as { coin?: string; bbo?: Array<{ px?: string }> };
          const buf = d.coin ? this.buffers.get(d.coin) : undefined;
          if (buf && d.bbo) {
            const bid = Number(d.bbo[0]?.px);
            const ask = Number(d.bbo[1]?.px);
            if (Number.isFinite(bid) && Number.isFinite(ask) && bid > 0 && ask > 0) {
              buf.midPx = (bid + ask) / 2;
              buf.markPx = buf.midPx;
            }
            this.touchBuf(buf);
          }
        } else if (parsed.channel === 'candle') {
          this.handleCandle(parsed.data as Record<string, unknown>);
        } else if (parsed.channel === 'trades') {
          this.handleTrades(parsed.data as Array<Record<string, unknown>>);
        }
      } catch {
        // ignore non-data frames
      }
    };

    ws.onerror = () => {
      this.wsConnected = false;
      this.lastError = 'Error de conexión WebSocket';
    };

    ws.onclose = () => {
      this.wsConnected = false;
      if (this.started) this.scheduleReconnect(false);
    };
  }

  private scheduleReconnect(immediate: boolean): void {
    if (this.reconnectTimer) clearTimeout(this.reconnectTimer);
    this.wsReconnectCount += 1;
    const delayMs = immediate ? 200 : Math.min(1000 * Math.pow(2, Math.min(this.wsReconnectCount - 1, 5)), 30_000);
    this.reconnectTimer = setTimeout(() => {
      if (this.started) this.connectWs();
    }, delayMs);
  }

  private touchBuf(buf: SymbolBuffer): void {
    const wasStale = buf.feedStale;
    buf.lastMsgAt = Date.now();
    if (wasStale) {
      buf.feedStale = false;
      this.log(buf.symbol, 'WATCHDOG', 'INFO', `Feed WebSocket recuperado para ${buf.symbol}.`);
    }
  }

  private handleCandle(d: Record<string, unknown>): void {
    const sym = String(d.s ?? '');
    const buf = this.buffers.get(sym);
    if (!buf) return;
    const incoming: Candle = {
      t: Number(d.t),
      T: Number(d.T),
      o: Number(d.o),
      h: Number(d.h),
      l: Number(d.l),
      c: Number(d.c),
      v: Math.max(0, Number(d.v)),
      n: Number(d.n) || 0,
      closed: false,
    };
    if (![incoming.t, incoming.T, incoming.o, incoming.h, incoming.l, incoming.c].every((x) => Number.isFinite(x) && x > 0)) {
      return;
    }
    this.touchBuf(buf);
    buf.markPx = incoming.c;

    const prev = buf.activeCandle1h;
    if (prev && incoming.t > prev.t) {
      const closed: Candle = { ...prev, closed: true };
      buf.candles1h.push(closed);
      if (buf.candles1h.length > MAX_1H_CANDLES) buf.candles1h.shift();
      this.evaluateCandle(sym, buf, closed, true);
      this.recomputeBarriers(buf);
      buf.deltaCvd = 0;
      buf.activeCandle1h = incoming;
    } else {
      buf.activeCandle1h = incoming;
      this.evaluateCandle(sym, buf, incoming, false);
    }
  }

  private handleTrades(trades: Array<Record<string, unknown>>): void {
    if (!Array.isArray(trades)) return;
    for (const tr of trades) {
      const sym = String(tr.coin ?? '');
      const buf = this.buffers.get(sym);
      if (!buf) continue;
      const px = Number(tr.px);
      const sz = Number(tr.sz);
      const side = String(tr.side ?? '');
      const key = `${String(tr.tid ?? '')}:${String(tr.time ?? '')}`;
      if (!Number.isFinite(px) || !Number.isFinite(sz) || px <= 0 || sz <= 0) continue;
      this.touchBuf(buf);
      if (buf.lastTradeKey === key) continue;
      buf.lastTradeKey = key;
      buf.deltaCvd += side === 'B' ? sz : side === 'A' ? -sz : 0;
      buf.markPx = px;
      this.onTradeTick(sym, buf, px);
    }
  }

  private runWatchdog(): void {
    const now = Date.now();
    for (const buf of this.buffers.values()) {
      const ref = buf.lastMsgAt > 0 ? buf.lastMsgAt : this.startedAtMs;
      const age = now - ref;
      if (age > STALE_TIMEOUT_MS && !buf.feedStale) {
        buf.feedStale = true;
        this.log(buf.symbol, 'WATCHDOG', 'CRITICAL', `STALE: sin mensajes en ${buf.symbol} durante ${(age / 1000).toFixed(1)}s.`);
      }
    }
  }

  private evaluateCandle(sym: string, buf: SymbolBuffer, candle: Candle, isClose: boolean): void {
    const st = this.states.get(sym);
    if (!st) return;
    const m = this.buildMetrics(buf);

    if (st.state === 'PULLBACK_ARMED' && st.setup) {
      this.checkPullbackShield(sym, buf, st, m, candle, isClose);
    }

    if (isClose) {
      for (const b of buf.barriers) {
        if (b.consumed && b.cooldownBarsRemaining > 0) {
          b.cooldownBarsRemaining -= 1;
          if (b.cooldownBarsRemaining <= 0) b.consumed = false;
        }
      }
      if (st.state === 'IDLE' && st.lastEvaluatedCandleT !== candle.t && !buf.feedStale && !this.killSwitchActive) {
        st.lastEvaluatedCandleT = candle.t;
        this.tryArmBreakout(sym, buf, st, m, candle);
      }
      void this.persistState();
    }
  }

  private onTradeTick(sym: string, buf: SymbolBuffer, price: number): void {
    const st = this.states.get(sym);
    if (!st) return;
    const m = this.buildMetrics(buf);

    if (st.state === 'PULLBACK_ARMED' && st.setup) {
      const active = buf.activeCandle1h;
      if (active) {
        this.checkPullbackShield(sym, buf, st, m, { ...active, c: price }, false);
      }
      const hit = st.setup.direction === 'LONG' ? price <= st.setup.entryZoneZ : price >= st.setup.entryZoneZ;
      if (hit && st.state === 'PULLBACK_ARMED') {
        this.fillPaperEntry(sym, buf, st, st.setup);
      }
      return;
    }

    if ((st.state === 'IN_POSITION' || st.state === 'TRAILING') && st.position) {
      const p = st.position;
      if (price > p.highestPrice) p.highestPrice = price;
      if (price < p.lowestPrice) p.lowestPrice = price;
      p.unrealizedPnl = p.direction === 'LONG' ? (price - p.entryPrice) * p.remainingSize : (p.entryPrice - price) * p.remainingSize;

      const hitSl = p.direction === 'LONG' ? price <= p.slPrice : price >= p.slPrice;
      if (hitSl) {
        this.closePaperPosition(sym, st, p, p.slPrice, p.tp1Hit ? 'TRAILING_SL' : 'INITIAL_SL');
        return;
      }
      if (!p.tp1Hit) {
        const hitTp1 = p.direction === 'LONG' ? price >= p.tp1Price : price <= p.tp1Price;
        if (hitTp1) this.handlePaperTp1(sym, st, p);
      } else if (st.state === 'TRAILING' && m.atr14 > 0 && !buf.feedStale) {
        const trail = this.config.trailingAtrMult * m.atr14;
        const nextSl = p.direction === 'LONG' ? p.highestPrice - trail : p.lowestPrice + trail;
        const better = p.direction === 'LONG' ? nextSl > p.slPrice && nextSl < price : nextSl < p.slPrice && nextSl > price;
        if (better && Math.abs(nextSl - p.slPrice) / p.slPrice >= 0.0005) {
          p.slPrice = nextSl;
          this.log(sym, 'TRAILING_MOVE', 'INFO', `[PAPER] Trailing SL movido a ${fmtPx(nextSl)}.`);
        }
      }
    }
  }

  private tryArmBreakout(sym: string, buf: SymbolBuffer, st: SymbolState, m: MarketMetrics, candle: Candle): void {
    const cfg = this.config;
    const range = candle.h - candle.l;
    if (m.atr14 <= 0 || range <= 0) return;
    if (Math.abs(candle.c - candle.o) / range < cfg.bodyEfficiencyMin) return;

    let dir: Direction | null = null;
    let barrier: LiquidityBarrier | null = null;
    for (const b of buf.barriers) {
      if (b.consumed) continue;
      if ((b.kind === 'PDH' || b.kind === 'SWING_HIGH') && candle.c > b.level + cfg.breakoutAtrMult * m.atr14 && candle.o <= b.level + m.atr14) {
        if (!barrier || b.level > barrier.level) {
          barrier = b;
          dir = 'LONG';
        }
      }
    }
    if (!barrier) {
      for (const b of buf.barriers) {
        if (b.consumed) continue;
        if ((b.kind === 'PDL' || b.kind === 'SWING_LOW') && candle.c < b.level - cfg.breakoutAtrMult * m.atr14 && candle.o >= b.level - m.atr14) {
          if (!barrier || b.level < barrier.level) {
            barrier = b;
            dir = 'SHORT';
          }
        }
      }
    }
    if (!barrier || !dir) return;
    if (m.rvol20 < cfg.rvolMin) return;
    if (m.deltaOiPct === null || m.deltaOiPct <= cfg.deltaOiMinPct) return;
    if ((dir === 'LONG' && m.deltaCvd <= 0) || (dir === 'SHORT' && m.deltaCvd >= 0)) return;
    if (this.getOpenPositionsCount() >= cfg.maxOpenPositions) return;
    if (this.getTotalRiskPctActive() + cfg.riskPct > cfg.maxTotalRiskPct) return;

    const entryZoneZ = dir === 'LONG' ? barrier.level + cfg.pullbackZoneAtrMult * m.atr14 : barrier.level - cfg.pullbackZoneAtrMult * m.atr14;
    const slPrice = dir === 'LONG' ? barrier.level - cfg.slAtrMult * m.atr14 : barrier.level + cfg.slAtrMult * m.atr14;
    const rDist = Math.abs(entryZoneZ - slPrice);
    if (rDist <= 0) return;

    const avail = this.getAvailableBalance();
    const plannedSize = (avail * (cfg.riskPct / 100)) / rDist;
    if (plannedSize * entryZoneZ < MIN_NOTIONAL_USD) return;

    const tp1Price = dir === 'LONG' ? entryZoneZ + cfg.tp1RMult * rDist : entryZoneZ - cfg.tp1RMult * rDist;
    st.state = 'PULLBACK_ARMED';
    st.setup = {
      direction: dir,
      barrierId: barrier.id,
      barrierLevel: barrier.level,
      entryZoneZ,
      slPrice,
      tp1Price,
      riskDistanceR: rDist,
      impulseVol: candle.v,
      armedAtMs: Date.now(),
      barsWaited: 0,
      plannedSize,
    };
    this.log(sym, 'PULLBACK_ARMED', 'SIGNAL', `[PAPER] Límite ${dir} armada en Z=${fmtPx(entryZoneZ)} | SL=${fmtPx(slPrice)} | TP1=${fmtPx(tp1Price)}.`);
  }

  private checkPullbackShield(sym: string, buf: SymbolBuffer, st: SymbolState, m: MarketMetrics, candle: Candle, isClose: boolean): void {
    const setup = st.setup;
    if (!setup || m.atr14 <= 0) return;
    const retracing = setup.direction === 'LONG' ? candle.l <= setup.entryZoneZ + 0.35 * m.atr14 : candle.h >= setup.entryZoneZ - 0.35 * m.atr14;
    const adverseCvd = setup.direction === 'LONG' ? m.deltaCvd < 0 : m.deltaCvd > 0;
    if (retracing && (candle.h - candle.l) / m.atr14 > this.config.toxicFlowRangeAtrMult && adverseCvd) {
      this.consumeBarrier(buf, st, setup.barrierId);
      st.state = 'IDLE';
      st.setup = null;
      this.log(sym, 'PULLBACK_CANCEL', 'WARNING', `[PAPER] TOXIC FLOW en rumbo a Z=${fmtPx(setup.entryZoneZ)}.`);
      return;
    }
    if (retracing && setup.impulseVol > 0 && candle.v >= this.config.pullbackVolMaxRatio * setup.impulseVol) {
      this.consumeBarrier(buf, st, setup.barrierId);
      st.state = 'IDLE';
      st.setup = null;
      this.log(sym, 'PULLBACK_CANCEL', 'WARNING', '[PAPER] Volumen pullback excesivo.');
      return;
    }
    if (isClose) {
      setup.barsWaited += 1;
      if (setup.barsWaited > this.config.pullbackExpirationBars) {
        st.state = 'IDLE';
        st.setup = null;
        this.log(sym, 'PULLBACK_CANCEL', 'WARNING', '[PAPER] Expiración de pullback.');
      }
    }
  }

  private fillPaperEntry(sym: string, buf: SymbolBuffer, st: SymbolState, setup: ActiveSetup): void {
    const fee = setup.entryZoneZ * setup.plannedSize * MAKER_FEE_RATE;
    this.paperBalance -= fee;
    const half = setup.plannedSize * 0.5;
    const collapseTp1 = half * setup.tp1Price < TP1_SAFE_MIN_NOTIONAL_USD || half * setup.entryZoneZ < TP1_SAFE_MIN_NOTIONAL_USD;
    st.state = 'IN_POSITION';
    st.setup = null;
    st.position = {
      direction: setup.direction,
      entryPrice: setup.entryZoneZ,
      remainingSize: setup.plannedSize,
      slPrice: setup.slPrice,
      tp1Price: setup.tp1Price,
      tp1Hit: false,
      collapsedTp1: collapseTp1,
      highestPrice: setup.entryZoneZ,
      lowestPrice: setup.entryZoneZ,
      barrierId: setup.barrierId,
      barrierLevel: setup.barrierLevel,
      riskPctUsed: this.config.riskPct,
      unrealizedPnl: 0,
    };
    this.consumeBarrier(buf, st, setup.barrierId);
    this.log(sym, 'ENTRY_FILLED', 'EXECUTION', `[PAPER] Entrada ${setup.direction} @ ${fmtPx(setup.entryZoneZ)}.`);
    void this.persistState();
  }

  private handlePaperTp1(sym: string, st: SymbolState, pos: ActivePosition): void {
    const qty = pos.collapsedTp1 ? pos.remainingSize : pos.remainingSize * 0.5;
    const gross = pos.direction === 'LONG' ? (pos.tp1Price - pos.entryPrice) * qty : (pos.entryPrice - pos.tp1Price) * qty;
    const net = gross - pos.tp1Price * qty * MAKER_FEE_RATE;
    this.paperBalance += net;
    this.paperRealizedPnl += net;
    if (net > 0) this.positiveClosedTradesCount += 1;

    if (pos.collapsedTp1) {
      st.state = 'IDLE';
      st.position = null;
      this.log(sym, 'TP1_COLLAPSED_EXIT', 'EXECUTION', `[PAPER] TP1 100% @ ${fmtPx(pos.tp1Price)} (${net >= 0 ? '+' : ''}$${net.toFixed(2)}).`);
    } else {
      pos.tp1Hit = true;
      pos.remainingSize -= qty;
      const buf = MAKER_FEE_RATE + TAKER_FEE_RATE;
      pos.slPrice = pos.direction === 'LONG' ? pos.entryPrice * (1 + buf) : pos.entryPrice * (1 - buf);
      st.state = 'TRAILING';
      this.log(sym, 'TP1_PARTIAL', 'EXECUTION', `[PAPER] TP1 50% @ ${fmtPx(pos.tp1Price)} (+$${net.toFixed(2)}). SL en Break-Even.`);
    }
    void this.persistState();
  }

  private closePaperPosition(sym: string, st: SymbolState, pos: ActivePosition, exitPx: number, reason: string): void {
    const gross = pos.direction === 'LONG' ? (exitPx - pos.entryPrice) * pos.remainingSize : (pos.entryPrice - exitPx) * pos.remainingSize;
    const net = gross - exitPx * pos.remainingSize * TAKER_FEE_RATE;
    this.paperBalance += net;
    this.paperRealizedPnl += net;
    if (net > 0) this.positiveClosedTradesCount += 1;
    st.state = 'IDLE';
    st.position = null;
    this.log(sym, reason, net >= 0 ? 'EXECUTION' : 'WARNING', `[PAPER] Cierre (${reason}) @ ${fmtPx(exitPx)} | PnL $${net.toFixed(2)}.`);
    void this.persistState();
  }

  private consumeBarrier(buf: SymbolBuffer, st: SymbolState, barrierId: string): void {
    const cd = this.config.barrierCooldownBars;
    st.consumedLevels[barrierId] = cd;
    const target = buf.barriers.find((b) => b.id === barrierId);
    if (target) {
      target.consumed = true;
      target.cooldownBarsRemaining = cd;
    }
  }

  private recomputeBarriers(buf: SymbolBuffer): void {
    const prev = new Map(buf.barriers.map((b) => [b.id, b]));
    const next: LiquidityBarrier[] = [];
    const day = buf.candles1d[buf.candles1d.length - 1];
    if (day) {
      const pdhId = `${buf.symbol}:PDH:${day.t}`;
      const pdlId = `${buf.symbol}:PDL:${day.t}`;
      next.push({ id: pdhId, symbol: buf.symbol, kind: 'PDH', level: day.h, timestamp: day.t, consumed: prev.get(pdhId)?.consumed ?? false, cooldownBarsRemaining: prev.get(pdhId)?.cooldownBarsRemaining ?? 0 });
      next.push({ id: pdlId, symbol: buf.symbol, kind: 'PDL', level: day.l, timestamp: day.t, consumed: prev.get(pdlId)?.consumed ?? false, cooldownBarsRemaining: prev.get(pdlId)?.cooldownBarsRemaining ?? 0 });
    }
    const c = buf.candles1h;
    for (let i = 2; i < c.length - 2; i++) {
      const cur = c[i];
      if (cur.h > c[i - 1].h && cur.h > c[i - 2].h && cur.h > c[i + 1].h && cur.h > c[i + 2].h) {
        const id = `${buf.symbol}:SH:${cur.t}`;
        next.push({ id, symbol: buf.symbol, kind: 'SWING_HIGH', level: cur.h, timestamp: cur.t, consumed: prev.get(id)?.consumed ?? false, cooldownBarsRemaining: prev.get(id)?.cooldownBarsRemaining ?? 0 });
      }
      if (cur.l < c[i - 1].l && cur.l < c[i - 2].l && cur.l < c[i + 1].l && cur.l < c[i + 2].l) {
        const id = `${buf.symbol}:SL:${cur.t}`;
        next.push({ id, symbol: buf.symbol, kind: 'SWING_LOW', level: cur.l, timestamp: cur.t, consumed: prev.get(id)?.consumed ?? false, cooldownBarsRemaining: prev.get(id)?.cooldownBarsRemaining ?? 0 });
      }
    }
    next.sort((a, b) => b.timestamp - a.timestamp);
    buf.barriers = next.slice(0, 16);
  }

  private buildMetrics(buf: SymbolBuffer): MarketMetrics {
    const c1h = buf.candles1h;
    let atr14 = 0;
    if (c1h.length >= 15) {
      const s = c1h.slice(-15);
      let sum = 0;
      for (let i = 1; i < s.length; i++) {
        sum += Math.max(s[i].h - s[i].l, Math.abs(s[i].h - s[i - 1].c), Math.abs(s[i].l - s[i - 1].c));
      }
      atr14 = sum / (s.length - 1);
    }
    const active = buf.activeCandle1h ?? c1h[c1h.length - 1] ?? null;
    let rvol20 = 0;
    if (c1h.length >= 20) {
      const sma = c1h.slice(-20).reduce((acc, x) => acc + x.v, 0) / 20;
      if (sma > 0 && active) rvol20 = active.v / sma;
    }
    const oiLatest = buf.oiSnapshots[buf.oiSnapshots.length - 1];
    const oiOldest = buf.oiSnapshots.length >= MAX_OI_SNAPSHOTS ? buf.oiSnapshots[0] : null;
    const deltaOiPct = oiOldest && oiLatest && oiOldest.oi > 0 ? ((oiLatest.oi - oiOldest.oi) / oiOldest.oi) * 100 : null;

    const range = active ? active.h - active.l : 0;
    const bodyEfficiency = active && range > 0 ? Math.abs(active.c - active.o) / range : 0;
    const rangeAtrRatio = atr14 > 0 ? range / atr14 : 0;
    const ref = buf.markPx > 0 ? buf.markPx : active?.c ?? 0;

    const highs = buf.barriers.filter((b) => b.kind === 'PDH' || b.kind === 'SWING_HIGH');
    const lows = buf.barriers.filter((b) => b.kind === 'PDL' || b.kind === 'SWING_LOW');
    const nearestLong = highs.sort((a, b) => Math.abs(ref - a.level) - Math.abs(ref - b.level))[0] ?? null;
    const nearestShort = lows.sort((a, b) => Math.abs(ref - a.level) - Math.abs(ref - b.level))[0] ?? null;

    return {
      symbol: buf.symbol,
      markPx: buf.markPx,
      midPx: buf.midPx,
      atr14,
      rvol20,
      deltaCvd: buf.deltaCvd,
      deltaOiPct,
      oiSamplesCount: buf.oiSnapshots.length,
      candleOpen: active?.o ?? 0,
      candleHigh: active?.h ?? 0,
      candleLow: active?.l ?? 0,
      candleClose: active?.c ?? buf.markPx,
      candleVolume: active?.v ?? 0,
      candleStartMs: active?.t ?? 0,
      bodyEfficiency,
      rangeAtrRatio,
      barriers: buf.barriers,
      nearestLongBarrier: nearestLong,
      nearestShortBarrier: nearestShort,
      lastMsgAt: buf.lastMsgAt,
      feedStale: buf.feedStale,
    };
  }

  private buildSignals(st: SymbolState, m: MarketMetrics): SignalLights {
    const cfg = this.config;
    if (m.atr14 <= 0) {
      return {
        breakoutOk: false,
        breakoutAtrValue: 0,
        breakoutDirection: null,
        rvolOk: false,
        rvolValue: 0,
        deltaOiOk: false,
        deltaOiValue: null,
        shortSqueezeDetected: false,
        toxicFlowClean: true,
        toxicFlowReason: null,
        deltaCvdValue: m.deltaCvd,
        rangeAtrValue: 0,
      };
    }

    let breakoutOk = false;
    let breakoutAtrValue = 0;
    let breakoutDirection: Direction | null = null;
    const close = m.candleClose > 0 ? m.candleClose : m.markPx;
    if (m.nearestLongBarrier && !m.nearestLongBarrier.consumed && close > m.nearestLongBarrier.level) {
      breakoutAtrValue = (close - m.nearestLongBarrier.level) / m.atr14;
      breakoutDirection = 'LONG';
      breakoutOk = breakoutAtrValue >= cfg.breakoutAtrMult && m.bodyEfficiency >= cfg.bodyEfficiencyMin;
    } else if (m.nearestShortBarrier && !m.nearestShortBarrier.consumed && close < m.nearestShortBarrier.level) {
      breakoutAtrValue = (m.nearestShortBarrier.level - close) / m.atr14;
      breakoutDirection = 'SHORT';
      breakoutOk = breakoutAtrValue >= cfg.breakoutAtrMult && m.bodyEfficiency >= cfg.bodyEfficiencyMin;
    }

    const shortSqueezeDetected = m.deltaOiPct !== null && m.deltaOiPct < cfg.shortSqueezeOiPct;
    const deltaOiOk = m.deltaOiPct !== null && m.deltaOiPct > cfg.deltaOiMinPct && !shortSqueezeDetected;
    let toxicFlowClean = true;
    let toxicFlowReason: string | null = null;
    const dir = st.setup?.direction ?? breakoutDirection;
    if (m.rangeAtrRatio > cfg.toxicFlowRangeAtrMult) {
      if (dir === 'LONG' && m.deltaCvd < 0) {
        toxicFlowClean = false;
        toxicFlowReason = `Rango ${m.rangeAtrRatio.toFixed(2)}x ATR + ΔCVD negativo`;
      } else if (dir === 'SHORT' && m.deltaCvd > 0) {
        toxicFlowClean = false;
        toxicFlowReason = `Rango ${m.rangeAtrRatio.toFixed(2)}x ATR + ΔCVD positivo`;
      }
    }

    return {
      breakoutOk,
      breakoutAtrValue,
      breakoutDirection,
      rvolOk: m.rvol20 >= cfg.rvolMin,
      rvolValue: m.rvol20,
      deltaOiOk,
      deltaOiValue: m.deltaOiPct,
      shortSqueezeDetected,
      toxicFlowClean,
      toxicFlowReason,
      deltaCvdValue: m.deltaCvd,
      rangeAtrValue: m.rangeAtrRatio,
    };
  }

  private getOpenPositionsCount(): number {
    let n = 0;
    this.states.forEach((s) => {
      if (s.state === 'IN_POSITION' || s.state === 'TRAILING') n += 1;
    });
    return n;
  }

  private getTotalRiskPctActive(): number {
    let total = 0;
    this.states.forEach((s) => {
      if (s.position) total += s.position.riskPctUsed;
      else if (s.setup) total += this.config.riskPct;
    });
    return total;
  }

  private getAvailableBalance(): number {
    let margin = 0;
    this.states.forEach((s) => {
      if (s.position) margin += (s.position.entryPrice * s.position.remainingSize) / 5;
    });
    return Math.max(0, this.paperBalance - margin);
  }

  public getSnapshot(): EngineSnapshot {
    const now = Date.now();
    let unrealized = 0;
    const symbols: SymbolTelemetry[] = this.config.symbols.map((sym) => {
      const buf = this.buffers.get(sym)!;
      const st = this.states.get(sym)!;
      if (st.position) unrealized += st.position.unrealizedPnl;
      const metrics = this.buildMetrics(buf);
      const signals = this.buildSignals(st, metrics);
      const activeBarrier =
        st.setup?.barrierLevel ??
        st.position?.barrierLevel ??
        (signals.breakoutDirection === 'SHORT' ? metrics.nearestShortBarrier?.level : metrics.nearestLongBarrier?.level) ??
        null;
      return {
        symbol: sym,
        effectiveState: buf.feedStale ? 'STALE' : st.state,
        feedStale: buf.feedStale,
        lastMsgAgeMs: buf.lastMsgAt > 0 ? Math.max(0, now - buf.lastMsgAt) : -1,
        metrics,
        signals,
        setup: st.setup,
        position: st.position,
        activeBarrierLevel: activeBarrier,
        szDecimals: buf.szDecimals,
      };
    });

    return {
      wsConnected: this.wsConnected,
      wsReconnectCount: this.wsReconnectCount,
      killSwitchActive: this.killSwitchActive,
      config: { ...this.config },
      availableBalance: this.getAvailableBalance(),
      accountValue: this.paperBalance + unrealized,
      realizedPnl: this.paperRealizedPnl,
      unrealizedPnl: unrealized,
      openPositionsCount: this.getOpenPositionsCount(),
      totalRiskPctActive: this.getTotalRiskPctActive(),
      positiveClosedTradesCount: this.positiveClosedTradesCount,
      lastBootstrapAt: this.lastBootstrapAt,
      lastError: this.lastError,
      symbols,
      auditLog: this.auditLog.slice(0, 100),
    };
  }

  private async persistState(): Promise<void> {
    try {
      await AsyncStorage.setItem(
        STORAGE_KEY,
        JSON.stringify({
          config: this.config,
          killSwitchActive: this.killSwitchActive,
          paperBalance: this.paperBalance,
          paperRealizedPnl: this.paperRealizedPnl,
          positiveClosedTradesCount: this.positiveClosedTradesCount,
          auditLog: this.auditLog.slice(0, 100),
        })
      );
    } catch {
      // ignore storage errors
    }
  }

  private async loadState(): Promise<void> {
    try {
      const raw = await AsyncStorage.getItem(STORAGE_KEY);
      if (!raw) return;
      const parsed = JSON.parse(raw) as Partial<{
        config: EngineConfig;
        killSwitchActive: boolean;
        paperBalance: number;
        paperRealizedPnl: number;
        positiveClosedTradesCount: number;
        auditLog: AuditLogEntry[];
      }>;
      if (parsed.config) this.config = { ...this.config, ...parsed.config };
      if (typeof parsed.killSwitchActive === 'boolean') this.killSwitchActive = parsed.killSwitchActive;
      if (typeof parsed.paperBalance === 'number') this.paperBalance = parsed.paperBalance;
      if (typeof parsed.paperRealizedPnl === 'number') this.paperRealizedPnl = parsed.paperRealizedPnl;
      if (typeof parsed.positiveClosedTradesCount === 'number') this.positiveClosedTradesCount = parsed.positiveClosedTradesCount;
      if (Array.isArray(parsed.auditLog)) this.auditLog = parsed.auditLog;
    } catch {
      // ignore corrupt cache
    }
  }
}
