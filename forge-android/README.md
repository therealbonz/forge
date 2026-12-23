# Forge — Android AI Developer Command Center

Native Kotlin + Jetpack Compose (Material 3) Android app for commanding AI coding agents running on a Cloud VPS or local PC (Ollama).

## What's included

- **Command** — Active multi-agent pipeline (`PM → Coding → Testing → Security`), chat stream with inline approval gates, quick chips, and voice instruction bottom sheet (backed by Android `SpeechRecognizer` with sample fallback when no speech service is installed).
- **Agents** — 6 specialized roles (PM, Coding, Testing, Security, Debugging, DevOps) with status filters and an interactive detail sheet to inspect logs, pause/resume, or switch between `Sandbox Auto` and `Ask Before Write`.
- **Review** — Segmented **Gates** (synced across tabs), **Diffs** (file-chip unified diff viewer + inline review notes), and **Repos** (branch, file, and commit browser).
- **Shell** — Host selector (`Docker`, `VPS SSH`, `Local PC`), resource readout, interactive command buffer, quick chips, and a **Safety Gate** bottom sheet powered by `CommandGuard` that intercepts destructive commands (`git push --force`, `rm -rf`, `DROP TABLE`, `systemctl restart`, etc.).
- **Infra** — Live `Cloud VPS` ↔ `Local PC (Ollama)` runner switching, WebSocket ping test, security policy toggles, and per-agent model routing overview.

## Project structure

```text
app/src/main/java/dev/forge/commandcenter/
├── MainActivity.kt
├── data/
│   ├── ForgeModels.kt         # Domain & immutable UI state models
│   ├── CommandGuard.kt        # Destructive shell safety-gate classifier
│   ├── ForgeBackendClient.kt  # Backend interface + DemoForgeBackendClient
│   └── DemoFixtures.kt        # Sample workspaces, agents, diffs, and logs
└── ui/
    ├── ForgeApp.kt            # Root Scaffold, navigation, sheets, snackbars
    ├── theme/Theme.kt         # Material 3 dark/light theme + semantic colors
    ├── state/ForgeViewModel.kt
    ├── components/
    │   ├── CommonChrome.kt    # TopBar, BottomNav, StatusPill, WorkspaceSheet
    │   └── VoiceSheet.kt      # SpeechRecognizer wrapper + waveform animation
    └── screens/
        ├── CommandScreen.kt
        ├── AgentsScreen.kt
        ├── ReviewScreen.kt
        ├── TerminalScreen.kt
        └── InfraScreen.kt
```

## Build & test

Requires JDK 17+ and Android SDK 35.

```bash
# Run unit tests
./gradlew testDebugUnitTest

# Build debug APK (app/build/outputs/apk/debug/app-debug.apk)
./gradlew assembleDebug
```

## Connecting a real backend

The app ships in standalone demo mode via `DemoForgeBackendClient`. To connect to your Rails API + ActionCable WebSocket + Python orchestrator:

1. Implement `ForgeBackendClient` (`data/ForgeBackendClient.kt`) using OkHttp/Ktor for REST calls and WebSocket streaming.
2. Pass your implementation into `ForgeViewModel` from `MainActivity.kt` (or wire a DI framework such as Hilt/Koin).
3. Enforce `CommandGuard` and approval gates on the **server side** as well — client-side checks are for UX only.
