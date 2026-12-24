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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.forge.commandcenter.data.ForgeUiState
import dev.forge.commandcenter.data.FtpConfig
import dev.forge.commandcenter.data.FtpEntry
import dev.forge.commandcenter.data.ShellSubTab
import dev.forge.commandcenter.data.TerminalHost
import dev.forge.commandcenter.data.TerminalLineKind
import dev.forge.commandcenter.ui.theme.LocalForgeColors

@Composable
fun TerminalScreen(
    state: ForgeUiState,
    biometricPolicyEnabled: Boolean = true,
    onSelectSubTab: (ShellSubTab) -> Unit = {},
    onSelectHost: (TerminalHost) -> Unit,
    onRunCommand: (String) -> Unit,
    onConfirmGuard: () -> Unit,
    onCancelGuard: () -> Unit,
    onFtpConfigChange: (FtpConfig) -> Unit = {},
    onFtpConnect: () -> Unit = {},
    onFtpDisconnect: () -> Unit = {},
    onFtpRefresh: () -> Unit = {},
    onFtpGoUp: () -> Unit = {},
    onFtpOpenEntry: (FtpEntry) -> Unit = {},
    onFtpClosePreview: () -> Unit = {},
    onFtpCreateFolder: (String) -> Unit = {},
    onFtpUploadText: (String, String) -> Unit = { _, _ -> },
    onFtpUploadBinary: (String, String) -> Unit = { _, _ -> },
    onFtpDeleteEntry: (String, Boolean) -> Unit = { _, _ -> },
    onFtpRenameEntry: (String, String) -> Unit = { _, _ -> },
    onClearTerminal: () -> Unit = {},
    onClearFtpForm: () -> Unit = {},
    onClearFtpEntries: () -> Unit = {},
    onNotify: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val sem = LocalForgeColors.current

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Segmented Shell Switcher: Terminal | FTP
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, sem.hairline, RoundedCornerShape(14.dp))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            ShellSubTab.entries.forEach { tab ->
                val selected = state.shellSubTab == tab
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
                        .clickable { onSelectSubTab(tab) }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
        }

        if (state.shellSubTab == ShellSubTab.FTP) {
            FtpClientPanel(
                state = state,
                biometricPolicyEnabled = biometricPolicyEnabled,
                onConfigChange = onFtpConfigChange,
                onConnect = onFtpConnect,
                onDisconnect = onFtpDisconnect,
                onRefresh = onFtpRefresh,
                onGoUp = onFtpGoUp,
                onOpenEntry = onFtpOpenEntry,
                onClosePreview = onFtpClosePreview,
                onCreateFolder = onFtpCreateFolder,
                onUploadText = onFtpUploadText,
                onUploadBinary = onFtpUploadBinary,
                onDeleteEntry = onFtpDeleteEntry,
                onRenameEntry = onFtpRenameEntry,
                onClearForm = onClearFtpForm,
                onClearEntries = onClearFtpEntries,
                onNotify = onNotify,
                modifier = Modifier.weight(1f)
            )
            return@Column
        }

        TerminalBody(
            state = state,
            biometricPolicyEnabled = biometricPolicyEnabled,
            onSelectHost = onSelectHost,
            onRunCommand = onRunCommand,
            onConfirmGuard = onConfirmGuard,
            onCancelGuard = onCancelGuard,
            onClear = onClearTerminal,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun TerminalBody(
    state: ForgeUiState,
    biometricPolicyEnabled: Boolean,
    onSelectHost: (TerminalHost) -> Unit,
    onRunCommand: (String) -> Unit,
    onConfirmGuard: () -> Unit,
    onCancelGuard: () -> Unit,
    onClear: () -> Unit = {},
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
            .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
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

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, sem.hairline, RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("CPU ${state.runner.cpuUsage}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("RAM ${state.runner.ramUsage}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("${state.latencyMs} ms", style = MaterialTheme.typography.bodySmall, color = sem.success, fontWeight = FontWeight.Medium)
            Text(
                text = "Clear",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable {
                        draft = ""
                        onClear()
                    }
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }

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

        val systemCommands = listOf(
            QuickCommand("pwd", "pwd"),
            QuickCommand("ls -la", "ls -la"),
            QuickCommand("files", "find . -maxdepth 2"),
            QuickCommand("whoami", "whoami"),
            QuickCommand("uname", "uname -sr"),
            QuickCommand("disk", "df -h /workspaces"),
            QuickCommand("mem", "free -m"),
            QuickCommand("ps", "ps"),
            QuickCommand("date", "date -u"),
            QuickCommand("env", "env"),
            QuickCommand("clear", "clear")
        )
        val devCommands = listOf(
            QuickCommand("git status", "git status"),
            QuickCommand("git log", "git log -n 5 --oneline"),
            QuickCommand("branches", "git branch -a"),
            QuickCommand("diff stat", "git diff --stat"),
            QuickCommand("clone forge", "git clone https://github.com/therealbonz/forge.git"),
            QuickCommand("python3", "python3 --version"),
            QuickCommand("git ver", "git --version"),
            QuickCommand("curl ver", "curl --version | head -n 1"),
            QuickCommand("jq ver", "jq --version"),
            QuickCommand("force push", "git push --force", risky = true),
            QuickCommand("rm -rf", "rm -rf /tmp/test", risky = true)
        )

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            QuickCommandRow(commands = systemCommands, onRunCommand = onRunCommand)
            QuickCommandRow(commands = devCommands, onRunCommand = onRunCommand)
        }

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

private data class QuickCommand(
    val label: String,
    val command: String,
    val risky: Boolean = false
)

@Composable
private fun QuickCommandRow(
    commands: List<QuickCommand>,
    onRunCommand: (String) -> Unit
) {
    val sem = LocalForgeColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        commands.forEach { item ->
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(
                        1.dp,
                        if (item.risky) sem.warning.copy(alpha = 0.45f) else sem.hairline,
                        RoundedCornerShape(8.dp)
                    )
                    .clickable { onRunCommand(item.command) }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text(
                    text = item.label,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.5.sp,
                    color = if (item.risky) sem.warning else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
