package ai.opencode.feature.settings

import ai.opencode.core.dependencies.dependency
import ai.opencode.core.store.observe
import ai.opencode.core.ui.OpenCodeContentUnavailable
import ai.opencode.core.ui.OpenCodeTextStyles
import ai.opencode.core.ui.OpenCodeTheme
import ai.opencode.core.ui.SFSymbol
import ai.opencode.server.live.OpenCodeWorkspaceClient
import ai.opencode.server.model.OpenCodeFileChange
import ai.opencode.server.model.OpenCodeFileChangeStatus
import ai.opencode.server.model.OpenCodeVcsInfo
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Settings › Changes: the project's working tree, with a unified diff per file. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChangesSettingsView(store: SettingsStore) {
    val server by store.observe { it.server }
    val current = server
    if (current == null) {
        SettingsPageScaffold(title = "Changes", store = store) {}
        return
    }
    val workspace = remember { dependency(OpenCodeWorkspaceClient) }
    var info by remember(current) { mutableStateOf<OpenCodeVcsInfo?>(null) }
    var changes by remember(current) { mutableStateOf<List<OpenCodeFileChange>>(emptyList()) }
    var loading by remember(current) { mutableStateOf(true) }
    var error by remember(current) { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<OpenCodeFileChange?>(null) }

    LaunchedEffect(current, retry) {
        loading = true
        error = null
        try {
            info = workspace.vcs(current, null)
            changes = workspace.changes(current, null)
        } catch (failure: Exception) {
            error = failure.message ?: "Couldn’t read the working tree."
        } finally {
            loading = false
        }
    }

    SettingsPageScaffold(title = "Changes", store = store) {
        item(key = "repository") {
            SettingsSection(header = "Repository") {
                SettingsValueRow("Branch", info?.branch ?: "…")
                SettingsDivider()
                SettingsValueRow(
                    "Working Tree",
                    when {
                        loading -> "Reading…"
                        changes.isEmpty() -> "Clean"
                        else -> "${changes.size} files · +${changes.sumOf { it.additions }} −${changes.sumOf { it.deletions }}"
                    },
                )
            }
        }
        if (loading) {
            item(key = "loading") {
                Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                }
            }
        }
        error?.let { message ->
            item(key = "error") {
                OpenCodeContentUnavailable(
                    symbol = SFSymbol.ExclamationmarkTriangle,
                    title = "Couldn’t Read Changes",
                    description = message,
                    action = "Try Again",
                    onAction = { retry++ },
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                )
            }
        }
        if (!loading && error == null && changes.isEmpty()) {
            item(key = "clean") {
                OpenCodeContentUnavailable(
                    symbol = SFSymbol.CheckmarkCircle,
                    title = "No Changes",
                    description = "The working tree is clean.",
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                )
            }
        }
        if (changes.isNotEmpty()) {
            item(key = "files") {
                SettingsSection(header = "Changed Files") {
                    changes.forEachIndexed { index, change ->
                        SettingsRow(
                            title = change.file,
                            symbol = null,
                            value = "${change.status.label()} · +${change.additions} −${change.deletions}",
                            onClick = { selected = change },
                        )
                        if (index != changes.lastIndex) SettingsDivider()
                    }
                }
            }
        }
    }

    selected?.let { change ->
        ModalBottomSheet(
            onDismissRequest = { selected = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
                Text(change.file, style = SettingsText.title, color = OpenCodeTheme.colors.text)
                Text(
                    "${change.status.label()} · +${change.additions} −${change.deletions}${if (change.more) " · truncated" else ""}",
                    style = OpenCodeTextStyles.footnote,
                    color = OpenCodeTheme.colors.secondaryText,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    val patch = change.patch.orEmpty()
                    if (patch.isEmpty()) {
                        Text("No diff available.", style = OpenCodeTextStyles.footnote, color = OpenCodeTheme.colors.secondaryText)
                    } else {
                        patch.lineSequence().take(4_000).forEach { line ->
                            Text(
                                line.ifEmpty { " " },
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                lineHeight = 15.sp,
                                color = when {
                                    line.startsWith("+++") || line.startsWith("---") -> OpenCodeTheme.colors.secondaryText
                                    line.startsWith("+") -> SettingsTint.Green.color()
                                    line.startsWith("-") -> SettingsTint.Red.color()
                                    line.startsWith("@@") -> SettingsTint.Teal.color()
                                    else -> OpenCodeTheme.colors.text
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun OpenCodeFileChangeStatus.label(): String = when (this) {
    OpenCodeFileChangeStatus.Added -> "Added"
    OpenCodeFileChangeStatus.Deleted -> "Deleted"
    OpenCodeFileChangeStatus.Modified -> "Modified"
}
