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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.forge.commandcenter.data.ApprovalGate
import dev.forge.commandcenter.data.ApprovalStatus
import dev.forge.commandcenter.data.DiffFile
import dev.forge.commandcenter.data.DiffLineType
import dev.forge.commandcenter.data.ForgeUiState
import dev.forge.commandcenter.data.RepoInfo
import dev.forge.commandcenter.data.ReviewTab
import dev.forge.commandcenter.data.RiskLevel
import dev.forge.commandcenter.ui.components.StatusPill
import dev.forge.commandcenter.ui.theme.LocalForgeColors

@Composable
fun ReviewScreen(
    state: ForgeUiState,
    biometricPolicyEnabled: Boolean = true,
    onSelectReviewTab: (ReviewTab) -> Unit,
    onResolveApproval: (String, Boolean) -> Unit,
    onReviseApproval: (String, String) -> Unit = { _, _ -> },
    onSelectDiffFile: (String) -> Unit,
    onAddReviewNote: (String) -> Unit,
    onSelectRepo: (String?) -> Unit,
    onClearTab: (ReviewTab) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val sem = LocalForgeColors.current
    var draftNote by remember { mutableStateOf("") }
    var reviseTarget by remember { mutableStateOf<ApprovalGate?>(null) }
    var reviseFeedback by remember { mutableStateOf("") }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Segmented Review Switcher + Clear
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, sem.hairline, RoundedCornerShape(14.dp))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                ReviewTab.entries.forEach { tab ->
                    val selected = state.reviewTab == tab
                    val label = when (tab) {
                        ReviewTab.APPROVALS -> "Gates (${state.pendingApprovalCount})"
                        ReviewTab.CHANGES -> "Diffs (${state.diffFiles.size})"
                        ReviewTab.REPOS -> "Repos"
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
                            .clickable { onSelectReviewTab(tab) }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }
            TextButton(
                onClick = {
                    if (state.reviewTab == ReviewTab.CHANGES) draftNote = ""
                    onClearTab(state.reviewTab)
                },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text("Clear", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when (state.reviewTab) {
                ReviewTab.APPROVALS -> {
                    if (state.approvals.isEmpty()) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(MaterialTheme.colorScheme.surface)
                                    .border(1.dp, sem.hairline, RoundedCornerShape(16.dp))
                                    .padding(20.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "No approval gates shown. Reconnect in Infra to sync.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    } else {
                        items(state.approvals, key = { it.id }) { gate ->
                            ApprovalGateCard(
                                gate = gate,
                                requiresBiometric = biometricPolicyEnabled && gate.risk == RiskLevel.HIGH,
                                onApprove = { onResolveApproval(gate.id, true) },
                                onReject = { onResolveApproval(gate.id, false) },
                                onRevise = {
                                    reviseTarget = gate
                                    reviseFeedback = ""
                                }
                            )
                        }
                    }
                }

                ReviewTab.CHANGES -> {
                    val activeDiff = state.activeDiffFileOrNull
                    if (activeDiff == null) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(MaterialTheme.colorScheme.surface)
                                    .border(1.dp, sem.hairline, RoundedCornerShape(16.dp))
                                    .padding(20.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "No diffs loaded. Run an agent task or sync in Infra.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    } else {
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                state.diffFiles.forEach { file ->
                                    val active = file.id == activeDiff.id
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface)
                                            .border(
                                                1.dp,
                                                if (active) MaterialTheme.colorScheme.primary else sem.hairline,
                                                RoundedCornerShape(10.dp)
                                            )
                                            .clickable { onSelectDiffFile(file.id) }
                                            .padding(horizontal = 10.dp, vertical = 7.dp)
                                    ) {
                                        Text(
                                            text = "${file.id} +${file.additions}",
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }

                        item {
                            DiffViewerCard(file = activeDiff)
                        }

                        if (activeDiff.reviewNotes.isNotEmpty()) {
                            items(activeDiff.reviewNotes) { note ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MaterialTheme.colorScheme.surface)
                                        .border(1.dp, sem.hairline, RoundedCornerShape(12.dp))
                                        .padding(10.dp)
                                ) {
                                    Text(
                                        text = "You: ",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = note,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = draftNote,
                                    onValueChange = { draftNote = it },
                                    placeholder = { Text("Ask Coding Agent to revise…", style = MaterialTheme.typography.bodySmall) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        unfocusedBorderColor = sem.hairline,
                                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                                        unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                                        focusedContainerColor = MaterialTheme.colorScheme.surface
                                    ),
                                    textStyle = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                Button(
                                    onClick = {
                                        onAddReviewNote(draftNote)
                                        draftNote = ""
                                    },
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("Send", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }

                ReviewTab.REPOS -> {
                    val selectedRepo = state.selectedRepo
                    if (selectedRepo != null) {
                        item {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onSelectRepo(null) }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = "Back",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Back to repositories",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        item {
                            RepoDetailCard(repo = selectedRepo)
                        }
                    } else {
                        items(state.activeProject.repos, key = { it.id }) { repo ->
                            RepoSummaryCard(repo = repo, onClick = { onSelectRepo(repo.id) })
                        }
                    }
                }
            }
        }
    }

    reviseTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { reviseTarget = null },
            title = { Text("Revise on Same Branch") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Feedback will be sent back to the Coding Agent on this gate's branch without discarding prior edits.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("Fix failing tests", "Keep diff minimal", "Add unit tests").forEach { hint ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .border(1.dp, sem.hairline, RoundedCornerShape(999.dp))
                                    .clickable { reviseFeedback = hint }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                Text(hint, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    OutlinedTextField(
                        value = reviseFeedback,
                        onValueChange = { reviseFeedback = it },
                        placeholder = { Text("e.g. Shorten README and add curl example") },
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val fb = reviseFeedback.trim()
                        if (fb.isNotEmpty()) {
                            onReviseApproval(target.id, fb)
                            reviseTarget = null
                        }
                    },
                    enabled = reviseFeedback.isNotBlank()
                ) { Text("Send Revision") }
            },
            dismissButton = {
                TextButton(onClick = { reviseTarget = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun ApprovalGateCard(
    gate: ApprovalGate,
    requiresBiometric: Boolean,
    onApprove: () -> Unit,
    onReject: () -> Unit,
    onRevise: () -> Unit = {}
) {
    val sem = LocalForgeColors.current
    val (badgeBg, badgeFg, badgeText) = when (gate.status) {
        ApprovalStatus.APPROVED -> Triple(sem.successContainer, sem.success, "Approved")
        ApprovalStatus.REJECTED -> Triple(sem.dangerContainer, sem.danger, "Rejected")
        ApprovalStatus.PENDING -> when (gate.risk) {
            RiskLevel.LOW -> Triple(sem.successContainer, sem.success, gate.risk.label)
            RiskLevel.MEDIUM -> Triple(sem.warningContainer, sem.warning, gate.risk.label)
            RiskLevel.HIGH -> Triple(sem.dangerContainer, sem.danger, gate.risk.label)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, sem.hairline, RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(gate.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                Text("${gate.agentName} · ${gate.fileCount} files", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(8.dp))
            StatusPill(text = badgeText, textColor = badgeFg, backgroundColor = badgeBg)
        }

        Text(gate.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.background)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Text(
                text = "$ ${gate.commandPreview}",
                fontFamily = FontFamily.Monospace,
                fontSize = 11.5.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        Text("✓ ${gate.checksSummary}", style = MaterialTheme.typography.bodySmall, color = sem.success, fontWeight = FontWeight.Medium)

        val uriHandler = LocalUriHandler.current
        gate.prUrl?.let { prUrl ->
            OutlinedButton(
                onClick = { runCatching { uriHandler.openUri(prUrl) } },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Open PR on GitHub")
            }
        }

        if (gate.status == ApprovalStatus.PENDING) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onApprove, modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) {
                    if (requiresBiometric) {
                        Icon(Icons.Rounded.Fingerprint, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text("Approve")
                }
                if (gate.canRevise) {
                    OutlinedButton(onClick = onRevise, shape = RoundedCornerShape(12.dp)) {
                        Text("Revise")
                    }
                }
                OutlinedButton(onClick = onReject, shape = RoundedCornerShape(12.dp)) {
                    Text("Reject", color = sem.danger)
                }
            }
        }
    }
}

@Composable
private fun DiffViewerCard(file: DiffFile) {
    val sem = LocalForgeColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, sem.hairline, RoundedCornerShape(16.dp))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = file.path,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.5.sp,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("+${file.additions}", color = sem.success, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                Text("-${file.deletions}", color = sem.danger, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        HorizontalDivider(color = sem.hairline)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            file.lines.forEach { line ->
                val bg = when (line.type) {
                    DiffLineType.ADDED -> sem.diffAddBg
                    DiffLineType.REMOVED -> sem.diffDelBg
                    DiffLineType.CONTEXT -> Color.Transparent
                }
                val fg = when (line.type) {
                    DiffLineType.CONTEXT -> MaterialTheme.colorScheme.onSurfaceVariant
                    else -> MaterialTheme.colorScheme.onSurface
                }
                Row(
                    modifier = Modifier
                        .background(bg)
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = line.lineNumber,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                        textAlign = TextAlign.End,
                        modifier = Modifier.width(24.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = line.content,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        color = fg
                    )
                }
            }
        }
    }
}

@Composable
private fun RepoSummaryCard(repo: RepoInfo, onClick: () -> Unit) {
    val sem = LocalForgeColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, sem.hairline, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Folder,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = repo.fullName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = if (repo.ciPassing) "✓ CI" else "CI fail",
                color = if (repo.ciPassing) sem.success else sem.danger,
                style = MaterialTheme.typography.labelMedium
            )
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                text = repo.branch,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = repo.updatedAgo,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun RepoDetailCard(repo: RepoInfo) {
    val sem = LocalForgeColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, sem.hairline, RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(repo.fullName, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            StatusPill(
                text = if (repo.ciPassing) "Passing" else "Failing",
                textColor = if (repo.ciPassing) sem.success else sem.danger,
                backgroundColor = if (repo.ciPassing) sem.successContainer else sem.dangerContainer
            )
        }
        Text("branch: ${repo.branch}", fontFamily = FontFamily.Monospace, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

        HorizontalDivider(color = sem.hairline)
        Text("Files", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
        repo.files.forEach { file ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.Code, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(15.dp))
                    Text(file.path, fontFamily = FontFamily.Monospace, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.width(8.dp))
                Text(file.state, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        HorizontalDivider(color = sem.hairline)
        Text("Recent Commits", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
        repo.commits.forEach { commit ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(commit.message, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                Text("${commit.sha} · ${commit.author} · ${commit.timeAgo}", fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
