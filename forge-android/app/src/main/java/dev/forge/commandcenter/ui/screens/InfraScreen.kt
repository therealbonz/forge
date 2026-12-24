package dev.forge.commandcenter.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.forge.commandcenter.data.BackendMode
import dev.forge.commandcenter.data.ConnectionStatus
import dev.forge.commandcenter.data.ExecutionRunner
import dev.forge.commandcenter.data.ForgeUiState
import dev.forge.commandcenter.ui.components.StatusPill
import dev.forge.commandcenter.ui.theme.LocalForgeColors

@Composable
fun InfraScreen(
    state: ForgeUiState,
    onBackendModeChange: (BackendMode) -> Unit,
    onBackendUrlChange: (String) -> Unit,
    onApiTokenChange: (String) -> Unit,
    onConnectBackend: () -> Unit,
    onSelectRunner: (ExecutionRunner) -> Unit,
    onPingRunner: () -> Unit,
    onTogglePolicy: (String) -> Unit,
    onResetDemo: () -> Unit,
    onClearConnection: () -> Unit = {},
    onClearRunner: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val sem = LocalForgeColors.current
    val (connBg, connFg) = when (state.connectionStatus) {
        ConnectionStatus.CONNECTED -> sem.successContainer to sem.success
        ConnectionStatus.CONNECTING -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) to MaterialTheme.colorScheme.primary
        ConnectionStatus.ERROR -> sem.dangerContainer to sem.danger
        ConnectionStatus.OFFLINE -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, sem.hairline, RoundedCornerShape(16.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.CloudDone, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                        Text("Backend Connection", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                    }
                    StatusPill(text = state.connectionStatus.label, textColor = connFg, backgroundColor = connBg, showDot = true)
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BackendMode.entries.forEach { mode ->
                        val selected = state.backendMode == mode
                        if (selected) {
                            Button(
                                onClick = { onBackendModeChange(mode) },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(mode.label, maxLines = 1, fontSize = 12.sp)
                            }
                        } else {
                            OutlinedButton(
                                onClick = { onBackendModeChange(mode) },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(mode.label, maxLines = 1, fontSize = 12.sp)
                            }
                        }
                    }
                }

                if (state.backendMode == BackendMode.REMOTE) {
                    OutlinedTextField(
                        value = state.backendUrl,
                        onValueChange = onBackendUrlChange,
                        label = { Text("Rails API URL") },
                        supportingText = { Text("Phone: http://<LAN-IP>:3000 · Emulator: 10.0.2.2:3000") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedBorderColor = sem.hairline,
                            focusedBorderColor = MaterialTheme.colorScheme.primary
                        ),
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = state.apiToken,
                        onValueChange = onApiTokenChange,
                        label = { Text("API Token (FORGE_API_TOKEN)") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedBorderColor = sem.hairline,
                            focusedBorderColor = MaterialTheme.colorScheme.primary
                        ),
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onClearConnection,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Clear")
                        }
                        Button(
                            onClick = onConnectBackend,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(if (state.connectionStatus == ConnectionStatus.CONNECTED) "Reconnect & Sync" else "Connect & Sync")
                        }
                    }
                    Text(
                        text = "URL & token saved encrypted on device (Keystore + DataStore)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, sem.hairline, RoundedCornerShape(16.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Execution Runner", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                        Text(state.runner.host, fontFamily = FontFamily.Monospace, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    StatusPill(
                        text = "${state.latencyMs} ms",
                        textColor = sem.success,
                        backgroundColor = sem.successContainer
                    )
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExecutionRunner.entries.forEach { runner ->
                        val selected = state.runner == runner
                        if (selected) {
                            Button(
                                onClick = { onSelectRunner(runner) },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(runner.displayLabel, maxLines = 1)
                            }
                        } else {
                            OutlinedButton(
                                onClick = { onSelectRunner(runner) },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(runner.displayLabel, maxLines = 1)
                            }
                        }
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onClearRunner,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Clear")
                    }
                    OutlinedButton(
                        onClick = onPingRunner,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.Bolt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Test Ping")
                    }
                }
            }
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, sem.hairline, RoundedCornerShape(16.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                    Text("Security & Approval Policies", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                }

                state.policies.forEachIndexed { index, policy ->
                    if (index > 0) HorizontalDivider(color = sem.hairline)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            Text(policy.label, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                            Text(policy.description, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = policy.enabled,
                            onCheckedChange = { onTogglePolicy(policy.id) }
                        )
                    }
                }
            }
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, sem.hairline, RoundedCornerShape(16.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Model Routing", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                RoutingRow("Active provider", state.runner.provider, monospace = false)
                RoutingRow("Coding agent", if (state.runner == ExecutionRunner.VPS) "gpt-5-codex" else "qwen3-coder:32b")
                RoutingRow("Security reviewer", if (state.runner == ExecutionRunner.VPS) "claude-sonnet-4" else "deepseek-r1:14b")
                RoutingRow("Sandbox container", state.runner.dockerSandbox)
                RoutingRow("Disk utilization", state.runner.diskUsage, monospace = false)
            }
        }

        item {
            OutlinedButton(
                onClick = onResetDemo,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Reset Demo State")
            }
        }
    }
}

@Composable
private fun RoutingRow(label: String, value: String, monospace: Boolean = true) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            text = value,
            fontFamily = if (monospace) FontFamily.Monospace else FontFamily.SansSerif,
            fontSize = 11.5.sp,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Medium
        )
    }
}
