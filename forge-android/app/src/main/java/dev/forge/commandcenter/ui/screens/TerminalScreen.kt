package dev.forge.commandcenter.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.forge.commandcenter.data.ForgeUiState
import dev.forge.commandcenter.data.TerminalHost
import dev.forge.commandcenter.data.TerminalLineKind
import dev.forge.commandcenter.ui.theme.LocalForgeColors

@Composable
fun TerminalScreen(
    state: ForgeUiState,
    biometricPolicyEnabled: Boolean = true,
    onSelectHost: (TerminalHost) -> Unit,
    onRunCommand: (String) -> Unit,
    onConfirmGuard: () -> Unit,
    onCancelGuard: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sem = LocalForgeColors.current
    var draft by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    val hostName = when (state.terminalHost) {
        TerminalHost.SANDBOX -> state.runner.dockerSandbox
        TerminalHost.VPS -> "ubuntu-lon-02"
        TerminalHost.LOCAL -> "workstation.local"
    }

    LaunchedEffect(state.terminalLines.size) {
        if (state.terminalLines.isNotEmpty()) {
            listState.animateScrollToItem(state.terminalLines.size)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Host selector strip
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            TerminalHost.entries.forEach { host ->
                val selected = state.terminalHost == host
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            else MaterialTheme.colorScheme.surface
                        )
                        .border(
                            1.dp,
                            if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else sem.hairline,
                            RoundedCornerShape(10.dp)
                        )
                        .clickable { onSelectHost(host) }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = host.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Resource strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, sem.hairline, RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("CPU ${state.runner.cpuUsage}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("RAM ${state.runner.ramUsage}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("${state.latencyMs} ms", style = MaterialTheme.typography.bodySmall, color = sem.success, fontWeight = FontWeight.Medium)
        }

        // Terminal Output Buffer
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, sem.hairline, RoundedCornerShape(16.dp)),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            item {
                Text(
                    text = "forge@$hostName: ~/${state.activeProject.name}",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            items(state.terminalLines) { line ->
                val (prefix, color, style) = when (line.kind) {
                    TerminalLineKind.COMMAND -> Triple("$ ", MaterialTheme.colorScheme.primary, FontStyle.Normal)
                    TerminalLineKind.SUCCESS -> Triple("", sem.success, FontStyle.Normal)
                    TerminalLineKind.WARNING -> Triple("", sem.warning, FontStyle.Normal)
                    TerminalLineKind.ERROR -> Triple("", sem.danger, FontStyle.Normal)
                    TerminalLineKind.META -> Triple("", MaterialTheme.colorScheme.onSurfaceVariant, FontStyle.Italic)
                    TerminalLineKind.OUTPUT -> Triple("", MaterialTheme.colorScheme.onSurface, FontStyle.Normal)
                }
                Text(
                    text = "$prefix${line.text}",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    fontStyle = style,
                    fontWeight = if (line.kind == TerminalLineKind.COMMAND) FontWeight.SemiBold else FontWeight.Normal,
                    color = color,
                    lineHeight = 17.sp
                )
            }
        }

        // Quick Command Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf("git status", "docker ps", "rspec", "ollama list", "git push --force", "clear").forEach { cmd ->
                val risky = cmd.contains("--force")
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .border(1.dp, if (risky) sem.warning.copy(alpha = 0.45f) else sem.hairline, RoundedCornerShape(8.dp))
                        .clickable { onRunCommand(cmd) }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = cmd,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        color = if (risky) sem.warning else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Command Input
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                placeholder = { Text("Type command (try: help, ls, rm -rf)", fontFamily = FontFamily.Monospace, fontSize = 11.5.sp) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(
                    onSend = {
                        onRunCommand(draft)
                        draft = ""
                    }
                ),
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedBorderColor = sem.hairline,
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                    focusedContainerColor = MaterialTheme.colorScheme.surface
                ),
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = {
                    onRunCommand(draft)
                    draft = ""
                },
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Run")
            }
        }
    }

    state.pendingShellGuard?.let { guardedCmd ->
        SafetyGateSheet(
            command = guardedCmd,
            requiresBiometric = biometricPolicyEnabled,
            onAllow = onConfirmGuard,
            onBlock = onCancelGuard
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SafetyGateSheet(
    command: String,
    requiresBiometric: Boolean,
    onAllow: () -> Unit,
    onBlock: () -> Unit
) {
    val sem = LocalForgeColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onBlock,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Shield, contentDescription = null, tint = sem.warning, modifier = Modifier.size(22.dp))
                Text("Safety Gate Intercepted", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            }
            Text(
                text = "This command can mutate history, drop data, or delete remote state. Confirm execution inside your active tunnel:",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.background)
                    .border(1.dp, sem.warning.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                    .padding(12.dp)
            ) {
                Text("$ $command", fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = sem.warning)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onAllow,
                    colors = ButtonDefaults.buttonColors(containerColor = sem.warning, contentColor = MaterialTheme.colorScheme.background),
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    if (requiresBiometric) {
                        Icon(Icons.Rounded.Fingerprint, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text("Allow Once", fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(
                    onClick = onBlock,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Block")
                }
            }
        }
    }
}
