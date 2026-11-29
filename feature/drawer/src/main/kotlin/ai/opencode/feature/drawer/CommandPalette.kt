package ai.opencode.feature.drawer

import ai.opencode.core.ui.OpenCodeIcon
import ai.opencode.core.ui.OpenCodeTextStyles
import ai.opencode.core.ui.OpenCodeTextField
import ai.opencode.core.ui.OpenCodeTheme
import ai.opencode.core.ui.SFSymbol
import ai.opencode.feature.settings.SettingsPage
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private data class PaletteCommand(
    val title: String,
    val detail: String,
    val symbol: SFSymbol,
    val run: () -> Unit,
)

/** The drawer's ⌘ button: one searchable list of the app's main destinations. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeCommandPalette(
    onDismiss: () -> Unit,
    onNewSession: () -> Unit,
    onSettingsRoot: () -> Unit,
    onPage: (SettingsPage) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val commands = listOf(
        PaletteCommand("New Session", "Start a new conversation", SFSymbol.SquareAndPencil) { onNewSession() },
        PaletteCommand("Settings", "Appearance, sessions, notifications", SFSymbol.GearshapeFill) { onSettingsRoot() },
        PaletteCommand("Changes", "Git status and diffs", SFSymbol.ArrowTriangleBranch) { onPage(SettingsPage.Changes) },
        PaletteCommand("Files", "Browse the project tree", SFSymbol.Folder) { onPage(SettingsPage.Files) },
        PaletteCommand("Automations", "Scheduled prompts on the server", SFSymbol.ClockArrowCirclepath) { onPage(SettingsPage.Automations) },
        PaletteCommand("Terminal", "A shell on the server", SFSymbol.Terminal) { onPage(SettingsPage.Terminal) },
        PaletteCommand("Usage", "Sessions, tokens, cost and limits", SFSymbol.WaveformPathEcg) { onPage(SettingsPage.Usage) },
        PaletteCommand("Extensions", "MCP, accounts, skills and plugins", SFSymbol.SquareStack) { onPage(SettingsPage.ServerDetails) },
        PaletteCommand("Server", "Connection, address and diagnostics", SFSymbol.AntennaRadiowavesLeftAndRight) { onPage(SettingsPage.Server) },
        PaletteCommand("Sessions", "Transcript and composer preferences", SFSymbol.BubbleLeftFill) { onPage(SettingsPage.Sessions) },
        PaletteCommand("Models", "Choose the models shown", SFSymbol.Cpu) { onPage(SettingsPage.Models) },
        PaletteCommand("Appearance", "Theme, text and layout", SFSymbol.PaintpaletteFill) { onPage(SettingsPage.Appearance) },
        PaletteCommand("Notifications", "When the app tells you a run finished", SFSymbol.BellBadgeFill) { onPage(SettingsPage.Notifications) },
        PaletteCommand("What’s New", "What changed in this build", SFSymbol.Sparkles) { onPage(SettingsPage.WhatsNew) },
    )
    val needle = query.trim()
    val filtered = if (needle.isEmpty()) commands else commands.filter {
        it.title.contains(needle, ignoreCase = true) || it.detail.contains(needle, ignoreCase = true)
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("Command Palette", style = OpenCodeTextStyles.title2, color = OpenCodeTheme.colors.text)
            OpenCodeTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = "Search commands",
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            )
            Column(Modifier.fillMaxWidth().heightIn(max = 430.dp).verticalScroll(rememberScrollState())) {
                filtered.forEach { command ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                onDismiss()
                                command.run()
                            }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        OpenCodeIcon(command.symbol, contentDescription = null, size = 22.dp, tint = OpenCodeTheme.colors.secondaryText)
                        Column(Modifier.weight(1f)) {
                            Text(command.title, style = OpenCodeTextStyles.body, color = OpenCodeTheme.colors.text)
                            Text(command.detail, style = OpenCodeTextStyles.footnote, color = OpenCodeTheme.colors.secondaryText)
                        }
                    }
                }
                if (filtered.isEmpty()) {
                    Text(
                        "No commands match “$needle”.",
                        style = OpenCodeTextStyles.footnote,
                        color = OpenCodeTheme.colors.secondaryText,
                        modifier = Modifier.padding(vertical = 16.dp),
                    )
                }
            }
        }
    }
}
