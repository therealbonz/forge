package dev.forge.commandcenter.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Source
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.forge.commandcenter.data.ExecutionRunner
import dev.forge.commandcenter.data.NavTab
import dev.forge.commandcenter.data.ProjectWorkspace
import dev.forge.commandcenter.ui.theme.LocalForgeColors

@Composable
fun ForgeTopBar(
    project: ProjectWorkspace,
    runner: ExecutionRunner,
    pendingGates: Int,
    onOpenWorkspacePicker: () -> Unit,
    onToggleRunner: () -> Unit,
    onOpenGates: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sem = LocalForgeColors.current
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.statusBarsPadding()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .border(1.dp, sem.hairline, RoundedCornerShape(12.dp))
                        .clickable(onClick = onOpenWorkspacePicker)
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (pendingGates > 0) sem.warning else sem.success)
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = project.name,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Switch workspace",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }

                Spacer(Modifier.width(8.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StatusPill(
                        text = runner.shortLabel,
                        textColor = MaterialTheme.colorScheme.primary,
                        backgroundColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                        showDot = true,
                        onClick = onToggleRunner
                    )
                    if (pendingGates > 0) {
                        StatusPill(
                            text = "$pendingGates gate${if (pendingGates > 1) "s" else ""}",
                            textColor = sem.warning,
                            backgroundColor = sem.warningContainer,
                            onClick = onOpenGates
                        )
                    }
                }
            }
            HorizontalDivider(color = sem.hairline, thickness = 1.dp)
        }
    }
}

@Composable
fun StatusPill(
    text: String,
    textColor: Color,
    backgroundColor: Color,
    modifier: Modifier = Modifier,
    showDot: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    val base = modifier
        .clip(RoundedCornerShape(8.dp))
        .background(backgroundColor)
        .let { if (onClick != null) it.clickable(onClick = onClick) else it }
        .padding(horizontal = 8.dp, vertical = 5.dp)

    Row(modifier = base, verticalAlignment = Alignment.CenterVertically) {
        if (showDot) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(textColor)
            )
            Spacer(Modifier.width(5.dp))
        }
        Text(
            text = text,
            color = textColor,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
fun ForgeBottomBar(
    currentTab: NavTab,
    pendingGates: Int,
    onSelectTab: (NavTab) -> Unit
) {
    val sem = LocalForgeColors.current
    Column {
        HorizontalDivider(color = sem.hairline, thickness = 1.dp)
        NavigationBar(
            containerColor = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp
        ) {
            NavTab.entries.forEach { tab ->
                val selected = currentTab == tab
                val iconVec = when (tab) {
                    NavTab.COMMAND -> Icons.Rounded.ChatBubbleOutline
                    NavTab.AGENTS -> Icons.Rounded.Hub
                    NavTab.REVIEW -> Icons.Rounded.Source
                    NavTab.SHELL -> Icons.Rounded.Terminal
                    NavTab.INFRA -> Icons.Rounded.Dns
                }
                NavigationBarItem(
                    selected = selected,
                    onClick = { onSelectTab(tab) },
                    icon = {
                        if (tab == NavTab.REVIEW && pendingGates > 0) {
                            BadgedBox(
                                badge = {
                                    Badge(
                                        containerColor = sem.warning,
                                        contentColor = MaterialTheme.colorScheme.background
                                    ) {
                                        Text("$pendingGates", fontSize = 10.sp)
                                    }
                                }
                            ) {
                                Icon(iconVec, contentDescription = tab.label)
                            }
                        } else {
                            Icon(iconVec, contentDescription = tab.label)
                        }
                    },
                    label = {
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1
                        )
                    },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.primary,
                        selectedTextColor = MaterialTheme.colorScheme.onSurface,
                        indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspacePickerSheet(
    projects: List<ProjectWorkspace>,
    activeProjectId: String,
    onSelectProject: (String) -> Unit,
    onNewProject: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val sem = LocalForgeColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Switch Workspace",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            projects.forEach { project ->
                val isSelected = project.id == activeProjectId
                val borderColor = if (isSelected) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                } else {
                    sem.hairline
                }
                val bg = if (isSelected) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(bg)
                        .border(1.dp, borderColor, RoundedCornerShape(16.dp))
                        .clickable { onSelectProject(project.id) }
                        .padding(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${project.org}/${project.name}",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = project.stack,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = project.branch,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = project.ciStatus,
                            fontSize = 11.5.sp,
                            color = sem.success,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
            Button(
                onClick = onNewProject,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("New Project from Template")
            }
        }
    }
}
