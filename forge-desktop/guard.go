package main

import (
	"regexp"
	"strings"
)

type guardRule struct {
	re     *regexp.Regexp
	reason string
}

var destructiveRules = []guardRule{
	{regexp.MustCompile(`(?i)\brm\s+-[a-z]*r[a-z]*f\b`), "Recursive forced delete (rm -rf)"},
	{regexp.MustCompile(`(?i)\bremove-item\b.*-recurse`), "Recursive Windows delete (Remove-Item -Recurse)"},
	{regexp.MustCompile(`(?i)\bdel\s+/[sq]`), "Bulk Windows delete (del /s or /q)"},
	{regexp.MustCompile(`(?i)\brmdir\s+/s`), "Recursive Windows directory delete (rmdir /s)"},
	{regexp.MustCompile(`(?i)\bformat\s+[a-z]:`), "Disk format command"},
	{regexp.MustCompile(`(?i)\bgit\s+push\b.*(--force|-f\b)`), "Force push rewrites Git history"},
	{regexp.MustCompile(`(?i)\bgit\s+reset\s+--hard\b`), "Hard Git reset discards changes"},
	{regexp.MustCompile(`(?i)\b(drop|truncate)\s+(table|database|schema)\b`), "Destructive SQL statement"},
	{regexp.MustCompile(`(?i)\b(systemctl|service)\s+(stop|restart|disable)\b`), "Service lifecycle change"},
	{regexp.MustCompile(`(?i)\b(stop-service|restart-service|shutdown|reboot)\b`), "System/service shutdown or restart"},
	{regexp.MustCompile(`(?i)\bcurl\b.*\|\s*(sh|bash|powershell|iex)\b`), "Piped remote script execution"},
}

func checkCommandGuard(cmd string) (bool, string) {
	trimmed := strings.TrimSpace(cmd)
	if trimmed == "" {
		return false, ""
	}
	for _, rule := range destructiveRules {
		if rule.re.MatchString(trimmed) {
			return true, rule.reason
		}
	}
	return false, ""
}
