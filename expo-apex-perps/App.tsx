import React, { useEffect, useMemo, useRef, useState } from 'react';
import {
  Alert,
  ImageBackground,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  TextInput,
  View,
} from 'react-native';
import { SafeAreaProvider, SafeAreaView } from 'react-native-safe-area-context';
import { StatusBar } from 'expo-status-bar';
import { LinearGradient } from 'expo-linear-gradient';
import { Ionicons } from '@expo/vector-icons';
import { ApexPaperEngine, formatDisplayPrice } from './src/engine/marketEngine';
import type { AuditSeverity, ConsoleTab, EngineSnapshot, SymbolTelemetry } from './src/engine/types';

const COLORS = {
  bg: '#090709',
  card: '#130D10',
  elevated: '#1E1418',
  control: '#271C20',
  border: '#322227',
  borderSubtle: '#2F2327',
  divider: '#2B1D22',
  gold: '#E7C26F',
  brass: '#D4A84F',
  crimsonBg: '#8B1120',
  crimsonAction: '#B91C1C',
  crimsonBright: '#DC2626',
  crimsonSoft: '#F87171',
  emerald: '#34D399',
  emeraldSolid: '#047857',
  emeraldBar: '#10B981',
  amber: '#D97706',
  text: '#E4E4E7',
  muted: '#A1A1AA',
  dim: '#71717A',
};

function ProximityRail({ item }: { item: SymbolTelemetry }) {
  const m = item.metrics;
  const markPx = m?.markPx && m.markPx > 0 ? m.markPx : null;
  const atr = m?.atr14 && m.atr14 > 0 ? m.atr14 : null;
  const barrier = item.setup?.barrierLevel ?? item.position?.barrierLevel ?? item.activeBarrierLevel;
  const dir = item.position?.direction ?? item.setup?.direction ?? item.signals.breakoutDirection ?? 'LONG';
  const zoneZ =
    item.setup?.entryZoneZ ??
    item.position?.entryPrice ??
    (barrier && atr ? (dir === 'LONG' ? barrier + 0.15 * atr : barrier - 0.15 * atr) : null);
  const slPx =
    item.position?.slPrice ??
    item.setup?.slPrice ??
    (barrier && atr ? (dir === 'LONG' ? barrier - 0.4 * atr : barrier + 0.4 * atr) : null);
  const tp1Px =
    item.position?.tp1Price ??
    item.setup?.tp1Price ??
    (zoneZ && slPx ? (dir === 'LONG' ? zoneZ + 1.5 * Math.abs(zoneZ - slPx) : zoneZ - 1.5 * Math.abs(zoneZ - slPx)) : null);

  const vals = [markPx, barrier, zoneZ, slPx, tp1Px].filter((v): v is number => v !== null && Number.isFinite(v) && v > 0);
  if (vals.length < 2) {
    return <Text style={styles.mutedSmall}>Calculando niveles de proximidad desde velas 1h/1d...</Text>;
  }
  const rawMin = Math.min(...vals);
  const rawMax = Math.max(...vals);
  const span = Math.max(rawMax - rawMin, rawMin * 0.002);
  const minVal = rawMin - span * 0.1;
  const total = rawMax + span * 0.1 - minVal;
  const pct = (v: number | null) => (v === null ? null : Math.max(2, Math.min(98, ((v - minVal) / total) * 100)));

  const pMark = pct(markPx);
  const pBarrier = pct(barrier);
  const pZone = pct(zoneZ);
  const pSl = pct(slPx);
  const pTp1 = pct(tp1Px);

  return (
    <View style={styles.proximityWrap}>
      <View style={styles.rowBetween}>
        <Text style={styles.labelMuted}>Barra de Proximidad ({dir})</Text>
        <Text style={[styles.mono, { color: COLORS.brass, fontSize: 11 }]}>ATR14: {formatDisplayPrice(atr)}</Text>
      </View>
      <View style={styles.rail}>
        {pSl !== null && pTp1 !== null && (
          <View
            style={[
              styles.railSpan,
              { left: `${Math.min(pSl, pTp1)}%`, width: `${Math.abs(pTp1 - pSl)}%` },
            ]}
          />
        )}
        {pSl !== null && <View style={[styles.railMarker, { left: `${pSl}%`, backgroundColor: COLORS.crimsonBright }]} />}
        {pBarrier !== null && <View style={[styles.railMarker, { left: `${pBarrier}%`, backgroundColor: COLORS.brass }]} />}
        {pZone !== null && <View style={[styles.railMarker, { left: `${pZone}%`, backgroundColor: '#D4D4D8' }]} />}
        {pTp1 !== null && <View style={[styles.railMarker, { left: `${pTp1}%`, backgroundColor: COLORS.emeraldBar }]} />}
        {pMark !== null && <View style={[styles.railSlug, { left: `${pMark}%` }]} />}
      </View>
      <View style={styles.readoutRow}>
        <Readout label="SL" value={formatDisplayPrice(slPx)} color={COLORS.crimsonSoft} />
        <Readout label="Barrera L" value={formatDisplayPrice(barrier)} color={COLORS.gold} />
        <Readout label="Pullback Z" value={formatDisplayPrice(zoneZ)} color={COLORS.text} />
        <Readout label="Actual" value={formatDisplayPrice(markPx)} color="#FFFFFF" />
        <Readout label="TP1" value={formatDisplayPrice(tp1Px)} color={COLORS.emerald} alignRight />
      </View>
    </View>
  );
}

function Readout({ label, value, color, alignRight }: { label: string; value: string; color: string; alignRight?: boolean }) {
  return (
    <View style={{ flex: 1, alignItems: alignRight ? 'flex-end' : 'flex-start' }}>
      <Text style={styles.readoutLabel}>{label}</Text>
      <Text style={[styles.mono, { color, fontSize: 10 }]} numberOfLines={1}>{value}</Text>
    </View>
  );
}

function SemaphoreTile({ label, ok, value, status }: { label: string; ok: boolean; value: string; status: string }) {
  return (
    <View style={styles.signalTile}>
      <View style={styles.rowBetween}>
        <View style={styles.rowCenter}>
          <View style={[styles.signalDot, { backgroundColor: ok ? COLORS.brass : COLORS.crimsonBright }]} />
          <Text style={styles.labelMuted} numberOfLines={1}>{label}</Text>
        </View>
        <Text style={[styles.mono, { fontSize: 10, fontWeight: '700', color: ok ? COLORS.emerald : COLORS.crimsonSoft }]}>
          {ok ? 'VERDE' : 'ROJO'}
        </Text>
      </View>
      <Text style={[styles.mono, { fontSize: 11.5, color: COLORS.text, marginTop: 4 }]} numberOfLines={1}>{value}</Text>
      <Text style={[styles.mono, { fontSize: 10, color: COLORS.dim, marginTop: 2 }]} numberOfLines={1}>{status}</Text>
    </View>
  );
}

function ConsoleApp() {
  const engineRef = useRef<ApexPaperEngine | null>(null);
  if (!engineRef.current) {
    engineRef.current = new ApexPaperEngine();
  }
  const engine = engineRef.current;

  const [snapshot, setSnapshot] = useState<EngineSnapshot>(() => engine.getSnapshot());
  const [activeTab, setActiveTab] = useState<ConsoleTab>('telemetry');
  const [auditFilter, setAuditFilter] = useState<'ALL' | AuditSeverity>('ALL');
  const [auditQuery, setAuditQuery] = useState('');
  const [paramDraft, setParamDraft] = useState(() => ({
    riskPct: String(snapshot.config.riskPct),
    maxOpenPositions: String(snapshot.config.maxOpenPositions),
    maxTotalRiskPct: String(snapshot.config.maxTotalRiskPct),
    breakoutAtrMult: String(snapshot.config.breakoutAtrMult),
    rvolMin: String(snapshot.config.rvolMin),
    deltaOiMinPct: String(snapshot.config.deltaOiMinPct),
    pullbackExpirationBars: String(snapshot.config.pullbackExpirationBars),
    barrierCooldownBars: String(snapshot.config.barrierCooldownBars),
  }));
  const [banner, setBanner] = useState<string | null>(null);

  useEffect(() => {
    const unsub = engine.subscribe(setSnapshot);
    void engine.start();
    return () => {
      unsub();
      engine.stop();
    };
  }, [engine]);

  const filteredLogs = useMemo(() => {
    const q = auditQuery.trim().toLowerCase();
    return snapshot.auditLog.filter((entry) => {
      if (auditFilter !== 'ALL' && entry.severity !== auditFilter) return false;
      if (
        q &&
        !entry.symbol.toLowerCase().includes(q) &&
        !entry.category.toLowerCase().includes(q) &&
        !entry.message.toLowerCase().includes(q)
      ) {
        return false;
      }
      return true;
    });
  }, [snapshot.auditLog, auditFilter, auditQuery]);

  const netPnl = snapshot.realizedPnl + snapshot.unrealizedPnl;

  return (
    <SafeAreaView style={styles.safe} edges={['top', 'left', 'right', 'bottom']}>
      <StatusBar style="light" />

      {/* Top Bar */}
      <View style={styles.topBar}>
        <View style={styles.rowCenter}>
          <Text style={styles.brand}>APEX PERPS</Text>
          <Text style={styles.watermark}>tug777</Text>
        </View>
        <Pressable
          onPress={() => (snapshot.killSwitchActive ? engine.resetKillSwitch() : engine.executeKillSwitch())}
          style={[styles.killBtn, { backgroundColor: snapshot.killSwitchActive ? COLORS.amber : COLORS.crimsonAction }]}
        >
          <Text style={styles.killBtnText}>
            {snapshot.killSwitchActive ? 'Reactivar Motor' : 'KILL SWITCH'}
          </Text>
        </Pressable>
      </View>

      <ScrollView style={styles.scroll} contentContainerStyle={styles.scrollContent}>
        {/* Hero Banner */}
        <View style={styles.heroCard}>
          <ImageBackground source={require('./assets/hero-backdrop.jpg')} style={styles.heroImg} imageStyle={{ opacity: 0.45 }}>
            <LinearGradient
              colors={['rgba(9,7,9,0.96)', 'rgba(9,7,9,0.78)', 'rgba(26,11,16,0.68)']}
              start={{ x: 0, y: 0 }}
              end={{ x: 1, y: 0 }}
              style={styles.heroOverlay}
            >
              <Text style={styles.heroKicker}>Hyperliquid Mainnet · Datos Públicos · Simulación PAPER</Text>
              <Text style={styles.heroTitle}>THE WORLD IS YOURS</Text>
              <Text style={styles.heroSubtitle}>
                Barreras de liquidez, dinero nuevo en tiempo real, escudo contra flujo tóxico y caja registradora en cada cierre ganador.
              </Text>
            </LinearGradient>
          </ImageBackground>
        </View>

        {/* Risk Strip */}
        <View style={styles.card}>
          <View style={styles.rowBetween}>
            <View style={styles.paperBadge}>
              <Text style={[styles.mono, { color: COLORS.gold, fontSize: 11, fontWeight: '700' }]}>PAPER</Text>
              <Text style={{ color: COLORS.muted, fontSize: 11 }}>Solo Simulación</Text>
            </View>
            <Text style={[styles.mono, { fontSize: 11, fontWeight: '700', color: snapshot.wsConnected ? COLORS.emerald : COLORS.crimsonSoft }]}>
              {snapshot.wsConnected ? 'WS MAINNET ACTIVO' : 'WS RECONECTANDO'}
            </Text>
          </View>

          <View style={styles.metricsGrid}>
            <MetricBox label="Balance Disponible" value={`$${snapshot.availableBalance.toLocaleString('en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`} />
            <MetricBox label="Posiciones / Tope" value={`${snapshot.openPositionsCount} / ${snapshot.config.maxOpenPositions}`} />
            <MetricBox label="Riesgo Activo" value={`${snapshot.totalRiskPctActive.toFixed(2)}% / ${snapshot.config.maxTotalRiskPct}%`} />
            <MetricBox
              label="PnL Real / Flot"
              value={`${snapshot.realizedPnl >= 0 ? '+' : ''}$${snapshot.realizedPnl.toFixed(2)} / ${snapshot.unrealizedPnl >= 0 ? '+' : ''}$${snapshot.unrealizedPnl.toFixed(2)}`}
              color={netPnl >= 0 ? COLORS.emerald : COLORS.crimsonSoft}
            />
            <MetricBox label="Cierres Cachín (+)" value={String(snapshot.positiveClosedTradesCount)} color={COLORS.gold} />
          </View>
        </View>

        {snapshot.killSwitchActive && (
          <View style={styles.killBanner}>
            <Text style={styles.killBannerText}>
              KILL SWITCH ACTIVO: Órdenes simuladas canceladas y nuevas entradas bloqueadas hasta reactivación manual.
            </Text>
          </View>
        )}

        {/* Active Tab Content */}
        {activeTab === 'telemetry' && (
          <View style={{ gap: 12 }}>
            {snapshot.symbols.map((item) => {
              const m = item.metrics;
              const s = item.signals;
              const age = item.lastMsgAgeMs >= 0 ? `${(item.lastMsgAgeMs / 1000).toFixed(1)}s` : '—';
              return (
                <View key={item.symbol} style={styles.card}>
                  <View style={styles.rowBetween}>
                    <View>
                      <Text style={styles.symbolTitle}>{item.symbol}-PERP</Text>
                      <Text style={[styles.mono, { color: COLORS.muted, fontSize: 11 }]}>
                        Mark ${formatDisplayPrice(m?.markPx)} · szDec {item.szDecimals} · Feed {item.feedStale ? 'STALE' : age}
                      </Text>
                    </View>
                    <Text
                      style={[
                        styles.mono,
                        {
                          fontSize: 11,
                          fontWeight: '700',
                          color:
                            item.effectiveState === 'STALE'
                              ? COLORS.crimsonSoft
                              : item.effectiveState === 'PULLBACK_ARMED'
                              ? COLORS.gold
                              : item.effectiveState === 'IDLE'
                              ? COLORS.text
                              : COLORS.emerald,
                        },
                      ]}
                    >
                      {item.effectiveState}
                    </Text>
                  </View>

                  <View style={styles.signalGrid}>
                    <SemaphoreTile
                      label="1. Ruptura"
                      ok={s.breakoutOk}
                      value={s.breakoutDirection ? `${s.breakoutAtrValue.toFixed(2)}x (${s.breakoutDirection})` : `${s.breakoutAtrValue.toFixed(2)}x ATR`}
                      status={`>= ${snapshot.config.breakoutAtrMult}x`}
                    />
                    <SemaphoreTile
                      label="2. RVOL (20)"
                      ok={s.rvolOk}
                      value={`${s.rvolValue.toFixed(2)}x`}
                      status={`>= ${snapshot.config.rvolMin.toFixed(1)}x`}
                    />
                  </View>
                  <View style={[styles.signalGrid, { marginTop: 8 }]}>
                    <SemaphoreTile
                      label="3. ΔOI% (5m)"
                      ok={s.deltaOiOk}
                      value={s.deltaOiValue === null ? `Acumulando (${m?.oiSamplesCount ?? 0}/30)` : `${s.deltaOiValue >= 0 ? '+' : ''}${s.deltaOiValue.toFixed(2)}%`}
                      status={s.shortSqueezeDetected ? 'SHORT SQUEEZE' : `> +${snapshot.config.deltaOiMinPct}%`}
                    />
                    <SemaphoreTile
                      label="4. Toxic Flow"
                      ok={s.toxicFlowClean}
                      value={`ΔCVD ${s.deltaCvdValue >= 0 ? '+' : ''}${s.deltaCvdValue.toFixed(2)}`}
                      status={s.toxicFlowClean ? 'LIMPIO' : 'TOXICO'}
                    />
                  </View>
                  <ProximityRail item={item} />
                </View>
              );
            })}
          </View>
        )}

        {activeTab === 'audit' && (
          <View style={styles.card}>
            <Text style={styles.sectionTitle}>Consola de Auditoría en Vivo</Text>
            <TextInput
              value={auditQuery}
              onChangeText={setAuditQuery}
              placeholder="Filtrar símbolo o evento..."
              placeholderTextColor={COLORS.dim}
              style={styles.input}
            />
            <ScrollView horizontal showsHorizontalScrollIndicator={false} contentContainerStyle={{ gap: 8, paddingVertical: 8 }}>
              {(['ALL', 'EXECUTION', 'SIGNAL', 'WARNING', 'CRITICAL'] as const).map((lvl) => (
                <Pressable
                  key={lvl}
                  onPress={() => setAuditFilter(lvl)}
                  style={[styles.chip, auditFilter === lvl && { backgroundColor: COLORS.crimsonBg, borderColor: COLORS.crimsonBg }]}
                >
                  <Text style={[styles.mono, { fontSize: 11, color: auditFilter === lvl ? '#FFFFFF' : COLORS.muted }]}>
                    {lvl === 'ALL' ? 'Todos' : lvl}
                  </Text>
                </Pressable>
              ))}
            </ScrollView>
            {filteredLogs.length === 0 ? (
              <Text style={styles.mutedSmall}>Sin eventos registrados para el filtro seleccionado.</Text>
            ) : (
              filteredLogs.map((entry) => (
                <View key={entry.id} style={styles.logRow}>
                  <View style={styles.rowBetween}>
                    <Text style={[styles.mono, { fontSize: 11, color: COLORS.gold, fontWeight: '700' }]}>
                      {entry.symbol} · {entry.category}
                    </Text>
                    <Text
                      style={[
                        styles.mono,
                        {
                          fontSize: 10,
                          fontWeight: '700',
                          color:
                            entry.severity === 'CRITICAL'
                              ? COLORS.crimsonSoft
                              : entry.severity === 'WARNING'
                              ? COLORS.gold
                              : entry.severity === 'EXECUTION'
                              ? COLORS.emerald
                              : COLORS.muted,
                        },
                      ]}
                    >
                      {entry.severity}
                    </Text>
                  </View>
                  <Text style={{ color: COLORS.text, fontSize: 12, marginTop: 2 }}>{entry.message}</Text>
                </View>
              ))
            )}
          </View>
        )}

        {activeTab === 'controls' && (
          <View style={styles.card}>
            <Text style={styles.sectionTitle}>Parámetros de Riesgo y Filtros</Text>
            <View style={styles.paramRow}>
              <ParamInput label="Riesgo (%)" value={paramDraft.riskPct} onChangeText={(v) => setParamDraft((p) => ({ ...p, riskPct: v }))} />
              <ParamInput label="Max Posiciones" value={paramDraft.maxOpenPositions} onChangeText={(v) => setParamDraft((p) => ({ ...p, maxOpenPositions: v }))} />
            </View>
            <View style={styles.paramRow}>
              <ParamInput label="Riesgo Global (%)" value={paramDraft.maxTotalRiskPct} onChangeText={(v) => setParamDraft((p) => ({ ...p, maxTotalRiskPct: v }))} />
              <ParamInput label="Ruptura (x ATR)" value={paramDraft.breakoutAtrMult} onChangeText={(v) => setParamDraft((p) => ({ ...p, breakoutAtrMult: v }))} />
            </View>
            <View style={styles.paramRow}>
              <ParamInput label="RVOL mínimo" value={paramDraft.rvolMin} onChangeText={(v) => setParamDraft((p) => ({ ...p, rvolMin: v }))} />
              <ParamInput label="ΔOI% mínimo" value={paramDraft.deltaOiMinPct} onChangeText={(v) => setParamDraft((p) => ({ ...p, deltaOiMinPct: v }))} />
            </View>
            <View style={styles.paramRow}>
              <ParamInput label="Expiración (velas)" value={paramDraft.pullbackExpirationBars} onChangeText={(v) => setParamDraft((p) => ({ ...p, pullbackExpirationBars: v }))} />
              <ParamInput label="Cooldown L (velas)" value={paramDraft.barrierCooldownBars} onChangeText={(v) => setParamDraft((p) => ({ ...p, barrierCooldownBars: v }))} />
            </View>
            {banner && <Text style={{ color: COLORS.emerald, fontSize: 12, marginTop: 8 }}>{banner}</Text>}
            <Pressable
              onPress={() => {
                engine.updateConfig({
                  riskPct: Number(paramDraft.riskPct),
                  maxOpenPositions: Number(paramDraft.maxOpenPositions),
                  maxTotalRiskPct: Number(paramDraft.maxTotalRiskPct),
                  breakoutAtrMult: Number(paramDraft.breakoutAtrMult),
                  rvolMin: Number(paramDraft.rvolMin),
                  deltaOiMinPct: Number(paramDraft.deltaOiMinPct),
                  pullbackExpirationBars: Number(paramDraft.pullbackExpirationBars),
                  barrierCooldownBars: Number(paramDraft.barrierCooldownBars),
                });
                setBanner('Parámetros deterministas actualizados en el motor.');
              }}
              style={[styles.primaryBtn, { backgroundColor: COLORS.crimsonBg, marginTop: 12 }]}
            >
              <Text style={styles.primaryBtnText}>Guardar Parámetros</Text>
            </Pressable>
          </View>
        )}

        {activeTab === 'session' && (
          <View style={styles.card}>
            <Text style={styles.sectionTitle}>Conexión Pública y Simulación PAPER</Text>
            <Text style={styles.mutedSmall}>
              Solo lectura sobre Hyperliquid Mainnet (REST /info + WebSocket público). Sin llaves privadas ni órdenes reales.
            </Text>
            <View style={styles.infoBox}>
              <Text style={styles.labelMuted}>Endpoint REST</Text>
              <Text style={[styles.mono, { color: COLORS.text, fontSize: 12 }]}>https://api.hyperliquid.xyz/info</Text>
            </View>
            <View style={styles.infoBox}>
              <Text style={styles.labelMuted}>Endpoint WebSocket</Text>
              <Text style={[styles.mono, { color: COLORS.text, fontSize: 12 }]}>wss://api.hyperliquid.xyz/ws</Text>
              <Text style={[styles.mono, { color: COLORS.dim, fontSize: 11, marginTop: 2 }]}>
                Reconexiones: {snapshot.wsReconnectCount}
              </Text>
            </View>
            <Pressable
              onPress={() => {
                engine.reconnectNow();
                setBanner('Reconexión solicitada.');
              }}
              style={[styles.primaryBtn, { backgroundColor: COLORS.emeraldSolid, marginTop: 10 }]}
            >
              <Text style={styles.primaryBtnText}>Reconectar Feed Público</Text>
            </Pressable>
            <Pressable
              onPress={() =>
                Alert.alert('Reiniciar cuenta PAPER', '¿Restablecer el balance simulado a $10,000?', [
                  { text: 'Cancelar', style: 'cancel' },
                  {
                    text: 'Reiniciar',
                    style: 'destructive',
                    onPress: () => {
                      engine.resetPaperAccount();
                      setBanner('Cuenta PAPER reiniciada.');
                    },
                  },
                ])
              }
              style={[styles.primaryBtn, { backgroundColor: COLORS.control, borderWidth: 1, borderColor: COLORS.border, marginTop: 8 }]}
            >
              <Text style={styles.primaryBtnText}>Reiniciar Cuenta PAPER</Text>
            </Pressable>
          </View>
        )}
      </ScrollView>

      {/* Bottom Navigation Bar */}
      <View style={styles.bottomNav}>
        {(
          [
            ['telemetry', 'Telemetría', 'grid'],
            ['audit', 'Auditoría', 'list'],
            ['controls', 'Parámetros', 'options'],
            ['session', 'Estado', 'cloud-done'],
          ] as const
        ).map(([key, label, icon]) => {
          const active = activeTab === key;
          return (
            <Pressable key={key} onPress={() => setActiveTab(key)} style={styles.navItem}>
              <Ionicons name={icon} size={20} color={active ? COLORS.gold : COLORS.muted} />
              <Text style={{ fontSize: 11, color: active ? COLORS.gold : COLORS.muted, fontWeight: active ? '700' : '500' }}>
                {label}
              </Text>
            </Pressable>
          );
        })}
      </View>
    </SafeAreaView>
  );
}

function MetricBox({ label, value, color = '#FFFFFF' }: { label: string; value: string; color?: string }) {
  return (
    <View style={{ minWidth: '44%', marginBottom: 8 }}>
      <Text style={styles.labelMuted}>{label}</Text>
      <Text style={[styles.mono, { color, fontSize: 13, fontWeight: '700' }]}>{value}</Text>
    </View>
  );
}

function ParamInput({ label, value, onChangeText }: { label: string; value: string; onChangeText: (v: string) => void }) {
  return (
    <View style={{ flex: 1 }}>
      <Text style={[styles.labelMuted, { marginBottom: 4 }]}>{label}</Text>
      <TextInput value={value} onChangeText={onChangeText} keyboardType="numeric" style={styles.input} />
    </View>
  );
}

export default function App() {
  return (
    <SafeAreaProvider>
      <ConsoleApp />
    </SafeAreaProvider>
  );
}

const styles = StyleSheet.create({
  safe: { flex: 1, backgroundColor: COLORS.bg },
  topBar: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    paddingHorizontal: 16,
    paddingVertical: 10,
    borderBottomWidth: 1,
    borderBottomColor: COLORS.border,
    backgroundColor: COLORS.bg,
  },
  brand: { fontSize: 17, fontWeight: '800', color: COLORS.gold, letterSpacing: 1.4 },
  watermark: { fontSize: 11, color: COLORS.dim, marginLeft: 10 },
  killBtn: { paddingHorizontal: 14, paddingVertical: 12, borderRadius: 6, minHeight: 44, justifyContent: 'center' },
  killBtnText: { color: '#FFFFFF', fontWeight: '700', fontSize: 12 },
  scroll: { flex: 1 },
  scrollContent: { padding: 14, gap: 12, paddingBottom: 24 },
  heroCard: { borderRadius: 8, overflow: 'hidden', borderWidth: 1, borderColor: '#3A262C', backgroundColor: COLORS.card },
  heroImg: { width: '100%' },
  heroOverlay: { padding: 18, gap: 6 },
  heroKicker: { color: COLORS.muted, fontSize: 11 },
  heroTitle: { color: COLORS.gold, fontSize: 26, fontWeight: '800', letterSpacing: 1.6 },
  heroSubtitle: { color: '#D4D4D8', fontSize: 12.5, lineHeight: 18 },
  card: { backgroundColor: COLORS.card, borderRadius: 8, borderWidth: 1, borderColor: COLORS.border, padding: 14, gap: 10 },
  rowBetween: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', gap: 8 },
  rowCenter: { flexDirection: 'row', alignItems: 'center', gap: 6 },
  paperBadge: { flexDirection: 'row', alignItems: 'center', gap: 8, backgroundColor: COLORS.bg, borderWidth: 1, borderColor: COLORS.borderSubtle, paddingHorizontal: 10, paddingVertical: 5, borderRadius: 6 },
  metricsGrid: { flexDirection: 'row', flexWrap: 'wrap', justifyContent: 'space-between', marginTop: 4 },
  labelMuted: { color: COLORS.muted, fontSize: 11 },
  mutedSmall: { color: COLORS.muted, fontSize: 12, lineHeight: 17 },
  mono: { fontVariant: ['tabular-nums'] },
  symbolTitle: { color: COLORS.gold, fontSize: 16, fontWeight: '800', letterSpacing: 0.8 },
  sectionTitle: { color: COLORS.gold, fontSize: 17, fontWeight: '800', letterSpacing: 0.6 },
  signalGrid: { flexDirection: 'row', gap: 8 },
  signalTile: { flex: 1, backgroundColor: COLORS.bg, borderWidth: 1, borderColor: COLORS.borderSubtle, borderRadius: 5, padding: 9 },
  signalDot: { width: 7, height: 7, borderRadius: 4 },
  proximityWrap: { gap: 6, marginTop: 4 },
  rail: { height: 28, backgroundColor: COLORS.bg, borderRadius: 4, borderWidth: 1, borderColor: COLORS.borderSubtle, justifyContent: 'center' },
  railSpan: { position: 'absolute', height: 4, backgroundColor: '#3B2D32' },
  railMarker: { position: 'absolute', top: 0, bottom: 0, width: 2 },
  railSlug: { position: 'absolute', width: 8, height: 16, backgroundColor: COLORS.gold, borderRadius: 2, marginLeft: -4 },
  readoutRow: { flexDirection: 'row', gap: 4 },
  readoutLabel: { color: COLORS.dim, fontSize: 10 },
  killBanner: { backgroundColor: '#450A0A', borderWidth: 1, borderColor: '#7F1D1D', borderRadius: 6, padding: 12 },
  killBannerText: { color: COLORS.crimsonSoft, fontSize: 12, fontWeight: '600' },
  input: { backgroundColor: COLORS.bg, borderWidth: 1, borderColor: '#3A282E', borderRadius: 6, color: '#FFFFFF', paddingHorizontal: 10, paddingVertical: 10, fontSize: 13 },
  chip: { paddingHorizontal: 12, paddingVertical: 8, borderRadius: 6, borderWidth: 1, borderColor: COLORS.borderSubtle, backgroundColor: COLORS.bg },
  logRow: { borderTopWidth: 1, borderTopColor: '#24191D', paddingVertical: 8 },
  paramRow: { flexDirection: 'row', gap: 10 },
  infoBox: { backgroundColor: COLORS.bg, borderWidth: 1, borderColor: COLORS.borderSubtle, borderRadius: 6, padding: 12, gap: 3 },
  primaryBtn: { paddingVertical: 14, borderRadius: 6, alignItems: 'center', justifyContent: 'center', minHeight: 48 },
  primaryBtnText: { color: '#FFFFFF', fontWeight: '700', fontSize: 13 },
  bottomNav: { flexDirection: 'row', backgroundColor: COLORS.card, borderTopWidth: 1, borderTopColor: COLORS.border, paddingVertical: 8 },
  navItem: { flex: 1, alignItems: 'center', justifyContent: 'center', gap: 3, minHeight: 48 },
});
