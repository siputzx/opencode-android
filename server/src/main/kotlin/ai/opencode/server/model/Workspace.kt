package ai.opencode.server.model

/** One changed file in the working tree or a session. */
data class OpenCodeFileChange(
    val file: String,
    val additions: Int = 0,
    val deletions: Int = 0,
    val status: OpenCodeFileChangeStatus = OpenCodeFileChangeStatus.Modified,
    /** The unified diff; null until [ai.opencode.server.live.OpenCodeWorkspaceClient.diff] fills it. */
    val patch: String? = null,
    /** The server cut the patch short. */
    val more: Boolean = false,
)

enum class OpenCodeFileChangeStatus { Added, Deleted, Modified }

/** The repository behind the current project. [branch] is null when it is not a git repository. */
data class OpenCodeVcsInfo(
    val provider: String,
    val branch: String?,
    val defaultBranch: String? = null,
)

/** One row of the project's file tree, always relative to the project root. */
data class OpenCodeFileEntry(val path: String, val isDirectory: Boolean) {
    val name: String get() = path.trimEnd('/').substringAfterLast('/')
}

/** A text file read from the project; [text] is null when the file is binary. */
data class OpenCodeFilePreview(
    val path: String,
    val text: String?,
    val bytes: Int,
    val truncated: Boolean = false,
)

/** A server automation (`/api/experimental/automation`). */
data class OpenCodeAutomation(
    val id: String,
    val name: String,
    val sessionID: String?,
    val directory: String?,
    val triggerType: String,
    val triggerValue: String,
    val actionType: String,
    val actionValue: String,
    val status: String,
    val timezone: String?,
    val nextDueAt: Long?,
    val lastRunAt: Long?,
    val lastOutcome: String?,
    val lastOutput: String?,
    val runCount: Int,
    val expiresAt: Long?,
)

/** A session an automation can run in. */
data class OpenCodeAutomationTarget(val id: String, val title: String, val directory: String?)

/** A live server terminal. */
data class OpenCodeTerminalInfo(
    val id: String,
    val title: String,
    val command: String,
    val cwd: String,
    val status: String,
)

/** What a terminal connection shows. [output] keeps the last [OpenCodeTerminalState.LIMIT] characters. */
data class OpenCodeTerminalState(
    val connected: Boolean = false,
    val output: String = "",
    val exited: Boolean = false,
    val error: String? = null,
) {
    companion object {
        const val LIMIT = 160_000
    }
}
