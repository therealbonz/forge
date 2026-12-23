# Forge — AI Developer Command Center

Monorepo containing the **Forge Android app** and **Forge backend** (Rails 8 API + ActionCable WebSockets + Sidekiq + Python FastAPI orchestrator).

## Layout

- [`forge-android/`](./forge-android) — Kotlin + Jetpack Compose (Material 3) Android app with OkHttp REST + ActionCable WebSocket streaming, voice input, multi-agent controls, diff/approval gates, and a guarded shell.
- [`forge-backend/`](./forge-backend) — Docker Compose stack with:
  - `rails-api` (Rails 8 API + ActionCable on `:3000` / `/cable`)
  - `sidekiq` (async job runner dispatching runs to Python)
  - `orchestrator` (Python 3.12 FastAPI multi-agent pipeline on `:8001`)
  - `postgres` (PostgreSQL 16)
  - `redis` (Redis 7)

## Quick start

```bash
# 1. Start backend stack
cd forge-backend
cp .env.example .env
docker compose up --build

# 2. Build Android APK
cd ../forge-android
./gradlew testDebugUnitTest assembleDebug
```

Open the Android app's **Infra** tab, switch to **Rails API**, and point it at:
- Android emulator: `http://10.0.2.2:3000`
- Physical phone on same Wi-Fi: `http://<your-computer-lan-ip>:3000`
- Token: `dev-client-token` (or your `FORGE_API_TOKEN` from `.env`)
