package ai.opencode.feature.settings

import ai.opencode.core.dependencies.dependency
import ai.opencode.core.store.observe
import ai.opencode.core.ui.OpenCodeContentUnavailable
import ai.opencode.core.ui.OpenCodeTextStyles
import ai.opencode.core.ui.OpenCodeTextField
import ai.opencode.core.ui.OpenCodeTheme
import ai.opencode.core.ui.SFSymbol
import ai.opencode.server.live.OpenCodeWorkspaceClient
import ai.opencode.server.model.OpenCodeFileEntry
import ai.opencode.server.model.OpenCodeFilePreview
import ai.opencode.server.model.OpenCodeProject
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Settings › Files: the project tree, search and a read-only text preview. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilesSettingsView(store: SettingsStore) {
    val server by store.observe { it.server }
    val current = server
    if (current == null) {
        SettingsPageScaffold(title = "Files", store = store) {}
        return
    }
    val workspace = remember { dependency(OpenCodeWorkspaceClient) }
    val scope = rememberCoroutineScope()
    var projects by remember(current) { mutableStateOf<List<OpenCodeProject>>(emptyList()) }
    var directory by rememberSaveable(current.persistenceID) { mutableStateOf<String?>(null) }
    var path by rememberSaveable(current.persistenceID, directory) { mutableStateOf("") }
    var query by rememberSaveable(current.persistenceID, directory) { mutableStateOf("") }
    var entries by remember(current) { mutableStateOf<List<OpenCodeFileEntry>>(emptyList()) }
    var loading by remember(current) { mutableStateOf(true) }
    var error by remember(current) { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var preview by remember { mutableStateOf<OpenCodeFilePreview?>(null) }
    var previewLoading by remember { mutableStateOf(false) }
    var previewError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(current) {
        projects = runCatching { workspace.projects(current) }.getOrDefault(emptyList())
    }
    LaunchedEffect(current, directory, path, query, retry) {
        loading = true
        error = null
        if (query.isNotBlank()) delay(250)
        try {
            entries = if (query.isBlank()) {
                workspace.listDirectory(current, directory, path.ifEmpty { "." })
            } else {
                workspace.findFiles(current, directory, query)
            }
        } catch (failure: Exception) {
            error = failure.message ?: "Couldn’t read this folder."
        } finally {
            loading = false
        }
    }

    SettingsPageScaffold(title = "Files", store = store) {
        item(key = "project") {
            SettingsSection(header = "Project") {
                WorkspaceProjectPicker(projects, directory) {
                    directory = it
                    path = ""
                    query = ""
                }
            }
        }
        item(key = "search") {
            SettingsSection(
                header = "Search",
                footer = { SettingsFooterText(if (path.isEmpty()) "Root" else "/$path") },
            ) {
                OpenCodeTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = "Search files",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
        if (path.isNotEmpty() && query.isBlank()) {
            item(key = "up") {
                SettingsSection {
                    SettingsRow(title = "Up", symbol = null, value = path.substringBeforeLast('/', "").ifEmpty { "Root" }) {
                        path = path.substringBeforeLast('/', "")
                    }
                }
            }
        }
        if (loading) {
            item(key = "loading") {
                Box(Modifier.fillMaxWidth().height(100.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                }
            }
        }
        error?.let { message ->
            item(key = "error") {
                OpenCodeContentUnavailable(
                    symbol = SFSymbol.ExclamationmarkTriangle,
                    title = "Couldn’t Read Files",
                    description = message,
                    action = "Try Again",
                    onAction = { retry++ },
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                )
            }
        }
        if (!loading && error == null && entries.isEmpty()) {
            item(key = "empty") {
                OpenCodeContentUnavailable(
                    symbol = SFSymbol.Folder,
                    title = if (query.isBlank()) "Empty Folder" else "No Matches",
                    description = if (query.isBlank()) "This folder has no files." else "No file matches “$query”.",
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                )
            }
        }
        if (entries.isNotEmpty()) {
            item(key = "entries") {
                SettingsSection(header = if (query.isBlank()) "Files" else "Matches") {
                    entries.forEachIndexed { index, entry ->
                        val prefix = if (path.isEmpty()) "" else path.trimEnd('/') + "/"
                        val label = if (query.isBlank()) entry.path.removePrefix(prefix).ifEmpty { entry.path } else entry.path
                        SettingsRow(
                            title = if (entry.isDirectory) "$label/" else label,
                            symbol = null,
                            value = if (entry.isDirectory) "Folder" else null,
                            onClick = {
                                if (entry.isDirectory) {
                                    path = entry.path
                                    query = ""
                                } else {
                                    previewLoading = true
                                    previewError = null
                                    preview = null
                                    scope.launch {
                                        try {
                                            preview = workspace.readFile(current, directory, entry.path)
                                        } catch (failure: Exception) {
                                            previewError = failure.message ?: "Couldn’t open this file."
                                        } finally {
                                            previewLoading = false
                                        }
                                    }
                                }
                            },
                        )
                        if (index != entries.lastIndex) SettingsDivider()
                    }
                }
            }
        }
    }

    if (previewLoading || preview != null || previewError != null) {
        ModalBottomSheet(
            onDismissRequest = { preview = null; previewError = null; previewLoading = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
                Text(preview?.path ?: "File", style = SettingsText.title, color = OpenCodeTheme.colors.text)
                when {
                    previewLoading -> Box(Modifier.fillMaxWidth().height(100.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    }
                    previewError != null -> Text(previewError ?: "", style = OpenCodeTextStyles.footnote, color = SettingsTint.Red.color(), modifier = Modifier.padding(top = 8.dp))
                    preview?.text == null -> Text("Binary file · ${preview?.bytes ?: 0} bytes", style = OpenCodeTextStyles.footnote, color = OpenCodeTheme.colors.secondaryText, modifier = Modifier.padding(top = 8.dp))
                    else -> Column(Modifier.fillMaxWidth().padding(top = 8.dp).verticalScroll(rememberScrollState())) {
                        Text(
                            preview?.text.orEmpty(),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            color = OpenCodeTheme.colors.text,
                        )
                        if (preview?.truncated == true) {
                            Text("Showing the first 512 KB.", style = OpenCodeTextStyles.footnote, color = OpenCodeTheme.colors.secondaryText, modifier = Modifier.padding(top = 8.dp))
                        }
                    }
                }
            }
        }
    }
}
