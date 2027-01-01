# Forge — AI Developer Command Center

Monorepo containing the **Forge Android app**, **Forge Windows desktop app**, and **Forge backend** (Rails 8 API + ActionCable WebSockets + Sidekiq + Python FastAPI orchestrator + isolated sandbox).

## Layout

- [`forge-android/`](./forge-android) — Kotlin + Jetpack Compose (Material 3) Android app with OkHttp REST + ActionCable WebSocket streaming, voice input, multi-agent controls, diff/approval gates, FTPS client, and a guarded shell.
- [`forge-desktop/`](./forge-desktop) — Portable Go Windows desktop app (`ForgeCommandCenter.exe`) with embedded UI, system tray, PowerShell bridge, FTPS browser, and local Ollama chat.
- [`forge-backend/`](./forge-backend) — Docker Compose stack with:
  - `rails-api` (Rails 8 API + ActionCable on `:3000` / `/cable`)
  - `sidekiq` (async job runner dispatching runs to Python)
  - `orchestrator` (Python 3.12 FastAPI multi-agent pipeline on `:8001`)
  - `sandbox` (isolated Python container on `:8002` for git clone/diff, file edits, and test execution)
  - `scripts` (token rotation and VPS SSH hardening helpers)
  - `postgres` (PostgreSQL 16)
  - `redis` (Redis 7)

## Quick start

```bash
# 1. Start backend stack
cd forge-backend
cp .env.example .env
docker compose up --build

# 2. Build & test Android APK
cd ../forge-android
./gradlew testDebugUnitTest assembleDebug

# 3. Build & test Windows desktop executable
cd ../forge-desktop
go test -v ./...
CGO_ENABLED=0 GOOS=windows GOARCH=amd64 go build -trimpath -ldflags="-s -w -H=windowsgui" -o dist/ForgeCommandCenter.exe .
```

## Unit tests

```bash
# Python orchestrator & sandbox
(cd forge-backend/orchestrator && python3 -m unittest discover -s tests -v)
(cd forge-backend/sandbox && python3 -m unittest discover -p 'test_*.py' -v)

# Rails standalone service tests
(cd forge-backend/rails-api && ruby test/services_test.rb && ruby test/project_templates_test.rb && ruby test/ftp_service_test.rb)

# Desktop (Go) & Android (Gradle)
(cd forge-desktop && go test -v ./...)
(cd forge-android && ./gradlew testDebugUnitTest)
```

Open the Android app's **Infra** tab, switch to **Rails API**, and point it at:
- Android emulator: `http://10.0.2.2:3000`
- Physical phone on same Wi-Fi: `http://<your-computer-lan-ip>:3000`
- Token: `dev-client-token` (or your `FORGE_API_TOKEN` from `.env`)
