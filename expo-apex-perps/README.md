# Apex Perps — Expo SDK 52 (`eas.json` Preview APK)

This standalone folder targets **Expo SDK 52** (`expo ~52.0.0`, `react-native 0.76.9`) and includes an `eas.json` configured with a `preview` profile that outputs an installable Android **APK**.

> **Note:** The AI Studio root workspace builds the native **Kotlin + Jetpack Compose** Android app via Gradle (`compile_applet`). This `expo-apex-perps/` folder is isolated so it does not conflict with Gradle; run the commands below locally after exporting the project or pushing to GitHub.

## Build Preview APK with EAS

```bash
cd expo-apex-perps
npm install
npx expo-doctor
npm run typecheck
npx eas-cli init
npx eas-cli build --platform android --profile preview
```

## Compliance Note
This Expo project runs exclusively in **PAPER** simulation mode using public read-only Hyperliquid Mainnet market feeds (`https://api.hyperliquid.xyz/info` and `wss://api.hyperliquid.xyz/ws`). No private keys, wallet connections, or real-money order execution are included.
