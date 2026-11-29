package ai.opencode.feature.settings

import ai.opencode.core.dependencies.dependency
import ai.opencode.core.store.observe
import ai.opencode.core.ui.OpenCodeAlertDialog
import ai.opencode.core.ui.OpenCodeContentUnavailable
import ai.opencode.core.ui.OpenCodeTextStyles
import ai.opencode.core.ui.OpenCodeTextField
import ai.opencode.core.ui.OpenCodeTheme
import ai.opencode.core.ui.SFSymbol
import ai.opencode.server.live.OpenCodeWorkspaceClient
import ai.opencode.server.model.OpenCodeAutomation
import ai.opencode.server.model.OpenCodeAutomationTarget
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Settings › Automations: scheduled prompts the server runs on its own. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutomationsSettingsView(store: SettingsStore) {
    val server by store.observe { it.server }
    val current = server
    if (current == null) {
        SettingsPageScaffold(title = "Automations", store = store) {}
        return
    }
    val workspace = remember { dependency(OpenCodeWorkspaceClient) }
    val scope = rememberCoroutineScope()
    var automations by remember(current) { mutableStateOf<List<OpenCodeAutomation>>(emptyList()) }
    var sessions by remember(current) { mutableStateOf<List<OpenCodeAutomationTarget>>(emptyList()) }
    var loading by remember(current) { mutableStateOf(true) }
    var error by remember(current) { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<OpenCodeAutomation?>(null) }
    var showCreate by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var prompt by remember { mutableStateOf("") }
    var triggerType by remember { mutableStateOf("every") }
    var triggerValue by remember { mutableStateOf("1 day") }
    var targetID by remember { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }
    var createError by remember { mutableStateOf<String?>(null) }
    var targetMenu by remember { mutableStateOf(false) }

    suspend fun reload() {
        loading = true
        error = null
        try {
            automations = workspace.automations(current, null)
        } catch (failure: Exception) {
            error = failure.message ?: "Couldn’t load automations."
        } finally {
            loading = false
        }
    }

    LaunchedEffect(current, retry) {
        reload()
        sessions = runCatching { workspace.sessions(current) }.getOrDefault(emptyList())
    }

    fun openCreate() {
        name = ""
        prompt = ""
        triggerType = "every"
        triggerValue = "1 day"
        targetID = sessions.firstOrNull()?.id
        createError = null
        showCreate = true
    }

    fun setPaused(automation: OpenCodeAutomation, paused: Boolean) {
        if (busy != null) return
        busy = automation.id
        scope.launch {
            try {
                workspace.setAutomationPaused(current, automation.id, paused)
                retry++
            } catch (failure: Exception) {
                error = failure.message ?: "Couldn’t update the automation."
            } finally {
                busy = null
            }
        }
    }

    SettingsPageScaffold(title = "Automations", store = store) {
        item(key = "header") {
            SettingsSection(
                header = "Scheduled Prompts",
                footer = { SettingsFooterText("Automations run on the OpenCode server, even when this phone is away.") },
            ) {
                SettingsButtonRow("New Automation", onClick = { openCreate() }, symbol = SFSymbol.Plus, enabled = sessions.isNotEmpty() && !creating)
                if (sessions.isEmpty()) {
                    SettingsDivider()
                    SettingsValueRow("Target", "No sessions yet")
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
                    title = "Couldn’t Load Automations",
                    description = message,
                    action = "Try Again",
                    onAction = { retry++ },
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                )
            }
        }
        if (!loading && error == null && automations.isEmpty()) {
            item(key = "empty") {
                OpenCodeContentUnavailable(
                    symbol = SFSymbol.ClockArrowCirclepath,
                    title = "No Automations",
                    description = "Schedule a prompt and the server will run it for you.",
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                )
            }
        }
        automations.forEach { automation ->
            item(key = automation.id) {
                SettingsSection(
                    header = automation.name,
                    footer = {
                        SettingsFooterText(
                            buildString {
                                append(automation.status.replaceFirstChar { it.uppercase() })
                                automation.nextDueAt?.let { append(" · next ").append(formatTime(it)) }
                                automation.lastOutcome?.let { append(" · last ").append(it) }
                                append(" · runs ").append(automation.runCount)
                            },
                        )
                    },
                ) {
                    SettingsValueRow("Prompt", automation.actionValue.ifBlank { automation.actionType })
                    SettingsDivider()
                    SettingsValueRow(
                        when (automation.triggerType) {
                            "at" -> "At"
                            "cron" -> "Cron"
                            else -> "Every"
                        },
                        automation.triggerValue.ifBlank { automation.triggerType },
                    )
                    val target = sessions.firstOrNull { it.id == automation.sessionID }
                    if (target != null) {
                        SettingsDivider()
                        SettingsValueRow("Session", target.title)
                    }
                    SettingsDivider()
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(Modifier.weight(1f)) {
                            SettingsButtonRow(
                                title = if (automation.status == "paused") "Resume" else "Pause",
                                onClick = { setPaused(automation, automation.status != "paused") },
                                enabled = busy == null && automation.status != "done",
                            )
                        }
                        Box(Modifier.weight(1f)) {
                            SettingsButtonRow(
                                title = "Delete",
                                onClick = { deleting = automation },
                                destructive = true,
                                enabled = busy == null,
                            )
                        }
                    }
                }
            }
        }
        item(key = "refresh") {
            SettingsSection {
                SettingsButtonRow("Refresh", onClick = { retry++ }, symbol = SFSymbol.ArrowClockwise, enabled = !loading)
            }
        }
    }

    if (showCreate) {
        ModalBottomSheet(
            onDismissRequest = { if (!creating) showCreate = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .imePadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("New Automation", style = SettingsText.title, color = OpenCodeTheme.colors.text)
                OpenCodeTextField(name, { name = it }, label = "Name", singleLine = true, modifier = Modifier.fillMaxWidth())
                OpenCodeTextField(
                    prompt,
                    { prompt = it },
                    label = "Prompt",
                    placeholder = "What should the agent do?",
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Schedule", style = SettingsText.header, color = OpenCodeTheme.colors.secondaryText)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("every" to "Every", "at" to "At", "cron" to "Cron").forEach { (type, label) ->
                        FilterChip(
                            selected = triggerType == type,
                            onClick = {
                                triggerType = type
                                triggerValue = when (type) {
                                    "at" -> "in 1 hour"
                                    "cron" -> "0 9 * * 1-5"
                                    else -> "1 day"
                                }
                            },
                            label = { Text(label) },
                        )
                    }
                }
                OpenCodeTextField(
                    triggerValue,
                    { triggerValue = it },
                    label = if (triggerType == "at") "When" else if (triggerType == "cron") "Cron expression" else "Interval",
                    placeholder = if (triggerType == "at") "in 30 minutes" else if (triggerType == "cron") "0 9 * * 1-5" else "1 hour",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Box {
                    SettingsButtonRow(
                        "Target · ${sessions.firstOrNull { it.id == targetID }?.title ?: "Choose a session"}",
                        onClick = { targetMenu = true },
                    )
                    DropdownMenu(expanded = targetMenu, onDismissRequest = { targetMenu = false }) {
                        sessions.forEach { target ->
                            DropdownMenuItem(
                                text = { Text(target.title, maxLines = 1) },
                                onClick = {
                                    targetID = target.id
                                    targetMenu = false
                                },
                            )
                        }
                    }
                }
                createError?.let { message ->
                    Text(message, style = OpenCodeTextStyles.footnote, color = SettingsTint.Red.color())
                }
                SettingsButtonRow(
                    if (creating) "Creating…" else "Create",
                    onClick = {
                        val target = targetID ?: return@SettingsButtonRow
                        if (name.isBlank() || prompt.isBlank() || triggerValue.isBlank()) return@SettingsButtonRow
                        creating = true
                        createError = null
                        scope.launch {
                            try {
                                workspace.createAutomation(
                                    current,
                                    name.trim(),
                                    prompt.trim(),
                                    target,
                                    triggerType,
                                    triggerValue.trim(),
                                )
                                showCreate = false
                                retry++
                            } catch (failure: Exception) {
                                createError = failure.message ?: "Couldn’t create the automation."
                            } finally {
                                creating = false
                            }
                        }
                    },
                    enabled = !creating && name.isNotBlank() && prompt.isNotBlank() && triggerValue.isNotBlank() && targetID != null,
                )
            }
        }
    }

    deleting?.let { automation ->
        OpenCodeAlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete “${automation.name}”?") },
            text = { Text("The server will stop running this automation.") },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    busy = automation.id
                    scope.launch {
                        try {
                            workspace.deleteAutomation(current, automation.id)
                            retry++
                        } catch (failure: Exception) {
                            error = failure.message ?: "Couldn’t delete the automation."
                        } finally {
                            busy = null
                        }
                    }
                }) { Text("Delete", color = OpenCodeTheme.colors.destructive) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

private fun formatTime(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("MMM d, HH:mm"))
