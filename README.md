# SplitSignal

**Offline-first Kotlin Multiplatform (KMP) P2P tactical puzzle & arcade arena** running on **Android**, **Desktop (JVM)**, and **Web (WasmJs)** from a single shared codebase.

- **Live Web App (WasmJs):** https://splitsignal-5b6fa.web.app
- **Demo Video:** [`docs/media/splitsignal-demo.mp4`](docs/media/splitsignal-demo.mp4)
- **Releases (APK, AAB, Desktop, WasmJS):** [GitHub Releases](https://github.com/l1khith/xyzunkonw/releases)
- **License:** [Apache-2.0](LICENSE)

---

## Screenshots

| Play Hub | Grid Fit (Drag & Drop) | Block Stack | LAN / P2P Arena |
| :---: | :---: | :---: | :---: |
| ![Screenshot 1](docs/media/screenshot-1.jpg) | ![Screenshot 2](docs/media/screenshot-2.jpg) | ![Screenshot 3](docs/media/screenshot-3.jpg) | ![Screenshot 4](docs/media/screenshot-4.jpg) |

---

## Project Overview & Ideology

SplitSignal is built around **zero-cloud, instant local play**:
- **Offline-First P2P:** Devices on the same LAN discover each other via **UDP broadcast** and synchronize 1v1 duels, friend requests, chat, and **direct 1 GiB file transfers** over an embedded **Ktor WebSocket/HTTP** server—no external backend required.
- **Deterministic Shared-Seed Engines:** All 12+ game modes use deterministic `UInt` seeds (`Fnv1a`) so both players receive identical boards, piece streams, and par targets.
- **On-Device Behavioral ML:** Zero-dependency Kotlin ML models adapt difficulty and surface personalized recommendations locally without cloud inference.

---

## Architecture & Code-Sharing Breakdown

| Module | Targets | Responsibility |
| :--- | :--- | :--- |
| `core:domain` | `commonMain` (Android, Desktop, WasmJs) | 12+ deterministic game engines (`BlockStackEngine`, `GridFitEngine`, `CheckersEngine`, `SudokuEngine`, `BattleshipEngine`, `MathPuzzleEngine`, `ReactorEngine`, etc.), `LanDiscovery`, `SyncPacket`, `ProgressionStore`, **On-Device ML** (`FlowDifficultyRegressor`, `IntentBanditEngine`, `SocialIntentPredictor`), and **Telemetry** (`TelemetryBufferStore`, `SessionTelemetryTable`). |
| `core:network` | `jvmAndAndroidMain`, `wasmJsMain` | Embedded Ktor server & client, UDP peer/room discovery, `JvmFileTransferTransport`, and `FirebaseStorageRestUploader`. |
| `composeApp` | `androidMain`, `desktopMain`, `wasmJsMain` | Shared Compose Multiplatform UI (`SplitSignalApp`, `GamesHubScreen`, `GridFitScreen`, `BlockStackScreen`, `CheckersScreen`, `DirectChatSheet`, `NetworkScreen`, `ProfileScreen`). |

---

## Build & Run Instructions

### Desktop (JVM)
```bash
./gradlew :composeApp:run
```

### Android (Connected Device / Emulator)
```bash
./gradlew :composeApp:installDebug
```

### Web (WasmJs)
```bash
./gradlew :composeApp:wasmJsBrowserDevelopmentRun
```

### Run Unit Tests
```bash
./gradlew :core:domain:test
```

---

## How to Try Key Features

1. **Solo Adaptive Flow (`Grid Fit` & `Block Stack`):**
   - Open **Grid Fit** from the Play Hub, drag polyominoes from the tray onto the board (with finger-offset preview & emerald/crimson snap validation), and chain numbered levels (`Level 1..N`).
   - Open **Block Stack** for 7-bag SRS gameplay with 500 ms lock delay, `1x–8x` combo multipliers, and danger-zone alerts.
2. **1v1 Local Wi-Fi Duels:**
   - Launch SplitSignal on two devices (e.g., **Android + Desktop**) on the same Wi-Fi/hotspot.
   - Host a match from the Play Hub or **Network** tab—the second device discovers the room via UDP broadcast and joins with a single tap using a shared deterministic seed.
