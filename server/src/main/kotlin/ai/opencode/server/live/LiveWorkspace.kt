package ai.opencode.server.live

import ai.opencode.core.dependencies.DependencyKey
import ai.opencode.server.OpenCodeClientError
import ai.opencode.server.OpenCodeServer
import ai.opencode.server.OpenCodeTransport
import ai.opencode.server.model.OpenCodeAutomation
import ai.opencode.server.model.OpenCodeAutomationTarget
import ai.opencode.server.model.OpenCodeFileChange
import ai.opencode.server.model.OpenCodeFileChangeStatus
import ai.opencode.server.model.OpenCodeFileEntry
import ai.opencode.server.model.OpenCodeFilePreview
import ai.opencode.server.model.OpenCodeProject
import ai.opencode.server.model.OpenCodeTerminalInfo
import ai.opencode.server.model.OpenCodeTerminalState
import ai.opencode.server.model.OpenCodeVcsInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.seconds

@Serializable
private data class VcsPayload(val data: Vcs) {
    @Serializable
    data class Vcs(val provider: String = "git", val branch: Branch? = null)

    @Serializable
    data class Branch(val current: String? = null, val default: String? = null)
}

@Serializable
private data class ChangesPayload(val data: List<WorkspaceFilePayload> = emptyList())

@Serializable
private data class WorkspaceFilePayload(
    val file: String,
    val additions: Int = 0,
    val deletions: Int = 0,
    val status: String = "modified",
    val patch: String? = null,
    val more: Boolean = false,
)

@Serializable
private data class FsListPayload(val data: List<EntryPayload> = emptyList())

@Serializable
private data class EntryPayload(val path: String, val type: String = "file")

@Serializable
private data class AutomationsPayload(val data: List<AutomationPayload> = emptyList())

@Serializable
private data class AutomationPayload(
    val id: String,
    val name: String,
    val sessionID: String? = null,
    val directory: String? = null,
    val trigger: JsonObject? = null,
    val tz: String? = null,
    val action: JsonObject? = null,
    val status: String = "active",
    val nextDueAt: Double? = null,
    val runCount: Int = 0,
    val lastRunAt: Double? = null,
    val lastOutcome: String? = null,
    val lastOutput: String? = null,
    val expires: Double? = null,
)

@Serializable
private data class WorkspaceProjectPayload(
    val id: String? = null,
    val canonical: String,
    val name: String? = null,
    val vcs: JsonElement? = null,
)

@Serializable
private data class WorkspaceSessionsPayload(val data: List<WorkspaceSessionPayload> = emptyList())

@Serializable
private data class WorkspaceSessionPayload(val id: String, val title: String? = null, val location: Location? = null) {
    @Serializable
    data class Location(val directory: String? = null)
}

@Serializable
private data class CreateAutomationBody(
    val name: String,
    val sessionID: String,
    val trigger: JsonObject,
    val action: JsonObject,
)

@Serializable
private data class PtyPayload(val data: Pty)

@Serializable
private data class Pty(
    val id: String,
    val title: String = "",
    val command: String = "",
    val cwd: String = "",
    val status: String = "running",
)

private fun String.normalizedPath(): String = trim().trimStart('/').ifEmpty { "." }

private fun WorkspaceFilePayload.change() = OpenCodeFileChange(
    file = file,
    additions = additions,
    deletions = deletions,
    status = when (status) {
        "added" -> OpenCodeFileChangeStatus.Added
        "deleted" -> OpenCodeFileChangeStatus.Deleted
        else -> OpenCodeFileChangeStatus.Modified
    },
    patch = patch,
    more = more,
)

private fun EntryPayload.entry() = OpenCodeFileEntry(path.trimEnd('/'), type == "directory")

private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

private fun AutomationPayload.model() = OpenCodeAutomation(
    id = id,
    name = name,
    sessionID = sessionID,
    directory = directory,
    triggerType = trigger?.text("type").orEmpty().ifEmpty { "every" },
    triggerValue = trigger?.let { it.text("every") ?: it.text("cron") ?: it.text("at") ?: it.text("event") }.orEmpty(),
    actionType = action?.text("type").orEmpty().ifEmpty { "prompt" },
    actionValue = action?.let { it.text("prompt") ?: it.text("command") ?: it.text("code") ?: it.text("event") }.orEmpty(),
    status = status,
    timezone = tz,
    nextDueAt = nextDueAt?.toLong(),
    lastRunAt = lastRunAt?.toLong(),
    lastOutcome = lastOutcome,
    lastOutput = lastOutput,
    runCount = runCount,
    expiresAt = expires?.toLong(),
)

/** Git, files and automations for the project the server is pointed at. */
interface OpenCodeWorkspaceClient {
    suspend fun projects(server: OpenCodeServer): List<OpenCodeProject>
    suspend fun vcs(server: OpenCodeServer, directory: String?): OpenCodeVcsInfo
    suspend fun changes(server: OpenCodeServer, directory: String?): List<OpenCodeFileChange>
    suspend fun listDirectory(server: OpenCodeServer, directory: String?, path: String): List<OpenCodeFileEntry>
    suspend fun findFiles(server: OpenCodeServer, directory: String?, query: String): List<OpenCodeFileEntry>
    suspend fun readFile(server: OpenCodeServer, directory: String?, path: String): OpenCodeFilePreview
    suspend fun automations(server: OpenCodeServer, directory: String?): List<OpenCodeAutomation>
    suspend fun sessions(server: OpenCodeServer, limit: Int = 30): List<OpenCodeAutomationTarget>
    suspend fun createAutomation(
        server: OpenCodeServer,
        name: String,
        prompt: String,
        sessionID: String,
        triggerType: String,
        triggerValue: String,
    ): OpenCodeAutomation
    suspend fun setAutomationPaused(server: OpenCodeServer, id: String, paused: Boolean)
    suspend fun deleteAutomation(server: OpenCodeServer, id: String)

    companion object Key : DependencyKey<OpenCodeWorkspaceClient> {
        override val liveValue: OpenCodeWorkspaceClient = LiveOpenCodeWorkspaceClient
        override val testValue: OpenCodeWorkspaceClient = object : OpenCodeWorkspaceClient {
            override suspend fun projects(server: OpenCodeServer) = emptyList<OpenCodeProject>()
            override suspend fun vcs(server: OpenCodeServer, directory: String?) = OpenCodeVcsInfo("git", "main")
            override suspend fun changes(server: OpenCodeServer, directory: String?) = emptyList<OpenCodeFileChange>()
            override suspend fun listDirectory(server: OpenCodeServer, directory: String?, path: String) = emptyList<OpenCodeFileEntry>()
            override suspend fun findFiles(server: OpenCodeServer, directory: String?, query: String) = emptyList<OpenCodeFileEntry>()
            override suspend fun readFile(server: OpenCodeServer, directory: String?, path: String) = OpenCodeFilePreview(path, "", 0)
            override suspend fun automations(server: OpenCodeServer, directory: String?) = emptyList<OpenCodeAutomation>()
            override suspend fun sessions(server: OpenCodeServer, limit: Int) = emptyList<OpenCodeAutomationTarget>()
            override suspend fun createAutomation(
                server: OpenCodeServer,
                name: String,
                prompt: String,
                sessionID: String,
                triggerType: String,
                triggerValue: String,
            ) = throw OpenCodeClientError("Automations are unavailable.")
            override suspend fun setAutomationPaused(server: OpenCodeServer, id: String, paused: Boolean) = Unit
            override suspend fun deleteAutomation(server: OpenCodeServer, id: String) = Unit
        }
    }
}

private object LiveOpenCodeWorkspaceClient : OpenCodeWorkspaceClient {
    override suspend fun projects(server: OpenCodeServer): List<OpenCodeProject> {
        val payload = request<List<WorkspaceProjectPayload>>("/api/project", server = server)
        return payload.map {
            OpenCodeProject(
                id = it.id ?: it.canonical,
                name = it.name?.takeIf { name -> name.isNotBlank() } ?: it.canonical.substringAfterLast('/').ifBlank { it.canonical },
                directory = it.canonical,
                isGit = it.vcs != null,
            )
        }
    }

    override suspend fun vcs(server: OpenCodeServer, directory: String?): OpenCodeVcsInfo {
        val payload = request<VcsPayload>("/api/vcs", locationQuery(directory), server = server)
        return OpenCodeVcsInfo(payload.data.provider, payload.data.branch?.current, payload.data.branch?.default)
    }

    override suspend fun changes(server: OpenCodeServer, directory: String?): List<OpenCodeFileChange> {
        val payload = request<ChangesPayload>(
            "/api/vcs/diff",
            locationQuery(directory) + listOf("mode" to "working", "untracked" to "files"),
            timeout = 20.seconds,
            server = server,
        )
        return payload.data.map { it.change() }
    }

    override suspend fun listDirectory(server: OpenCodeServer, directory: String?, path: String): List<OpenCodeFileEntry> {
        val payload = request<FsListPayload>(
            "/api/fs/list",
            locationQuery(directory) + listOf("path" to path.normalizedPath()),
            server = server,
        )
        return payload.data.map { it.entry() }
    }

    override suspend fun findFiles(server: OpenCodeServer, directory: String?, query: String): List<OpenCodeFileEntry> {
        val payload = request<FsListPayload>(
            "/api/fs/find",
            locationQuery(directory) + listOf("query" to query),
            server = server,
        )
        return payload.data.map { it.entry() }
    }

    override suspend fun readFile(server: OpenCodeServer, directory: String?, path: String): OpenCodeFilePreview {
        val response = perform(
            "/api/fs/read/${path.trimStart('/')}",
            locationQuery(directory),
            timeout = 20.seconds,
            server = server,
        )
        val bytes = response.data
        val binary = bytes.take(8_192).any { it.toInt() == 0 }
        val limit = 512 * 1024
        val text = if (binary) null else bytes.toString(Charsets.UTF_8)
        return OpenCodeFilePreview(
            path = path,
            text = text?.take(limit),
            bytes = bytes.size,
            truncated = bytes.size > limit,
        )
    }

    override suspend fun automations(server: OpenCodeServer, directory: String?): List<OpenCodeAutomation> {
        val payload = request<AutomationsPayload>(
            "/api/experimental/automation",
            directory?.let { listOf("directory" to it) }.orEmpty(),
            server = server,
        )
        return payload.data.map { it.model() }
    }

    override suspend fun sessions(server: OpenCodeServer, limit: Int): List<OpenCodeAutomationTarget> {
        val payload = request<WorkspaceSessionsPayload>("/api/session", listOf("limit" to limit.toString()), server = server)
        return payload.data.map { OpenCodeAutomationTarget(it.id, it.title ?: "Untitled", it.location?.directory) }
    }

    override suspend fun createAutomation(
        server: OpenCodeServer,
        name: String,
        prompt: String,
        sessionID: String,
        triggerType: String,
        triggerValue: String,
    ): OpenCodeAutomation {
        val trigger = buildJsonObject {
            put("type", triggerType)
            put(if (triggerType == "at") "at" else if (triggerType == "cron") "cron" else "every", triggerValue)
        }
        val action = buildJsonObject {
            put("type", "prompt")
            put("prompt", prompt)
        }
        val body = CreateAutomationBody(name, sessionID, trigger, action)
        val payload = request<AutomationResult>(
            "/api/experimental/automation",
            method = "POST",
            body = encodedBody(body),
            timeout = 20.seconds,
            server = server,
        )
        return payload.data.model()
    }

    override suspend fun setAutomationPaused(server: OpenCodeServer, id: String, paused: Boolean) {
        perform(
            "/api/experimental/automation/$id/${if (paused) "pause" else "resume"}",
            method = "POST",
            timeout = 20.seconds,
            server = server,
        )
    }

    override suspend fun deleteAutomation(server: OpenCodeServer, id: String) {
        perform("/api/experimental/automation/$id", method = "DELETE", server = server)
    }
}

@Serializable
private data class AutomationResult(val data: AutomationPayload)

/** A running server terminal, driven over `/api/pty/{id}/connect`. */
interface OpenCodeTerminalClient {
    suspend fun create(server: OpenCodeServer, directory: String?, title: String): OpenCodeTerminalInfo
    suspend fun close(server: OpenCodeServer, directory: String?, id: String)
    fun connect(server: OpenCodeServer, id: String, directory: String?): OpenCodeTerminalConnection

    companion object Key : DependencyKey<OpenCodeTerminalClient> {
        override val liveValue: OpenCodeTerminalClient = LiveOpenCodeTerminalClient
        override val testValue: OpenCodeTerminalClient = object : OpenCodeTerminalClient {
            override suspend fun create(server: OpenCodeServer, directory: String?, title: String) = OpenCodeTerminalInfo("pty_test", title, "/bin/bash", "", "running")
            override suspend fun close(server: OpenCodeServer, directory: String?, id: String) = Unit
            override fun connect(server: OpenCodeServer, id: String, directory: String?) = object : OpenCodeTerminalConnection {
                private val mutable = MutableStateFlow(OpenCodeTerminalState())
                override val state: StateFlow<OpenCodeTerminalState> = mutable.asStateFlow()
                override fun send(text: String): Boolean = true
                override fun close() = Unit
            }
        }
    }
}

interface OpenCodeTerminalConnection {
    val state: StateFlow<OpenCodeTerminalState>
    fun send(text: String): Boolean
    fun close()
}

private object LiveOpenCodeTerminalClient : OpenCodeTerminalClient {
    override suspend fun create(server: OpenCodeServer, directory: String?, title: String): OpenCodeTerminalInfo {
        val payload = request<PtyPayload>(
            "/api/pty",
            locationQuery(directory),
            method = "POST",
            body = encodedBody(PtyCreateBody(command = "/bin/bash", title = title)),
            timeout = 20.seconds,
            server = server,
        )
        return OpenCodeTerminalInfo(payload.data.id, payload.data.title, payload.data.command, payload.data.cwd, payload.data.status)
    }

    override suspend fun close(server: OpenCodeServer, directory: String?, id: String) {
        perform("/api/pty/$id", locationQuery(directory), method = "DELETE", server = server)
    }

    override fun connect(server: OpenCodeServer, id: String, directory: String?): OpenCodeTerminalConnection {
        val url = server.endpoint("/api/pty/$id/connect", locationQuery(directory) + listOf("cursor" to "-1"))
            ?: throw OpenCodeClientError("The terminal address is not valid.")
        val request = Request.Builder().url(url).also { server.authorize(it) }.build()
        val client = dependencyTransport().request.newBuilder()
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()
        val live = LiveTerminalConnection(client)
        live.start(request)
        return live
    }
}

private fun dependencyTransport(): OpenCodeTransport = ai.opencode.core.dependencies.dependency(OpenCodeTransport)

@Serializable
private data class PtyCreateBody(val command: String, val title: String)

private val CURSOR_FRAME = Regex("\\{\"cursor\":\\d+\\}")

private class LiveTerminalConnection(private val client: OkHttpClient) : OpenCodeTerminalConnection {
    private val mutable = MutableStateFlow(OpenCodeTerminalState())
    override val state: StateFlow<OpenCodeTerminalState> = mutable.asStateFlow()
    private var socket: WebSocket? = null

    fun start(request: Request) {
        socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                mutable.update { it.copy(connected = true) }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                append(text)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                append(bytes.utf8())
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                mutable.update { it.copy(connected = false, exited = true) }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                mutable.update {
                    it.copy(connected = false, exited = true, error = t.message ?: "The terminal disconnected.")
                }
            }
        })
    }

    private fun append(text: String) {
        val cleaned = CURSOR_FRAME.replace(text, "")
        if (cleaned.isEmpty()) return
        mutable.update {
            val joined = it.output + cleaned
            it.copy(output = if (joined.length > OpenCodeTerminalState.LIMIT) joined.takeLast(OpenCodeTerminalState.LIMIT) else joined)
        }
    }

    override fun send(text: String): Boolean = socket?.send(text) == true

    override fun close() {
        socket?.close(1000, "Closed")
        socket = null
    }
}
