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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.forge.commandcenter.data.ApprovalGate
import dev.forge.commandcenter.data.ApprovalStatus
import dev.forge.commandcenter.data.ChatLinkAction
import dev.forge.commandcenter.data.ChatMessage
import dev.forge.commandcenter.data.ForgeUiState
import dev.forge.commandcenter.data.PipelineStep
import dev.forge.commandcenter.data.StepStatus
import dev.forge.commandcenter.ui.components.StatusPill
import dev.forge.commandcenter.ui.theme.LocalForgeColors

@Composable
fun CommandScreen(
    state: ForgeUiState,
    onDraftChange: (String) -> Unit,
    onSendCommand: (String, String) -> Unit,
    onSelectRepo: (String?) -> Unit = {},
    onSelectModel: (String?) -> Unit = {},
    onOpenVoice: () -> Unit,
    onLinkClick: (ChatLinkAction) -> Unit,
    onApproveGate: (String) -> Unit,
    onInspectDiff: () -> Unit,
    onClear: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val sem = LocalForgeColors.current
    val listState = rememberLazyListState()
    var repoMenuOpen by remember { mutableStateOf(false) }
    var modelMenuOpen by remember { mutableStateOf(false) }
    val repos = state.activeProject.repos.filter { it.fullName.contains("/") }

    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) {
            listState.animateScrollToItem(state.messages.size)
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.background),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                PipelineCard(
                    branch = state.activeProject.branch,
                    steps = state.pipeline,
                    isStreaming = state.isOrchestrating,
                    hasWaitingGate = state.pendingApprovalCount > 0,
                    onClear = onClear
                )
            }
            if (state.messages.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .border(1.dp, sem.hairline, RoundedCornerShape(14.dp))
                            .padding(20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No messages shown. Send a prompt or reconnect in Infra to sync.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                items(state.messages, key = { it.id }) { msg ->
                    val gate = msg.approvalId?.let { id -> state.approvals.firstOrNull { it.id == id } }
                    MessageBubble(
                        message = msg,
                        linkedGate = gate,
                        onLinkClick = onLinkClick,
                        onApproveGate = onApproveGate,
                        onInspectDiff = onInspectDiff
                    )
                }
            }
        }

        HorizontalDivider(color = sem.hairline)

        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Compact Repo + Model pickers
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .border(1.dp, sem.hairline, RoundedCornerShape(10.dp))
                                .clickable { repoMenuOpen = true }
                                .padding(horizontal = 9.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                                Text(
                                    text = state.selectedCommandRepo?.substringAfter("/") ?: "Auto repo",
                                    fontSize = 11.5.sp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(Icons.Rounded.ExpandMore, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(15.dp))
                        }
                        DropdownMenu(expanded = repoMenuOpen, onDismissRequest = { repoMenuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("Auto / repo in prompt") },
                                onClick = {
                                    repoMenuOpen = false
                                    onSelectRepo(null)
                                }
                            )
                            repos.forEach { repo ->
                                DropdownMenuItem(
                                    text = { Text("${repo.fullName} (${repo.branch})") },
                                    onClick = {
                                        repoMenuOpen = false
                                        onSelectRepo(repo.fullName)
                                    }
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .border(1.dp, sem.hairline, RoundedCornerShape(10.dp))
                                .clickable { modelMenuOpen = true }
                                .padding(horizontal = 9.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Memory, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                                Text(
                                    text = state.selectedModel ?: "Default model",
                                    fontSize = 11.5.sp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(Icons.Rounded.ExpandMore, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(15.dp))
                        }
                        DropdownMenu(expanded = modelMenuOpen, onDismissRequest = { modelMenuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("Server default") },
                                onClick = {
                                    modelMenuOpen = false
                                    onSelectModel(null)
                                }
                            )
                            if (state.availableModels.isEmpty()) {
                                DropdownMenuItem(
                                    text = { Text("Connect & ping runner to load models") },
                                    onClick = { modelMenuOpen = false }
                                )
                            } else {
                                state.availableModels.forEach { model ->
                                    DropdownMenuItem(
                                        text = { Text(model) },
                                        onClick = {
                                            modelMenuOpen = false
                                            onSelectModel(model)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                // Quick task templates + action chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val templates = listOf(
                        Triple("Fix failing test", "Fix the failing test in ", false),
                        Triple("Add README docs", "Update README.md to document ", false),
                        Triple("Explain file", "Explain how ", false),
                        Triple("Run tests", "Run full test suite and check Docker logs", true),
                        Triple("Security audit", "Audit dependencies and recent diffs for secrets/CVEs", true)
                    )
                    templates.forEach { (label, prompt, sendNow) ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .border(1.dp, sem.hairline, RoundedCornerShape(999.dp))
                                .clickable {
                                    if (sendNow) onSendCommand(prompt, "Template")
                                    else onDraftChange(prompt)
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(
                        onClick = onOpenVoice,
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .border(1.dp, sem.hairline, CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Mic,
                            contentDescription = "Voice instruction",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }

                    OutlinedTextField(
                        value = state.draftCommand,
                        onValueChange = onDraftChange,
                        placeholder = {
                            Text(
                                text = "Instruct agents on ${state.runner.shortLabel}…",
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(24.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(
                            onSend = {
                                if (state.draftCommand.isNotBlank()) {
                                    onSendCommand(state.draftCommand, "Typed")
                                }
                            }
                        ),
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedBorderColor = sem.hairline,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedContainerColor = MaterialTheme.colorScheme.background,
                            focusedContainerColor = MaterialTheme.colorScheme.background
                        ),
                        textStyle = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )

                    IconButton(
                        onClick = {
                            if (state.draftCommand.isNotBlank()) {
                                onSendCommand(state.draftCommand, "Typed")
                            }
                        },
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = "Send command",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PipelineCard(
    branch: String,
    steps: List<PipelineStep>,
    isStreaming: Boolean,
    hasWaitingGate: Boolean,
    onClear: () -> Unit = {}
) {
    val sem = LocalForgeColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, sem.hairline, RoundedCornerShape(16.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Active Run · $branch",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = when {
                    isStreaming -> "Streaming…"
                    hasWaitingGate -> "Waiting gate"
                    else -> "Complete"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = "Clear",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onClear)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            steps.forEach { step ->
                val (bg, fg, mark) = when (step.status) {
                    StepStatus.DONE -> Triple(sem.successContainer, sem.success, "✓")
                    StepStatus.RUNNING -> Triple(
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                        MaterialTheme.colorScheme.primary,
                        "●"
                    )
                    StepStatus.WAITING -> Triple(sem.warningContainer, sem.warning, "!")
                    StepStatus.PENDING -> Triple(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant, "○")
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(bg)
                        .padding(vertical = 7.dp, horizontal = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "$mark ${step.label}",
                        color = fg,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun MessageBubble(
    message: ChatMessage,
    linkedGate: ApprovalGate?,
    onLinkClick: (ChatLinkAction) -> Unit,
    onApproveGate: (String) -> Unit,
    onInspectDiff: () -> Unit
) {
    val sem = LocalForgeColors.current
    if (message.isUser) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Column(
                modifier = Modifier
                    .widthIn(max = 310.dp)
                    .clip(RoundedCornerShape(18.dp, 18.dp, 6.dp, 18.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f))
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.30f),
                        RoundedCornerShape(18.dp, 18.dp, 6.dp, 18.dp)
                    )
                    .padding(horizontal = 13.dp, vertical = 10.dp)
            ) {
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.align(Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (message.via == "Voice") {
                        Icon(
                            imageVector = Icons.Rounded.Mic,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                    Text(
                        text = "${message.via ?: "Typed"} · ${message.timestamp}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp, 18.dp, 18.dp, 6.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, sem.hairline, RoundedCornerShape(18.dp, 18.dp, 18.dp, 6.dp))
            .padding(13.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = message.senderLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                message.badge?.let { badge ->
                    StatusPill(
                        text = badge,
                        textColor = if (message.badgePositive) sem.success else sem.warning,
                        backgroundColor = if (message.badgePositive) sem.successContainer else sem.warningContainer
                    )
                }
                Text(
                    text = message.timestamp,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Text(
            text = message.text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )

        if (message.steps.isNotEmpty()) {
            HorizontalDivider(color = sem.hairline)
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                message.steps.forEach { step ->
                    val (bg, fg, symbol) = when (step.status) {
                        StepStatus.DONE -> Triple(sem.successContainer, sem.success, "✓")
                        StepStatus.RUNNING -> Triple(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                            MaterialTheme.colorScheme.primary,
                            "•"
                        )
                        else -> Triple(sem.warningContainer, sem.warning, "!")
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(bg),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(symbol, color = fg, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        Text(
                            text = step.label,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (step.status == StepStatus.DONE) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            fontWeight = if (step.status == StepStatus.DONE) FontWeight.Normal else FontWeight.Medium
                        )
                    }
                }
            }
        }

        val uriHandler = LocalUriHandler.current
        val prUrlFromText = remember(message.text, linkedGate?.prUrl, message.linkAction?.externalUrl) {
            message.linkAction?.externalUrl
                ?: linkedGate?.prUrl
                ?: Regex("""https://github\.com/[a-zA-Z0-9_.-]+/[a-zA-Z0-9_.-]+/pull/\d+""")
                    .find(message.text)?.value
        }

        message.linkAction?.let { link ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .border(1.dp, sem.hairline, RoundedCornerShape(12.dp))
                    .clickable {
                        val ext = link.externalUrl
                        if (!ext.isNullOrBlank()) {
                            runCatching { uriHandler.openUri(ext) }
                        } else {
                            onLinkClick(link)
                        }
                    }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (!link.externalUrl.isNullOrBlank()) Icons.AutoMirrored.Rounded.OpenInNew else Icons.Rounded.Code,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = link.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        } ?: if (!prUrlFromText.isNullOrBlank()) {
            OutlinedButton(
                onClick = { runCatching { uriHandler.openUri(prUrlFromText) } },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Open Pull Request on GitHub")
            }
        } else {
            Unit
        }

        linkedGate?.let { gate ->
            HorizontalDivider(color = sem.hairline)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (gate.status == ApprovalStatus.APPROVED) Icons.Rounded.Check else Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = if (gate.status == ApprovalStatus.APPROVED) sem.success else sem.warning,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = gate.title,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                val (pillBg, pillFg, pillText) = when (gate.status) {
                    ApprovalStatus.PENDING -> Triple(sem.warningContainer, sem.warning, "${gate.risk.label} risk")
                    ApprovalStatus.APPROVED -> Triple(sem.successContainer, sem.success, "Approved")
                    ApprovalStatus.REJECTED -> Triple(sem.dangerContainer, sem.danger, "Rejected")
                }
                StatusPill(text = pillText, textColor = pillFg, backgroundColor = pillBg)
            }

            if (gate.status == ApprovalStatus.PENDING) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { onApproveGate(gate.id) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Approve & Run", style = MaterialTheme.typography.labelMedium)
                    }
                    OutlinedButton(
                        onClick = onInspectDiff,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Inspect Diff", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}
