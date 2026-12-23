# Forge Backend — Rails API + ActionCable + Python Orchestrator

Control plane and multi-agent runner for the [Forge Android app](../forge-android).

## Architecture

```text
Android (Kotlin + Compose + OkHttp)
   │  REST (Authorization: Bearer FORGE_API_TOKEN)
   │  WebSocket (/cable -> CommandChannel)
   ▼
Rails 8 API + ActionCable + Sidekiq  ──► PostgreSQL 16 & Redis 7
   │  POST /runs (DispatchRunJob)
   ▼
Python 3.12 FastAPI Orchestrator
   │  PM -> Coding -> Testing -> Security (OpenAI / OpenRouter / Ollama / stub)
   └─► POST /api/v1/internal/runs/:id/events (X-Forge-Internal-Token)
          └─► ActionCable broadcasts live updates to Android
```

## Quick start (Docker Compose)

```bash
cd forge-backend
cp .env.example .env
docker compose up --build
```

Services:
- **Rails API + ActionCable:** `http://localhost:3000` (`ws://localhost:3000/cable`)
- **Python Orchestrator:** `http://localhost:8001` (`http://localhost:8001/docs`)
- **PostgreSQL 16:** `localhost:5432`
- **Redis 7:** `localhost:6379`

From an Android emulator, use `http://10.0.2.2:3000` as the Backend URL in the app's **Infra** tab. From a physical phone on the same Wi-Fi, use your machine's LAN IP (e.g., `http://192.168.1.25:3000`).

## Local Python orchestrator only (no Docker)

```bash
cd forge-backend/orchestrator
uvicorn app.main:app --reload --port 8001
```

## Key endpoints

| Method | Path | Purpose |
| --- | --- | --- |
| `GET` | `/api/v1/health` | Unauthenticated liveness check |
| `GET` | `/api/v1/ping?runner=vps\|local` | Pings Python orchestrator + latency |
| `GET` | `/api/v1/state` | Bootstraps workspaces, agents, gates, policies, messages, diff notes |
| `POST` | `/api/v1/runs` | Creates `AgentRun`, broadcasts `run_created`, enqueues Sidekiq job |
| `POST` | `/api/v1/approvals/:id/resolve` | Approves/rejects a gate and broadcasts `approval_resolved` |
| `PATCH` | `/api/v1/agents/:id` | Updates agent `status` or `auto_mode` |
| `PATCH` | `/api/v1/policies/:id` | Toggles a security policy |
| `POST` | `/api/v1/shell/exec` | Server-side `CommandGuard` + sandbox execution |
| `POST` | `/api/v1/diffs/:file_id/notes` | Persists inline diff review note |
| `POST` | `/api/v1/internal/runs/:run_id/events` | Internal callback from Python orchestrator |
