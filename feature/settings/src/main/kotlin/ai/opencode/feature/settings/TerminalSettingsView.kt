package ai.opencode.feature.settings

import ai.opencode.core.dependencies.dependency
import ai.opencode.core.store.observe
import ai.opencode.core.ui.OpenCodeTextStyles
import ai.opencode.core.ui.OpenCodeTextField
import ai.opencode.core.ui.OpenCodeTheme
import ai.opencode.core.ui.SFSymbol
import ai.opencode.server.live.OpenCodeTerminalClient
import ai.opencode.server.live.OpenCodeTerminalConnection
import ai.opencode.server.live.OpenCodeWorkspaceClient
import ai.opencode.server.model.OpenCodeProject
import ai.opencode.server.model.OpenCodeTerminalState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Settings › Terminal: a persistent shell on the OpenCode server. */
@Composable
fun TerminalSettingsView(store: SettingsStore) {
    val server by store.observe { it.server }
    val current = server
    if (current == null) {
        SettingsPageScaffold(title = "Terminal", store = store) {}
        return
    }
    val terminal = remember { dependency(OpenCodeTerminalClient) }
    val workspace = remember { dependency(OpenCodeWorkspaceClient) }
    val scope = rememberCoroutineScope()
    var projects by remember(current) { mutableStateOf<List<OpenCodeProject>>(emptyList()) }
    var directory by rememberSaveable(current.persistenceID) { mutableStateOf<String?>(null) }
    var connection by remember(current) { mutableStateOf<OpenCodeTerminalConnection?>(null) }
    var terminalID by remember(current) { mutableStateOf<String?>(null) }
    var terminalDirectory by remember(current) { mutableStateOf<String?>(null) }
    var creating by remember(current) { mutableStateOf(true) }
    var error by remember(current) { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var command by remember { mutableStateOf("") }
    var startedAt by remember(current) { mutableStateOf("") }

    LaunchedEffect(current) {
        projects = runCatching { workspace.projects(current) }.getOrDefault(emptyList())
    }
    LaunchedEffect(current, directory, retry) {
        creating = true
        error = null
        connection?.close()
        connection = null
        val previousID = terminalID
        val previousDirectory = terminalDirectory
        if (previousID != null) runCatching { terminal.close(current, previousDirectory, previousID) }
        try {
            val info = terminal.create(current, directory, "Android terminal")
            terminalID = info.id
            terminalDirectory = directory
            startedAt = info.cwd
            connection = terminal.connect(current, info.id, directory)
        } catch (failure: Exception) {
            error = failure.message ?: "Couldn’t start the terminal."
        } finally {
            creating = false
        }
    }

    val active = connection
    val snapshot = active?.state?.collectAsState()?.value ?: OpenCodeTerminalState()
    val clean = remember(snapshot.output) { stripTerminalANSI(snapshot.output) }
    val scroll = rememberScrollState()
    LaunchedEffect(clean) {
        if (scroll.maxValue > 0) scroll.animateScrollTo(scroll.maxValue)
    }

    DisposableEffect(current, active) {
        onDispose { active?.close() }
    }
    DisposableEffect(current) {
        onDispose {
            val id = terminalID ?: return@onDispose
            val location = terminalDirectory
            CoroutineScope(Dispatchers.IO).launch { runCatching { terminal.close(current, location, id) } }
        }
    }

    fun send(text: String) {
        active?.send(text)
    }

    fun submit() {
        send(command + "\r")
        command = ""
    }

    SettingsPageScaffold(
        title = "Terminal",
        store = store,
        bottomBar = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .padding(top = 6.dp, bottom = 10.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                OpenCodeTextField(
                    value = command,
                    onValueChange = { command = it },
                    placeholder = "Type a command",
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { submit() }),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TerminalKey("Send", enabled = snapshot.connected) { submit() }
                    TerminalKey("Tab", enabled = snapshot.connected) { send("\t") }
                    TerminalKey("Ctrl+C", enabled = snapshot.connected) { send("\u0003") }
                    TerminalKey("Clear", enabled = snapshot.connected) { send("clear\r") }
                }
            }
        },
    ) {
        item(key = "project") {
            SettingsSection(header = "Project") {
                WorkspaceProjectPicker(projects, directory) { directory = it }
            }
        }
        item(key = "status") {
            SettingsSection(header = "Shell", footer = { SettingsFooterText(if (startedAt.isBlank()) "The server’s default folder" else startedAt) }) {
                SettingsValueRow(
                    "Status",
                    when {
                        creating -> "Starting…"
                        error != null -> "Failed"
                        snapshot.exited -> "Exited"
                        snapshot.connected -> "Connected"
                        else -> "Connecting…"
                    },
                )
                SettingsDivider()
                SettingsValueRow("Keys", "Ctrl+C, Tab, clear · Enter sends")
                SettingsDivider()
                SettingsButtonRow("Restart Shell", onClick = { retry++ }, enabled = !creating)
            }
        }
        item(key = "terminal") {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .height(400.dp)
                    .verticalScroll(scroll),
            ) {
                when {
                    creating -> Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    }
                    error != null -> Text(error ?: "", style = OpenCodeTextStyles.footnote, color = SettingsTint.Red.color())
                    clean.isEmpty() -> Text("Connected. Type a command below.", style = OpenCodeTextStyles.footnote, color = OpenCodeTheme.colors.secondaryText)
                    else -> Text(
                        clean,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        color = OpenCodeTheme.colors.text,
                    )
                }
            }
        }
        snapshot.error?.let { message ->
            item(key = "connection-error") {
                SettingsSection(header = "Connection") {
                    SettingsValueRow("Last Error", message)
                }
            }
        }
    }
}

@Composable
private fun TerminalKey(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled) {
        Text(label, style = OpenCodeTextStyles.footnote)
    }
}

private val TERMINAL_ANSI = Regex("\u001B\\[[0-?]*[ -/]*[@-~]|\u001B\\][^\u0007]*\u0007|\u001B[()][A-Za-z0-9]|\u001B[=>]")
private val CURSOR_FRAME = Regex("\\{\"cursor\":\\d+\\}")

private fun stripTerminalANSI(text: String): String = text
    .replace(TERMINAL_ANSI, "")
    .replace(CURSOR_FRAME, "")
    .replace("\r", "")
    .filter { it == '\n' || it == '\t' || it.code >= 32 }
