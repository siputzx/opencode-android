package ai.opencode.feature.settings

import ai.opencode.server.model.OpenCodeProject
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/** The project a workspace page reads: null is the server's own default location. */
@Composable
internal fun WorkspaceProjectPicker(
    projects: List<OpenCodeProject>,
    directory: String?,
    onSelect: (String?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selected = projects.firstOrNull { it.directory == directory }
    Box {
        SettingsButtonRow(
            "Project · ${selected?.name ?: (directory ?: "Server default")}",
            onClick = { expanded = true },
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text("Server default") },
                onClick = {
                    expanded = false
                    onSelect(null)
                },
            )
            projects.forEach { project ->
                DropdownMenuItem(
                    text = { Text(if (project.isGit) "${project.name} · git" else project.name, maxLines = 1) },
                    onClick = {
                        expanded = false
                        onSelect(project.directory)
                    },
                )
            }
        }
    }
}
