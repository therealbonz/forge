# Forge Command Center (Windows Desktop)

Single portable Windows executable (`ForgeCommandCenter.exe`, ~6.8 MB, zero external dependencies).

## Run on Windows
1. Download `ForgeCommandCenter.exe` and double-click it (Windows SmartScreen may ask you to click **More info → Run anyway** because the binary isn't code-signed yet).
2. In **Infra**, confirm the URL (`https://forge.therealbonz.com`), paste your `FORGE_API_TOKEN`, and click **Save & Connect**.
3. Config is saved locally at `%APPDATA%\ForgeCommandCenter\config.json`.

## Features
- Live **Command** view over ActionCable WebSocket (`PM → Coding → Testing → Security`), repo selector, and Edge voice dictation
- **Review**: unified diff viewer, inline review notes, approval gates (**Approve & Push PR** / **Reject**), and live GitHub repo explorer
- **Agents**: pause/resume and auto-mode toggles
- **Shell**: switch between **VPS Sandbox** and real **Local PC (PowerShell)** with destructive-command guard confirmation
- **FTPS**: full Explicit FTPS browser, folder creation, inline text editor, local file upload, rename, and delete
- **Infra**: server health pings, **Check This PC Ollama** (`127.0.0.1:11434`), security policy toggles, and desktop notifications

## Build from Linux/macOS/Windows
```bash
go test -v ./...
CGO_ENABLED=0 GOOS=windows GOARCH=amd64 go build -trimpath -ldflags="-s -w -H=windowsgui" -o dist/ForgeCommandCenter.exe .
```
