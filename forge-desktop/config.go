package main

import (
	"encoding/json"
	"net/url"
	"os"
	"path/filepath"
	"strings"
)

type DesktopConfig struct {
	BackendURL  string `json:"backend_url"`
	APIToken    string `json:"api_token"`
	Runner      string `json:"runner"`
	WorkspaceID string `json:"workspace_id"`
	FtpHost     string `json:"ftp_host"`
	FtpPort     string `json:"ftp_port"`
	FtpUser     string `json:"ftp_user"`
	FtpPass     string `json:"ftp_pass"`
	FtpTLS      bool   `json:"ftp_tls"`
}

func defaultConfig() DesktopConfig {
	return DesktopConfig{
		BackendURL:  "https://forge.therealbonz.com",
		APIToken:    "",
		Runner:      "local",
		WorkspaceID: "billing-api",
		FtpHost:     "forge.therealbonz.com",
		FtpPort:     "21",
		FtpUser:     "forgeftp",
		FtpPass:     "",
		FtpTLS:      true,
	}
}

func configFilePath() (string, error) {
	base, err := os.UserConfigDir()
	if err != nil {
		home, hErr := os.UserHomeDir()
		if hErr != nil {
			return "", hErr
		}
		base = filepath.Join(home, ".config")
	}
	dir := filepath.Join(base, "ForgeCommandCenter")
	if err := os.MkdirAll(dir, 0o700); err != nil {
		return "", err
	}
	return filepath.Join(dir, "config.json"), nil
}

func loadConfig(path string) DesktopConfig {
	cfg := defaultConfig()
	data, err := os.ReadFile(path)
	if err != nil {
		return cfg
	}
	_ = json.Unmarshal(data, &cfg)
	cfg.BackendURL = normalizeBackendURL(cfg.BackendURL)
	if cfg.Runner != "vps" && cfg.Runner != "local" {
		cfg.Runner = "local"
	}
	if strings.TrimSpace(cfg.WorkspaceID) == "" {
		cfg.WorkspaceID = "billing-api"
	}
	if strings.TrimSpace(cfg.FtpPort) == "" {
		cfg.FtpPort = "21"
	}
	return cfg
}

func saveConfig(path string, cfg DesktopConfig) error {
	cfg.BackendURL = normalizeBackendURL(cfg.BackendURL)
	cfg.APIToken = strings.TrimSpace(cfg.APIToken)
	if cfg.Runner != "vps" && cfg.Runner != "local" {
		cfg.Runner = "local"
	}
	data, err := json.MarshalIndent(cfg, "", "  ")
	if err != nil {
		return err
	}
	if err := os.MkdirAll(filepath.Dir(path), 0o700); err != nil {
		return err
	}
	return os.WriteFile(path, data, 0o600)
}

func normalizeBackendURL(raw string) string {
	trimmed := strings.TrimRight(strings.TrimSpace(raw), "/")
	if trimmed == "" {
		return "https://forge.therealbonz.com"
	}
	lower := strings.ToLower(trimmed)
	switch {
	case strings.HasPrefix(lower, "https://"):
		return "https://" + trimmed[8:]
	case strings.HasPrefix(lower, "http://"):
		return "http://" + trimmed[7:]
	default:
		return "https://" + trimmed
	}
}

func toCableURL(backendURL, token string) string {
	base := normalizeBackendURL(backendURL)
	lower := strings.ToLower(base)
	wsBase := base
	switch {
	case strings.HasPrefix(lower, "https://"):
		wsBase = "wss://" + base[8:]
	case strings.HasPrefix(lower, "http://"):
		wsBase = "ws://" + base[7:]
	}
	if strings.TrimSpace(token) == "" {
		return wsBase + "/cable"
	}
	return wsBase + "/cable?token=" + url.QueryEscape(strings.TrimSpace(token))
}
