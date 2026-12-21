package com.example.engine

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

interface MarketDataCallbacks {
    fun onCandleUpdate(symbol: String, candle: Candle, isNewCandleClose: Boolean)
    fun onTradeTick(symbol: String, price: Double, size: Double, side: String, time: Long)
    fun onStaleChange(symbol: String, isStale: Boolean, ageMs: Long)
    fun onLog(symbol: String, category: String, severity: AuditSeverity, message: String)
}

class MarketDataEngine(
    private val symbols: List<String>,
    private val callbacks: MarketDataCallbacks,
    private val scope: CoroutineScope
) {
    companion object {
        const val INFO_URL = "https://api.hyperliquid.xyz/info"
        const val WS_URL = "wss://api.hyperliquid.xyz/ws"
        private const val MAX_1H_CANDLES = 160
        private const val MAX_1D_CANDLES = 20
        private const val MAX_OI_SNAPSHOTS = 30 // 30 * 10s = 5 min window
        private const val STALE_TIMEOUT_MS = 15_000L
        private const val OI_POLL_INTERVAL_MS = 10_000L
        private const val WATCHDOG_INTERVAL_MS = 1_000L
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    private class SymbolBuffer(val symbol: String) {
        val lock = Any()
        val candles1h = mutableListOf<Candle>()
        val candles1d = mutableListOf<Candle>()
        var activeCandle1h: Candle? = null
        val oiSnapshots = mutableListOf<OpenInterestSnapshot>()
        val barriers = mutableListOf<LiquidityBarrier>()
        var deltaCvd: Double = 0.0
        var markPx: Double = 0.0
        var midPx: Double = 0.0
        var bestBid: Double = 0.0
        var bestAsk: Double = 0.0
        var fundingRate: Double = 0.0
        var dayNtlVlm: Double = 0.0
        var lastMsgAt: Long = 0L
        var feedStale: Boolean = true
        var lastTradeKey: String? = null
    }

    private val buffers = ConcurrentHashMap<String, SymbolBuffer>()
    private val assetIds = ConcurrentHashMap<String, Int>()
    private val szDecimalsMap = ConcurrentHashMap<String, Int>()

    @Volatile private var webSocket: WebSocket? = null
    @Volatile private var wsConnected = false
    @Volatile private var started = false
    @Volatile private var startedAtMs = 0L
    @Volatile private var lastBootstrapAt: Long? = null
    @Volatile private var lastOiPollAt: Long? = null
    @Volatile private var lastError: String? = null

    private val reconnecting = AtomicBoolean(false)
    private val reconnectCount = AtomicInteger(0)
    private var oiJob: Job? = null
    private var watchdogJob: Job? = null
    private var reconnectJob: Job? = null

    init {
        for (sym in symbols) {
            buffers[sym] = SymbolBuffer(sym)
            szDecimalsMap[sym] = HyperliquidFormatters.fallbackSzDecimals(sym)
        }
    }

    fun isWsConnected(): Boolean = wsConnected
    fun getReconnectCount(): Int = reconnectCount.get()
    fun getSzDecimals(symbol: String): Int = szDecimalsMap[symbol] ?: HyperliquidFormatters.fallbackSzDecimals(symbol)
    fun getAssetId(symbol: String): Int? = assetIds[symbol]

    fun getConnectionStatus(): ConnectionStatus = ConnectionStatus(
        restEndpoint = INFO_URL,
        wsEndpoint = WS_URL,
        readOnlyPublicFeed = true,
        simulationOnly = true,
        lastBootstrapAt = lastBootstrapAt,
        lastOiPollAt = lastOiPollAt,
        lastError = lastError
    )

    fun isAnyFeedStale(): Boolean = buffers.values.any { synchronized(it.lock) { it.feedStale } }

    fun getMetrics(symbol: String): MarketMetrics? {
        val buf = buffers[symbol] ?: return null
        return synchronized(buf.lock) {
            val atr14 = computeAtr14(buf.candles1h)
            val active = buf.activeCandle1h ?: buf.candles1h.lastOrNull()
            val (rvol20, smaVol20) = computeRvol20(buf.candles1h, active?.v ?: 0.0)
            val (deltaOiPct, oiActual, oi5mAgo) = computeDeltaOi(buf.oiSnapshots)

            val open = active?.o ?: 0.0
            val high = active?.h ?: 0.0
            val low = active?.l ?: 0.0
            val close = active?.c ?: buf.markPx
            val vol = active?.v ?: 0.0

            val range = high - low
            val bodyEfficiency = if (range.isFinite() && range > 0.0) abs(close - open) / range else 0.0
            val rangeAtrRatio = if (atr14.isFinite() && atr14 > 0.0 && range.isFinite() && range >= 0.0) {
                range / atr14
            } else {
                0.0
            }

            val refPrice = if (buf.markPx > 0.0) buf.markPx else close
            val (nearestLong, nearestShort) = findNearestBarriers(buf.barriers, refPrice)

            MarketMetrics(
                symbol = symbol,
                markPx = buf.markPx,
                midPx = buf.midPx,
                bestBid = buf.bestBid,
                bestAsk = buf.bestAsk,
                atr14 = atr14,
                rvol20 = rvol20,
                smaVol20 = smaVol20,
                deltaCvd = buf.deltaCvd,
                deltaOiPct = deltaOiPct,
                oiActual = oiActual,
                oi5mAgo = oi5mAgo,
                fundingRate = buf.fundingRate,
                dayNtlVlm = buf.dayNtlVlm,
                candleOpen = open,
                candleHigh = high,
                candleLow = low,
                candleClose = close,
                candleVolume = vol,
                candleStartMs = active?.t ?: 0L,
                bodyEfficiency = bodyEfficiency,
                rangeAtrRatio = rangeAtrRatio,
                barriers = buf.barriers.toList(),
                nearestLongBarrier = nearestLong,
                nearestShortBarrier = nearestShort,
                lastMsgAt = buf.lastMsgAt,
                feedStale = buf.feedStale,
                candleCount1h = buf.candles1h.size,
                oiSamplesCount = buf.oiSnapshots.size
            )
        }
    }

    suspend fun start() {
        if (started) return
        started = true
        startedAtMs = System.currentTimeMillis()

        pollOpenInterestSnapshot()
        bootstrapHistoricalData()
        connectWebSocket()

        oiJob = scope.launch(Dispatchers.IO) {
            while (isActive && started) {
                delay(OI_POLL_INTERVAL_MS)
                pollOpenInterestSnapshot()
            }
        }

        watchdogJob = scope.launch(Dispatchers.Default) {
            while (isActive && started) {
                delay(WATCHDOG_INTERVAL_MS)
                runStaleWatchdog()
            }
        }
    }

    fun stop() {
        started = false
        oiJob?.cancel()
        watchdogJob?.cancel()
        reconnectJob?.cancel()
        try {
            webSocket?.close(1000, "Shutdown")
        } catch (_: Throwable) {
        }
        webSocket = null
        wsConnected = false
    }

    fun forceReconnect() {
        if (!started) return
        scheduleReconnect(immediate = true)
    }

    private suspend fun postInfo(payload: JsonObject): String? = withContext(Dispatchers.IO) {
        try {
            val body = payload.toString().toRequestBody(jsonMediaType)
            val request = Request.Builder()
                .url(INFO_URL)
                .post(body)
                .build()
            httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    lastError = "HTTP ${resp.code} en /info"
                    return@withContext null
                }
                resp.body?.string()
            }
        } catch (t: Throwable) {
            lastError = t.message ?: t::class.simpleName
            null
        }
    }

    private suspend fun bootstrapHistoricalData() {
        val now = System.currentTimeMillis()
        val start1h = now - MAX_1H_CANDLES * 3_600_000L
        val start1d = now - MAX_1D_CANDLES * 86_400_000L

        for (sym in symbols) {
            val buf = buffers[sym] ?: continue
            val raw1h = postInfo(buildJsonObject {
                put("type", "candleSnapshot")
                put("req", buildJsonObject {
                    put("coin", sym)
                    put("interval", "1h")
                    put("startTime", start1h)
                    put("endTime", now)
                })
            })
            val raw1d = postInfo(buildJsonObject {
                put("type", "candleSnapshot")
                put("req", buildJsonObject {
                    put("coin", sym)
                    put("interval", "1d")
                    put("startTime", start1d)
                    put("endTime", now)
                })
            })

            if (raw1h == null && raw1d == null) {
                callbacks.onLog(
                    sym,
                    "MARKET_DATA",
                    AuditSeverity.WARNING,
                    "No se pudo cargar histórico REST para $sym (${lastError ?: "red"})."
                )
                continue
            }

            try {
                val parsed1h = if (raw1h != null) parseCandleSnapshot(raw1h, now) else emptyList()
                val parsed1d = if (raw1d != null) parseCandleSnapshot(raw1d, now) else emptyList()

                var count1h = 0
                var count1d = 0
                var countBarriers = 0
                synchronized(buf.lock) {
                    val closed1h = parsed1h.filter { it.closed }
                    val open1h = parsed1h.firstOrNull { !it.closed }
                    if (closed1h.isNotEmpty()) {
                        buf.candles1h.clear()
                        buf.candles1h.addAll(closed1h.takeLast(MAX_1H_CANDLES))
                    }
                    val closed1d = parsed1d.filter { it.closed }
                    if (closed1d.isNotEmpty()) {
                        buf.candles1d.clear()
                        buf.candles1d.addAll(closed1d.takeLast(MAX_1D_CANDLES))
                    }
                    buf.activeCandle1h = open1h ?: buf.candles1h.lastOrNull()
                    buf.activeCandle1h?.let { active ->
                        if (buf.markPx <= 0.0) buf.markPx = active.c
                        if (buf.midPx <= 0.0) buf.midPx = active.c
                    }
                    recomputeBarriersLocked(buf)
                    count1h = buf.candles1h.size
                    count1d = buf.candles1d.size
                    countBarriers = buf.barriers.size
                }

                lastBootstrapAt = now
                lastError = null
                callbacks.onLog(
                    sym,
                    "MARKET_DATA",
                    AuditSeverity.INFO,
                    "Bootstrap histórico completado: $count1h velas 1h, $count1d velas 1d, $countBarriers barreras L."
                )
            } catch (t: Throwable) {
                callbacks.onLog(
                    sym,
                    "MARKET_DATA",
                    AuditSeverity.WARNING,
                    "Error parseando velas de $sym: ${t.message}"
                )
            }
        }
    }

    private fun parseCandleSnapshot(rawJson: String, nowMs: Long): List<Candle> {
        val arr = json.parseToJsonElement(rawJson).jsonArray
        val out = mutableListOf<Candle>()
        for (el in arr) {
            val obj = el.jsonObject
            val t = obj["t"]?.jsonPrimitive?.longOrNull ?: continue
            val closeT = obj["T"]?.jsonPrimitive?.longOrNull ?: continue
            val o = obj["o"]?.jsonPrimitive?.doubleOrNull?.takeIf { it > 0.0 && it.isFinite() } ?: continue
            val h = obj["h"]?.jsonPrimitive?.doubleOrNull?.takeIf { it > 0.0 && it.isFinite() } ?: continue
            val l = obj["l"]?.jsonPrimitive?.doubleOrNull?.takeIf { it > 0.0 && it.isFinite() } ?: continue
            val c = obj["c"]?.jsonPrimitive?.doubleOrNull?.takeIf { it > 0.0 && it.isFinite() } ?: continue
            val v = obj["v"]?.jsonPrimitive?.doubleOrNull?.takeIf { it.isFinite() } ?: continue
            val n = obj["n"]?.jsonPrimitive?.intOrNull ?: 0
            out.add(Candle(t = t, closeT = closeT, o = o, h = h, l = l, c = c, v = max(0.0, v), n = n, closed = closeT <= nowMs))
        }
        out.sortBy { it.t }
        return out
    }

    suspend fun pollOpenInterestSnapshot() {
        val raw = postInfo(buildJsonObject { put("type", "metaAndAssetCtxs") }) ?: return
        try {
            val root = json.parseToJsonElement(raw).jsonArray
            if (root.size < 2) return
            val meta = root[0].jsonObject
            val universe = meta["universe"]?.jsonArray ?: return
            val assetCtxs = root[1].jsonArray
            val now = System.currentTimeMillis()

            for (i in 0 until min(universe.size, assetCtxs.size)) {
                val uObj = universe[i].jsonObject
                val coin = uObj["name"]?.jsonPrimitive?.contentOrNull ?: continue
                val szDec = uObj["szDecimals"]?.jsonPrimitive?.intOrNull
                if (szDec != null) szDecimalsMap[coin] = szDec
                assetIds[coin] = i

                val buf = buffers[coin] ?: continue
                val ctx = assetCtxs[i].jsonObject
                val oi = ctx["openInterest"]?.jsonPrimitive?.doubleOrNull?.takeIf { it.isFinite() && it >= 0.0 }
                val markPx = ctx["markPx"]?.jsonPrimitive?.doubleOrNull?.takeIf { it.isFinite() && it > 0.0 }
                val midPx = ctx["midPx"]?.jsonPrimitive?.doubleOrNull?.takeIf { it.isFinite() && it > 0.0 }
                val funding = ctx["funding"]?.jsonPrimitive?.doubleOrNull?.takeIf { it.isFinite() }
                val dayNtlVlm = ctx["dayNtlVlm"]?.jsonPrimitive?.doubleOrNull?.takeIf { it.isFinite() }

                synchronized(buf.lock) {
                    if (oi != null) {
                        buf.oiSnapshots.add(OpenInterestSnapshot(now, oi))
                        while (buf.oiSnapshots.size > MAX_OI_SNAPSHOTS) {
                            buf.oiSnapshots.removeAt(0)
                        }
                    }
                    if (markPx != null) buf.markPx = markPx
                    if (midPx != null) buf.midPx = midPx
                    if (funding != null) buf.fundingRate = funding
                    if (dayNtlVlm != null) buf.dayNtlVlm = dayNtlVlm
                }
            }
            lastOiPollAt = now
            lastError = null
        } catch (t: Throwable) {
            lastError = t.message
            callbacks.onLog(
                "GLOBAL",
                "OI_POLL",
                AuditSeverity.WARNING,
                "Fallo al consultar metaAndAssetCtxs en Mainnet: ${t.message}"
            )
        }
    }

    private fun connectWebSocket() {
        try {
            webSocket?.close(1000, "Reconnect")
        } catch (_: Throwable) {
        }

        val req = Request.Builder().url(WS_URL).build()
        webSocket = httpClient.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                wsConnected = true
                lastError = null
                sendSubscription(webSocket, buildJsonObject { put("type", "allMids") })
                for (sym in symbols) {
                    sendSubscription(webSocket, buildJsonObject {
                        put("type", "candle")
                        put("coin", sym)
                        put("interval", "1h")
                    })
                    sendSubscription(webSocket, buildJsonObject {
                        put("type", "trades")
                        put("coin", sym)
                    })
                    sendSubscription(webSocket, buildJsonObject {
                        put("type", "bbo")
                        put("coin", sym)
                    })
                }
                callbacks.onLog(
                    "GLOBAL",
                    "WEBSOCKET",
                    AuditSeverity.INFO,
                    "Conectado a $WS_URL para ${symbols.joinToString(", ")}."
                )
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleWsMessage(text)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                wsConnected = false
                lastError = t.message ?: "Error WebSocket"
                if (started) {
                    callbacks.onLog(
                        "GLOBAL",
                        "WEBSOCKET",
                        AuditSeverity.WARNING,
                        "Desconexión WS Mainnet: ${lastError}. Reintentando con backoff..."
                    )
                    scheduleReconnect(immediate = false)
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                wsConnected = false
                if (started && code != 1000) {
                    scheduleReconnect(immediate = false)
                }
            }
        })
    }

    private fun sendSubscription(ws: WebSocket, subscription: JsonObject) {
        val msg = buildJsonObject {
            put("method", "subscribe")
            put("subscription", subscription)
        }
        ws.send(msg.toString())
    }

    private fun handleWsMessage(text: String) {
        try {
            val root = json.parseToJsonElement(text).jsonObject
            val channel = root["channel"]?.jsonPrimitive?.contentOrNull ?: return
            val data = root["data"] ?: return
            when (channel) {
                "allMids" -> handleAllMids(data.jsonObject)
                "candle" -> handleCandleEvent(data.jsonObject)
                "trades" -> handleTradesEvent(data.jsonArray)
                "bbo" -> handleBboEvent(data.jsonObject)
            }
        } catch (_: Throwable) {
            // Ignore malformed or subscriptionResponse frames
        }
    }

    private fun handleAllMids(data: JsonObject) {
        val mids = data["mids"]?.jsonObject ?: return
        for (sym in symbols) {
            val buf = buffers[sym] ?: continue
            val mid = mids[sym]?.jsonPrimitive?.doubleOrNull?.takeIf { it.isFinite() && it > 0.0 } ?: continue
            synchronized(buf.lock) {
                buf.midPx = mid
                if (buf.markPx <= 0.0) buf.markPx = mid
            }
        }
    }

    private fun handleBboEvent(data: JsonObject) {
        val coin = data["coin"]?.jsonPrimitive?.contentOrNull ?: return
        val buf = buffers[coin] ?: return
        val bboArr = data["bbo"]?.jsonArray ?: return
        val now = System.currentTimeMillis()
        val bid = bboArr.getOrNull(0)?.takeIf { it is JsonObject }?.jsonObject?.get("px")?.jsonPrimitive?.doubleOrNull?.takeIf { it.isFinite() && it > 0.0 }
        val ask = bboArr.getOrNull(1)?.takeIf { it is JsonObject }?.jsonObject?.get("px")?.jsonPrimitive?.doubleOrNull?.takeIf { it.isFinite() && it > 0.0 }

        var recovered = false
        synchronized(buf.lock) {
            if (bid != null) buf.bestBid = bid
            if (ask != null) buf.bestAsk = ask
            if (bid != null && ask != null) {
                buf.midPx = (bid + ask) / 2.0
                buf.markPx = buf.midPx
            }
            recovered = touchMessageLocked(buf, now)
        }
        if (recovered) notifyRecovered(coin)
    }

    private fun handleCandleEvent(data: JsonObject) {
        val sym = data["s"]?.jsonPrimitive?.contentOrNull ?: return
        val buf = buffers[sym] ?: return
        val t = data["t"]?.jsonPrimitive?.longOrNull ?: return
        val closeT = data["T"]?.jsonPrimitive?.longOrNull ?: return
        val o = data["o"]?.jsonPrimitive?.doubleOrNull?.takeIf { it.isFinite() && it > 0.0 } ?: return
        val h = data["h"]?.jsonPrimitive?.doubleOrNull?.takeIf { it.isFinite() && it > 0.0 } ?: return
        val l = data["l"]?.jsonPrimitive?.doubleOrNull?.takeIf { it.isFinite() && it > 0.0 } ?: return
        val c = data["c"]?.jsonPrimitive?.doubleOrNull?.takeIf { it.isFinite() && it > 0.0 } ?: return
        val v = data["v"]?.jsonPrimitive?.doubleOrNull?.takeIf { it.isFinite() } ?: return
        val n = data["n"]?.jsonPrimitive?.intOrNull ?: 0

        val now = System.currentTimeMillis()
        val incoming = Candle(t = t, closeT = closeT, o = o, h = h, l = l, c = c, v = max(0.0, v), n = n, closed = false)

        var recovered = false
        var closedCandle: Candle? = null
        var needDailyRefresh = false

        synchronized(buf.lock) {
            recovered = touchMessageLocked(buf, now)
            buf.markPx = c
            val prevActive = buf.activeCandle1h
            if (prevActive != null && t > prevActive.t) {
                val closed = prevActive.copy(closed = true)
                val existingIdx = buf.candles1h.indexOfFirst { it.t == closed.t }
                if (existingIdx >= 0) {
                    buf.candles1h[existingIdx] = closed
                } else {
                    buf.candles1h.add(closed)
                    while (buf.candles1h.size > MAX_1H_CANDLES) {
                        buf.candles1h.removeAt(0)
                    }
                }
                closedCandle = closed
                if (prevActive.t / 86_400_000L != t / 86_400_000L) {
                    needDailyRefresh = true
                }
            } else {
                buf.activeCandle1h = incoming
            }
        }

        if (recovered) notifyRecovered(sym)

        val closed = closedCandle
        if (closed != null) {
            // Evaluate closing candle with accumulated deltaCvd before resetting
            callbacks.onCandleUpdate(sym, closed, true)
            synchronized(buf.lock) {
                recomputeBarriersLocked(buf)
                buf.deltaCvd = 0.0
                buf.activeCandle1h = incoming
            }
            if (needDailyRefresh) {
                scope.launch { refreshDailyCandles(buf) }
            }
        } else {
            callbacks.onCandleUpdate(sym, incoming, false)
        }
    }

    private suspend fun refreshDailyCandles(buf: SymbolBuffer) {
        val now = System.currentTimeMillis()
        val raw1d = postInfo(buildJsonObject {
            put("type", "candleSnapshot")
            put("req", buildJsonObject {
                put("coin", buf.symbol)
                put("interval", "1d")
                put("startTime", now - MAX_1D_CANDLES * 86_400_000L)
                put("endTime", now)
            })
        }) ?: return
        try {
            val parsed = parseCandleSnapshot(raw1d, now).filter { it.closed }.takeLast(MAX_1D_CANDLES)
            synchronized(buf.lock) {
                if (parsed.isNotEmpty()) {
                    buf.candles1d.clear()
                    buf.candles1d.addAll(parsed)
                    recomputeBarriersLocked(buf)
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun handleTradesEvent(trades: JsonArray) {
        val now = System.currentTimeMillis()
        for (el in trades) {
            val obj = el.jsonObject
            val coin = obj["coin"]?.jsonPrimitive?.contentOrNull ?: continue
            val buf = buffers[coin] ?: continue
            val px = obj["px"]?.jsonPrimitive?.doubleOrNull?.takeIf { it.isFinite() && it > 0.0 } ?: continue
            val sz = obj["sz"]?.jsonPrimitive?.doubleOrNull?.takeIf { it.isFinite() && it > 0.0 } ?: continue
            val side = obj["side"]?.jsonPrimitive?.contentOrNull ?: continue
            val time = obj["time"]?.jsonPrimitive?.longOrNull ?: now
            val tid = obj["tid"]?.jsonPrimitive?.contentOrNull ?: "${time}"

            var recovered = false
            var duplicate = false
            synchronized(buf.lock) {
                recovered = touchMessageLocked(buf, now)
                val key = "$tid:$time"
                if (buf.lastTradeKey == key) {
                    duplicate = true
                } else {
                    buf.lastTradeKey = key
                    if (side == "B") {
                        buf.deltaCvd += sz
                    } else if (side == "A") {
                        buf.deltaCvd -= sz
                    }
                    buf.markPx = px
                }
            }
            if (recovered) notifyRecovered(coin)
            if (!duplicate) {
                callbacks.onTradeTick(coin, px, sz, side, time)
            }
        }
    }

    private fun touchMessageLocked(buf: SymbolBuffer, now: Long): Boolean {
        val wasStale = buf.feedStale
        buf.lastMsgAt = now
        if (wasStale) {
            buf.feedStale = false
            return true
        }
        return false
    }

    private fun notifyRecovered(symbol: String) {
        callbacks.onStaleChange(symbol, false, 0L)
        callbacks.onLog(
            symbol,
            "WATCHDOG",
            AuditSeverity.INFO,
            "Feed WebSocket recuperado y en vivo para $symbol."
        )
    }

    private fun runStaleWatchdog() {
        if (!started) return
        val now = System.currentTimeMillis()
        var triggerReconnect = false

        for (buf in buffers.values) {
            var becameStale = false
            var age = 0L
            synchronized(buf.lock) {
                val refTs = if (buf.lastMsgAt > 0L) buf.lastMsgAt else startedAtMs
                age = now - refTs
                if (age > STALE_TIMEOUT_MS) {
                    if (!buf.feedStale) {
                        buf.feedStale = true
                        becameStale = true
                    }
                    triggerReconnect = true
                }
            }
            if (becameStale) {
                callbacks.onStaleChange(buf.symbol, true, age)
                val ageSec = HyperliquidFormatters.formatNum(age / 1000.0, 1)
                callbacks.onLog(
                    buf.symbol,
                    "WATCHDOG",
                    AuditSeverity.CRITICAL,
                    "STALE: Canal real (trades/candle/bbo) de ${buf.symbol} sin mensajes durante ${ageSec}s (>15s). Entradas bloqueadas y reconexión forzada."
                )
            }
        }

        if (triggerReconnect && !reconnecting.get()) {
            scheduleReconnect(immediate = false)
        }
    }

    private fun scheduleReconnect(immediate: Boolean) {
        if (!reconnecting.compareAndSet(false, true)) return
        wsConnected = false
        reconnectJob?.cancel()
        reconnectJob = scope.launch(Dispatchers.IO) {
            try {
                val attempt = reconnectCount.incrementAndGet()
                val delayMs = if (immediate) 200L else min(1000.0 * 2.0.pow(min(attempt - 1, 5)), 30_000.0).toLong()
                delay(delayMs)
                if (started) {
                    connectWebSocket()
                }
            } finally {
                reconnecting.set(false)
            }
        }
    }

    private fun recomputeBarriersLocked(buf: SymbolBuffer) {
        val existing = buf.barriers.associateBy { it.id }
        val next = mutableListOf<LiquidityBarrier>()

        val prevDay = buf.candles1d.lastOrNull()
        if (prevDay != null) {
            val pdhId = "${buf.symbol}:PDH:${prevDay.t}"
            val pdlId = "${buf.symbol}:PDL:${prevDay.t}"
            val prevPdh = existing[pdhId]
            val prevPdl = existing[pdlId]
            next.add(
                LiquidityBarrier(
                    id = pdhId,
                    symbol = buf.symbol,
                    kind = BarrierKind.PDH,
                    level = prevDay.h,
                    timestamp = prevDay.t,
                    consumed = prevPdh?.consumed ?: false,
                    cooldownBarsRemaining = prevPdh?.cooldownBarsRemaining ?: 0
                )
            )
            next.add(
                LiquidityBarrier(
                    id = pdlId,
                    symbol = buf.symbol,
                    kind = BarrierKind.PDL,
                    level = prevDay.l,
                    timestamp = prevDay.t,
                    consumed = prevPdl?.consumed ?: false,
                    cooldownBarsRemaining = prevPdl?.cooldownBarsRemaining ?: 0
                )
            )
        }

        val c = buf.candles1h
        for (i in 2 until c.size - 2) {
            val cur = c[i]
            val l1 = c[i - 1]
            val l2 = c[i - 2]
            val r1 = c[i + 1]
            val r2 = c[i + 2]

            if (cur.h > l1.h && cur.h > l2.h && cur.h > r1.h && cur.h > r2.h) {
                val id = "${buf.symbol}:SH:${cur.t}"
                val prev = existing[id]
                next.add(
                    LiquidityBarrier(
                        id = id,
                        symbol = buf.symbol,
                        kind = BarrierKind.SWING_HIGH,
                        level = cur.h,
                        timestamp = cur.t,
                        consumed = prev?.consumed ?: false,
                        cooldownBarsRemaining = prev?.cooldownBarsRemaining ?: 0
                    )
                )
            }
            if (cur.l < l1.l && cur.l < l2.l && cur.l < r1.l && cur.l < r2.l) {
                val id = "${buf.symbol}:SL:${cur.t}"
                val prev = existing[id]
                next.add(
                    LiquidityBarrier(
                        id = id,
                        symbol = buf.symbol,
                        kind = BarrierKind.SWING_LOW,
                        level = cur.l,
                        timestamp = cur.t,
                        consumed = prev?.consumed ?: false,
                        cooldownBarsRemaining = prev?.cooldownBarsRemaining ?: 0
                    )
                )
            }
        }

        next.sortByDescending { it.timestamp }
        buf.barriers.clear()
        buf.barriers.addAll(next.take(16))
    }

    fun markBarrierConsumed(symbol: String, barrierId: String, cooldownBars: Int) {
        val buf = buffers[symbol] ?: return
        synchronized(buf.lock) {
            val idx = buf.barriers.indexOfFirst { it.id == barrierId }
            if (idx >= 0) {
                buf.barriers[idx] = buf.barriers[idx].copy(
                    consumed = true,
                    cooldownBarsRemaining = max(1, cooldownBars)
                )
            }
        }
    }

    fun tickBarrierCooldowns(symbol: String) {
        val buf = buffers[symbol] ?: return
        synchronized(buf.lock) {
            for (i in buf.barriers.indices) {
                val b = buf.barriers[i]
                if (b.consumed && b.cooldownBarsRemaining > 0) {
                    val rem = b.cooldownBarsRemaining - 1
                    buf.barriers[i] = b.copy(
                        consumed = rem > 0,
                        cooldownBarsRemaining = max(0, rem)
                    )
                }
            }
        }
    }

    fun syncConsumedBarriers(symbol: String, consumedMap: Map<String, Int>) {
        val buf = buffers[symbol] ?: return
        synchronized(buf.lock) {
            for (i in buf.barriers.indices) {
                val b = buf.barriers[i]
                val rem = consumedMap[b.id]
                if (rem != null && rem > 0) {
                    buf.barriers[i] = b.copy(consumed = true, cooldownBarsRemaining = rem)
                }
            }
        }
    }

    private fun computeAtr14(closedCandles: List<Candle>): Double {
        if (closedCandles.size < 15) return 0.0
        val slice = closedCandles.takeLast(15)
        var trSum = 0.0
        var count = 0
        for (i in 1 until slice.size) {
            val cur = slice[i]
            val prev = slice[i - 1]
            val tr = maxOf(cur.h - cur.l, abs(cur.h - prev.c), abs(cur.l - prev.c))
            if (tr.isFinite() && tr >= 0.0) {
                trSum += tr
                count++
            }
        }
        return if (count > 0) trSum / count else 0.0
    }

    private fun computeRvol20(closedCandles: List<Candle>, currentVolume: Double): Pair<Double, Double> {
        if (closedCandles.size < 20) return 0.0 to 0.0
        val last20 = closedCandles.takeLast(20)
        val smaVol20 = last20.sumOf { it.v } / 20.0
        if (!smaVol20.isFinite() || smaVol20 <= 0.0) return 0.0 to 0.0
        val rvol20 = currentVolume / smaVol20
        return (if (rvol20.isFinite()) rvol20 else 0.0) to smaVol20
    }

    private fun computeDeltaOi(snapshots: List<OpenInterestSnapshot>): Triple<Double?, Double, Double?> {
        if (snapshots.isEmpty()) return Triple(null, 0.0, null)
        val latest = snapshots.last()
        val oldest = if (snapshots.size >= MAX_OI_SNAPSHOTS) snapshots.first() else null
        if (oldest == null || !oldest.oi.isFinite() || oldest.oi == 0.0) {
            return Triple(null, latest.oi, oldest?.oi)
        }
        val pct = ((latest.oi - oldest.oi) / oldest.oi) * 100.0
        return Triple(if (pct.isFinite()) pct else null, latest.oi, oldest.oi)
    }

    private fun findNearestBarriers(
        barriers: List<LiquidityBarrier>,
        refPrice: Double
    ): Pair<LiquidityBarrier?, LiquidityBarrier?> {
        if (!refPrice.isFinite() || refPrice <= 0.0) return null to null
        val highs = barriers.filter { it.kind == BarrierKind.PDH || it.kind == BarrierKind.SWING_HIGH }
        val lows = barriers.filter { it.kind == BarrierKind.PDL || it.kind == BarrierKind.SWING_LOW }
        val nearestLong = highs.minByOrNull { abs(refPrice - it.level) }
        val nearestShort = lows.minByOrNull { abs(refPrice - it.level) }
        return nearestLong to nearestShort
    }
}
