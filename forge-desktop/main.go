package main

import (
	"bytes"
	"context"
	"crypto/rand"
	"embed"
	"encoding/hex"
	"encoding/json"
	"flag"
	"fmt"
	"io"
	"io/fs"
	"log"
	"net"
	"net/http"
	"os"
	"os/exec"
	"path/filepath"
	"runtime"
	"strings"
	"sync"
	"time"
)

//go:embed ui/*
var embeddedUI embed.FS

type appServer struct {
	mu         sync.RWMutex
	cfg        DesktopConfig
	cfgPath    string
	nonce      string
	httpClient *http.Client
	quitCh     chan struct{}
	quitOnce   sync.Once
}

func generateNonce() string {
	b := make([]byte, 24)
	_, _ = rand.Read(b)
	return hex.EncodeToString(b)
}

func (s *appServer) requireNonce(w http.ResponseWriter, r *http.Request) bool {
	if r.Header.Get("X-Forge-Desktop-Nonce") != s.nonce {
		writeJSON(w, http.StatusForbidden, map[string]any{"error": "invalid desktop session nonce"})
		return false
	}
	return true
}

func writeJSON(w http.ResponseWriter, status int, payload any) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.WriteHeader(status)
	_ = json.NewEncoder(w).Encode(payload)
}

func (s *appServer) routes() http.Handler {
	mux := http.NewServeMux()
	uiFS, err := fs.Sub(embeddedUI, "ui")
	if err != nil {
		log.Fatalf("embedded ui error: %v", err)
	}
	staticServer := http.FileServer(http.FS(uiFS))

	mux.HandleFunc("/desktop/config", s.handleConfig)
	mux.HandleFunc("/desktop/ws-url", s.handleWSURL)
	mux.HandleFunc("/desktop/ollama", s.handleOllamaTags)
	mux.HandleFunc("/desktop/ollama/chat", s.handleOllamaChat)
	mux.HandleFunc("/desktop/open-url", s.handleOpenURL)
	mux.HandleFunc("/desktop/autostart", s.handleAutoStart)
	mux.HandleFunc("/desktop/shell/local", s.handleLocalShell)
	mux.HandleFunc("/desktop/info", s.handleInfo)
	mux.HandleFunc("/desktop/quit", s.handleQuit)
	mux.HandleFunc("/proxy/", s.handleProxy)

	mux.HandleFunc("/", func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path == "/" || r.URL.Path == "/index.html" {
			raw, readErr := fs.ReadFile(uiFS, "index.html")
			if readErr != nil {
				http.Error(w, "missing index.html", http.StatusInternalServerError)
				return
			}
			injected := strings.Replace(
				string(raw),
				"__FORGE_DESKTOP_NONCE__",
				s.nonce,
				1,
			)
			w.Header().Set("Content-Type", "text/html; charset=utf-8")
			w.Header().Set("Cache-Control", "no-store")
			_, _ = w.Write([]byte(injected))
			return
		}
		staticServer.ServeHTTP(w, r)
	})

	return mux
}

func (s *appServer) handleInfo(w http.ResponseWriter, r *http.Request) {
	if !s.requireNonce(w, r) {
		return
	}
	host, _ := os.Hostname()
	writeJSON(w, http.StatusOK, map[string]any{
		"os":       runtime.GOOS,
		"arch":     runtime.GOARCH,
		"hostname": host,
		"version":  "0.1.0",
		"cfg_path": s.cfgPath,
	})
}

func (s *appServer) handleConfig(w http.ResponseWriter, r *http.Request) {
	if !s.requireNonce(w, r) {
		return
	}
	switch r.Method {
	case http.MethodGet:
		s.mu.RLock()
		cfg := s.cfg
		s.mu.RUnlock()
		writeJSON(w, http.StatusOK, cfg)
	case http.MethodPost, http.MethodPut:
		var incoming DesktopConfig
		if err := json.NewDecoder(io.LimitReader(r.Body, 1<<16)).Decode(&incoming); err != nil {
			writeJSON(w, http.StatusBadRequest, map[string]any{"error": "invalid json"})
			return
		}
		s.mu.Lock()
		incoming.BackendURL = normalizeBackendURL(incoming.BackendURL)
		if incoming.Runner != "vps" && incoming.Runner != "local" {
			incoming.Runner = s.cfg.Runner
		}
		if strings.TrimSpace(incoming.WorkspaceID) == "" {
			incoming.WorkspaceID = s.cfg.WorkspaceID
		}
		if incoming.FtpPort == "" {
			incoming.FtpPort = "21"
		}
		err := saveConfig(s.cfgPath, incoming)
		if err == nil {
			s.cfg = incoming
		}
		s.mu.Unlock()
		if err != nil {
			writeJSON(w, http.StatusInternalServerError, map[string]any{"error": err.Error()})
			return
		}
		writeJSON(w, http.StatusOK, incoming)
	default:
		writeJSON(w, http.StatusMethodNotAllowed, map[string]any{"error": "method not allowed"})
	}
}

func (s *appServer) handleWSURL(w http.ResponseWriter, r *http.Request) {
	if !s.requireNonce(w, r) {
		return
	}
	s.mu.RLock()
	cfg := s.cfg
	s.mu.RUnlock()
	writeJSON(w, http.StatusOK, map[string]any{
		"ws_url":       toCableURL(cfg.BackendURL, cfg.APIToken),
		"workspace_id": cfg.WorkspaceID,
	})
}

func (s *appServer) handleOllamaTags(w http.ResponseWriter, r *http.Request) {
	if !s.requireNonce(w, r) {
		return
	}
	started := time.Now()
	client := &http.Client{Timeout: 3 * time.Second}
	resp, err := client.Get("http://127.0.0.1:11434/api/tags")
	if err != nil {
		writeJSON(w, http.StatusOK, map[string]any{
			"reachable":  false,
			"latency_ms": time.Since(started).Milliseconds(),
			"models":     []string{},
			"error":      err.Error(),
		})
		return
	}
	defer resp.Body.Close()

	var parsed struct {
		Models []struct {
			Name string `json:"name"`
		} `json:"models"`
	}
	_ = json.NewDecoder(resp.Body).Decode(&parsed)
	names := make([]string, 0, len(parsed.Models))
	for _, m := range parsed.Models {
		if m.Name != "" {
			names = append(names, m.Name)
		}
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"reachable":  resp.StatusCode >= 200 && resp.StatusCode < 300,
		"latency_ms": time.Since(started).Milliseconds(),
		"models":     names,
	})
}

func isSafeExternalURL(raw string) bool {
	lower := strings.ToLower(strings.TrimSpace(raw))
	return strings.HasPrefix(lower, "https://") || strings.HasPrefix(lower, "http://")
}

func (s *appServer) handleOpenURL(w http.ResponseWriter, r *http.Request) {
	if !s.requireNonce(w, r) {
		return
	}
	if r.Method != http.MethodPost {
		writeJSON(w, http.StatusMethodNotAllowed, map[string]any{"error": "method not allowed"})
		return
	}
	var req struct {
		URL string `json:"url"`
	}
	if err := json.NewDecoder(io.LimitReader(r.Body, 4096)).Decode(&req); err != nil {
		writeJSON(w, http.StatusBadRequest, map[string]any{"error": "invalid json"})
		return
	}
	target := strings.TrimSpace(req.URL)
	if !isSafeExternalURL(target) {
		writeJSON(w, http.StatusBadRequest, map[string]any{"error": "only http/https URLs allowed"})
		return
	}
	var cmd *exec.Cmd
	if runtime.GOOS == "windows" {
		cmd = exec.Command("rundll32", "url.dll,FileProtocolHandler", target)
	} else {
		cmd = exec.Command("xdg-open", target)
	}
	_ = cmd.Start()
	writeJSON(w, http.StatusOK, map[string]any{"opened": target})
}

const winRunRegKey = `HKCU\Software\Microsoft\Windows\CurrentVersion\Run`
const winRunRegName = "ForgeCommandCenter"

func isAutoStartEnabled() bool {
	if runtime.GOOS != "windows" {
		return false
	}
	err := exec.Command("reg", "query", winRunRegKey, "/v", winRunRegName).Run()
	return err == nil
}

func setAutoStartEnabled(enabled bool) error {
	if runtime.GOOS != "windows" {
		return nil
	}
	if !enabled {
		_ = exec.Command("reg", "delete", winRunRegKey, "/v", winRunRegName, "/f").Run()
		return nil
	}
	exePath, err := os.Executable()
	if err != nil {
		return err
	}
	cmdVal := fmt.Sprintf("\"%s\" --minimized", exePath)
	return exec.Command("reg", "add", winRunRegKey, "/v", winRunRegName, "/t", "REG_SZ", "/d", cmdVal, "/f").Run()
}

func (s *appServer) handleAutoStart(w http.ResponseWriter, r *http.Request) {
	if !s.requireNonce(w, r) {
		return
	}
	switch r.Method {
	case http.MethodGet:
		writeJSON(w, http.StatusOK, map[string]any{
			"supported": runtime.GOOS == "windows",
			"enabled":   isAutoStartEnabled(),
		})
	case http.MethodPost:
		var req struct {
			Enabled bool `json:"enabled"`
		}
		if err := json.NewDecoder(io.LimitReader(r.Body, 1024)).Decode(&req); err != nil {
			writeJSON(w, http.StatusBadRequest, map[string]any{"error": "invalid json"})
			return
		}
		if err := setAutoStartEnabled(req.Enabled); err != nil {
			writeJSON(w, http.StatusInternalServerError, map[string]any{"error": err.Error()})
			return
		}
		writeJSON(w, http.StatusOK, map[string]any{
			"supported": runtime.GOOS == "windows",
			"enabled":   isAutoStartEnabled(),
		})
	default:
		writeJSON(w, http.StatusMethodNotAllowed, map[string]any{"error": "method not allowed"})
	}
}

func (s *appServer) handleOllamaChat(w http.ResponseWriter, r *http.Request) {
	if !s.requireNonce(w, r) {
		return
	}
	if r.Method != http.MethodPost {
		writeJSON(w, http.StatusMethodNotAllowed, map[string]any{"error": "method not allowed"})
		return
	}
	var req struct {
		Model    string              `json:"model"`
		Messages []map[string]string `json:"messages"`
	}
	if err := json.NewDecoder(io.LimitReader(r.Body, 1<<20)).Decode(&req); err != nil {
		writeJSON(w, http.StatusBadRequest, map[string]any{"error": "invalid json"})
		return
	}
	model := strings.TrimSpace(req.Model)
	if model == "" {
		model = "qwen2.5-coder:7b-16k"
	}
	payload, _ := json.Marshal(map[string]any{
		"model":    model,
		"messages": req.Messages,
		"stream":   false,
	})
	started := time.Now()
	client := &http.Client{Timeout: 120 * time.Second}
	resp, err := client.Post("http://127.0.0.1:11434/api/chat", "application/json", bytes.NewReader(payload))
	if err != nil {
		writeJSON(w, http.StatusBadGateway, map[string]any{"error": "Local PC Ollama unreachable: " + err.Error()})
		return
	}
	defer resp.Body.Close()
	if resp.StatusCode < 200 || resp.StatusCode >= 300 {
		rawErr, _ := io.ReadAll(io.LimitReader(resp.Body, 2048))
		writeJSON(w, http.StatusBadGateway, map[string]any{"error": fmt.Sprintf("Ollama HTTP %d: %s", resp.StatusCode, strings.TrimSpace(string(rawErr)))})
		return
	}
	var parsed struct {
		Model   string `json:"model"`
		Message struct {
			Content string `json:"content"`
		} `json:"message"`
	}
	if err := json.NewDecoder(resp.Body).Decode(&parsed); err != nil {
		writeJSON(w, http.StatusBadGateway, map[string]any{"error": "invalid Ollama response"})
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"model":      parsed.Model,
		"reply":      parsed.Message.Content,
		"latency_ms": time.Since(started).Milliseconds(),
	})
}

func (s *appServer) handleLocalShell(w http.ResponseWriter, r *http.Request) {
	if !s.requireNonce(w, r) {
		return
	}
	if r.Method != http.MethodPost {
		writeJSON(w, http.StatusMethodNotAllowed, map[string]any{"error": "method not allowed"})
		return
	}
	var req struct {
		Command      string `json:"command"`
		AllowGuarded bool   `json:"allow_guarded"`
	}
	if err := json.NewDecoder(io.LimitReader(r.Body, 1<<16)).Decode(&req); err != nil {
		writeJSON(w, http.StatusBadRequest, map[string]any{"error": "invalid json"})
		return
	}
	cmdStr := strings.TrimSpace(req.Command)
	if cmdStr == "" {
		writeJSON(w, http.StatusOK, map[string]any{"blocked": false, "exit_code": 0, "lines": []map[string]string{}})
		return
	}
	if blocked, reason := checkCommandGuard(cmdStr); blocked && !req.AllowGuarded {
		writeJSON(w, http.StatusForbidden, map[string]any{
			"blocked": true,
			"reason":  reason,
		})
		return
	}

	ctx, cancel := context.WithTimeout(r.Context(), 20*time.Second)
	defer cancel()

	var cmd *exec.Cmd
	if runtime.GOOS == "windows" {
		cmd = exec.CommandContext(ctx, "powershell.exe", "-NoProfile", "-NonInteractive", "-Command", cmdStr)
	} else {
		cmd = exec.CommandContext(ctx, "/bin/bash", "-lc", cmdStr)
	}
	var stdout, stderr bytes.Buffer
	cmd.Stdout = &stdout
	cmd.Stderr = &stderr

	started := time.Now()
	err := cmd.Run()
	elapsed := time.Since(started).Milliseconds()
	exitCode := 0
	if err != nil {
		if ctx.Err() == context.DeadlineExceeded {
			writeJSON(w, http.StatusOK, map[string]any{
				"blocked":     false,
				"real":        true,
				"exit_code":   124,
				"duration_ms": elapsed,
				"lines":       []map[string]string{{"kind": "ERROR", "text": "Command timed out after 20s"}},
			})
			return
		}
		if ee, ok := err.(*exec.ExitError); ok {
			exitCode = ee.ExitCode()
		} else {
			exitCode = 1
		}
	}

	lines := make([]map[string]string, 0, 2)
	outText := strings.TrimRight(limitBytes(stdout.String(), 65536), "\r\n")
	errText := strings.TrimRight(limitBytes(stderr.String(), 65536), "\r\n")
	if outText != "" {
		kind := "OUTPUT"
		if exitCode == 0 && errText == "" {
			kind = "SUCCESS"
		}
		lines = append(lines, map[string]string{"kind": kind, "text": outText})
	}
	if errText != "" {
		kind := "ERROR"
		if exitCode == 0 {
			kind = "WARNING"
		}
		lines = append(lines, map[string]string{"kind": kind, "text": errText})
	}
	if len(lines) == 0 {
		lines = append(lines, map[string]string{"kind": "META", "text": fmt.Sprintf("(exit %d, %d ms)", exitCode, elapsed)})
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"blocked":     false,
		"real":        true,
		"exit_code":   exitCode,
		"duration_ms": elapsed,
		"lines":       lines,
	})
}

func (s *appServer) handleProxy(w http.ResponseWriter, r *http.Request) {
	if !s.requireNonce(w, r) {
		return
	}
	subPath := strings.TrimPrefix(r.URL.Path, "/proxy")
	if !strings.HasPrefix(subPath, "/api/v1/") {
		writeJSON(w, http.StatusBadRequest, map[string]any{"error": "only /api/v1/* routes are proxied"})
		return
	}

	s.mu.RLock()
	cfg := s.cfg
	s.mu.RUnlock()

	target := normalizeBackendURL(cfg.BackendURL) + subPath
	if r.URL.RawQuery != "" {
		target += "?" + r.URL.RawQuery
	}

	bodyBytes, err := io.ReadAll(io.LimitReader(r.Body, 12<<20))
	if err != nil {
		writeJSON(w, http.StatusBadRequest, map[string]any{"error": "failed reading request body"})
		return
	}

	upReq, err := http.NewRequestWithContext(r.Context(), r.Method, target, bytes.NewReader(bodyBytes))
	if err != nil {
		writeJSON(w, http.StatusBadRequest, map[string]any{"error": err.Error()})
		return
	}
	if ct := r.Header.Get("Content-Type"); ct != "" {
		upReq.Header.Set("Content-Type", ct)
	}
	upReq.Header.Set("Accept", "application/json")
	if strings.TrimSpace(cfg.APIToken) != "" {
		upReq.Header.Set("Authorization", "Bearer "+strings.TrimSpace(cfg.APIToken))
	}

	resp, err := s.httpClient.Do(upReq)
	if err != nil {
		writeJSON(w, http.StatusBadGateway, map[string]any{"error": "upstream unreachable: " + err.Error()})
		return
	}
	defer resp.Body.Close()

	if ct := resp.Header.Get("Content-Type"); ct != "" {
		w.Header().Set("Content-Type", ct)
	}
	w.WriteHeader(resp.StatusCode)
	_, _ = io.Copy(w, io.LimitReader(resp.Body, 16<<20))
}

func (s *appServer) handleQuit(w http.ResponseWriter, r *http.Request) {
	if !s.requireNonce(w, r) {
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"status": "closing"})
	s.quitOnce.Do(func() {
		go func() {
			time.Sleep(150 * time.Millisecond)
			close(s.quitCh)
		}()
	})
}

func limitBytes(s string, max int) string {
	if len(s) <= max {
		return s
	}
	return s[:max] + "\n... (truncated)"
}

func findAppBrowser() (string, []string) {
	if runtime.GOOS == "windows" {
		candidates := []string{
			filepath.Join(os.Getenv("ProgramFiles(x86)"), "Microsoft", "Edge", "Application", "msedge.exe"),
			filepath.Join(os.Getenv("ProgramFiles"), "Microsoft", "Edge", "Application", "msedge.exe"),
			filepath.Join(os.Getenv("ProgramFiles"), "Google", "Chrome", "Application", "chrome.exe"),
			filepath.Join(os.Getenv("ProgramFiles(x86)"), "Google", "Chrome", "Application", "chrome.exe"),
		}
		for _, c := range candidates {
			if c != "" {
				if _, err := os.Stat(c); err == nil {
					return c, nil
				}
			}
		}
		for _, name := range []string{"msedge.exe", "chrome.exe"} {
			if p, err := exec.LookPath(name); err == nil {
				return p, nil
			}
		}
		return "rundll32", []string{"url.dll,FileProtocolHandler"}
	}
	for _, name := range []string{"xdg-open", "open"} {
		if p, err := exec.LookPath(name); err == nil {
			return p, nil
		}
	}
	return "", nil
}

func launchDesktopWindow(appURL string) *exec.Cmd {
	bin, prefix := findAppBrowser()
	if bin == "" {
		return nil
	}
	if runtime.GOOS == "windows" && len(prefix) == 0 {
		base, _ := os.UserConfigDir()
		profile := filepath.Join(base, "ForgeCommandCenter", "webview")
		_ = os.MkdirAll(profile, 0o700)
		args := []string{
			"--app=" + appURL,
			"--window-size=1320,860",
			"--user-data-dir=" + profile,
			"--no-first-run",
			"--no-default-browser-check",
		}
		cmd := exec.Command(bin, args...)
		_ = cmd.Start()
		return cmd
	}
	args := append(prefix, appURL)
	cmd := exec.Command(bin, args...)
	_ = cmd.Start()
	return cmd
}

func main() {
	portFlag := flag.Int("port", 0, "loopback port (0 = auto)")
	noBrowser := flag.Bool("no-browser", false, "do not auto-launch browser window")
	minimized := flag.Bool("minimized", false, "start quietly in system tray without opening window")
	flag.Parse()

	cfgPath, err := configFilePath()
	if err != nil {
		log.Fatalf("config path error: %v", err)
	}
	srv := &appServer{
		cfg:     loadConfig(cfgPath),
		cfgPath: cfgPath,
		nonce:   generateNonce(),
		httpClient: &http.Client{
			Timeout: 90 * time.Second,
		},
		quitCh: make(chan struct{}),
	}

	ln, err := net.Listen("tcp", fmt.Sprintf("127.0.0.1:%d", *portFlag))
	if err != nil {
		log.Fatalf("failed to bind loopback: %v", err)
	}
	appURL := "http://" + ln.Addr().String()

	httpSrv := &http.Server{
		Handler:      srv.routes(),
		ReadTimeout:  30 * time.Second,
		WriteTimeout: 120 * time.Second,
	}

	go func() {
		if err := httpSrv.Serve(ln); err != nil && err != http.ErrServerClosed {
			log.Printf("server error: %v", err)
		}
	}()

	if !*noBrowser {
		var stopTray func()
		if runtime.GOOS == "windows" {
			stopTray = startTray(
				func() { launchDesktopWindow(appURL) },
				func() { srv.quitOnce.Do(func() { close(srv.quitCh) }) },
			)
			defer stopTray()
		}
		if !*minimized || runtime.GOOS != "windows" {
			cmd := launchDesktopWindow(appURL)
			if cmd != nil && runtime.GOOS != "windows" {
				go func() {
					started := time.Now()
					_ = cmd.Wait()
					if time.Since(started) > 2*time.Second {
						srv.quitOnce.Do(func() { close(srv.quitCh) })
					}
				}()
			}
		}
	} else {
		fmt.Printf("Forge Desktop listening on %s\n", appURL)
	}

	<-srv.quitCh
	ctx, cancel := context.WithTimeout(context.Background(), 3*time.Second)
	defer cancel()
	_ = httpSrv.Shutdown(ctx)
}
