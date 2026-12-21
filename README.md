# Apex Perps (Android)

Native Kotlin + Jetpack Compose rewrite of **Apex Perps**, ported from the original React/Node.js project.

## Core Features
- **Public Hyperliquid Mainnet Telemetry**: Connects read-only to `https://api.hyperliquid.xyz/info` (REST historical `1h`/`1d` candles and `metaAndAssetCtxs` polling every 10s) and `wss://api.hyperliquid.xyz/ws` (`allMids`, `candle`, `trades`, `bbo`) for `BTC`, `ETH`, `SOL`, `HYPE`, and `ARB`.
- **Deterministic Strategy Engine**: Computes liquidity barriers (`PDH`, `PDL`, `SWING_HIGH`, `SWING_LOW`), ATR(14), RVOL(20), rolling 5-minute ΔOI%, live ΔCVD, candle body efficiency, pre-emptive Toxic Flow shield, barrier cooldowns, pullback expiration, TP1 partial/collapsed exit rules, and monotonic Trailing Stop.
- **PAPER Simulation & Kill Switch**: Runs exclusively in safe local `PAPER` simulation mode with maker/taker fee accounting, atomic local state persistence (`engine_state.json`), 20s sweeper, and emergency Kill Switch / reactivation.
- **Proximity Bar & 4-Light Semaphore**: Custom Compose `Canvas` proximity rail (`SL`, `L`, `Z`, `Mark`, `TP1 1.5R`) and responsive 2×2 / 4×1 signal light cards.
- **Live Audit Console & Parameter Controls**: Searchable, severity-filtered live audit log and editable risk/filter parameters.
- **Procedural Audio Synthesizer**: Native `AudioTrack` PCM synthesizer reproducing arcade clicks, arming arpeggio, cash-register "CACHÍN!" with falling coins, and Kill Switch impact cue.
- **Adaptive Layout & Design**: Dark obsidian/champagne-gold/crimson Material 3 theme using bundled `Cinzel`, `Plus Jakarta Sans`, and `JetBrains Mono` fonts, with bottom `NavigationBar` on phones and `NavigationRail` on tablets.

## Compliance Note
This build runs exclusively in **PAPER** simulation using read-only public market data. Live cryptocurrency order execution, Web3 wallet connection (`ApproveAgent`), and private-key signing are omitted to comply with Google Play Creator Program category restrictions.
