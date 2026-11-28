package ai.opencode.server.live

import ai.opencode.core.dependencies.DependencyKey
import ai.opencode.server.OpenCodeClientError
import ai.opencode.server.OpenCodeServer
import ai.opencode.server.model.OpenCodeGenerateResult
import ai.opencode.server.model.OpenCodeModelRef
import ai.opencode.server.model.OpenCodeModelUsage
import ai.opencode.server.model.OpenCodePlugin
import ai.opencode.server.model.OpenCodeSessionStats
import ai.opencode.server.model.OpenCodeStatActivity
import ai.opencode.server.model.OpenCodeStatsRange
import ai.opencode.server.model.OpenCodeTokenUsage
import ai.opencode.server.model.OpenCodeUsageBudget
import ai.opencode.server.model.OpenCodeUsageGo
import ai.opencode.server.model.OpenCodeUsageLimits
import ai.opencode.server.model.OpenCodeUsageMeter
import kotlinx.serialization.Serializable
import java.time.ZoneId
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@Serializable
internal data class GenerateBody(val prompt: String)

@Serializable
internal data class GeneratePayload(val text: String, val tokens: TokensPayload, val cost: Double)

@Serializable
internal data class StatsPayload(
    val range: Range? = null,
    val sessions: Int = 0,
    val subagents: Int = 0,
    val prompts: Int = 0,
    val steps: Int = 0,
    val tokens: TokensPayload? = null,
    val cost: Double = 0.0,
    val tools: Tools? = null,
    val activeDays: Int = 0,
    val streak: Int = 0,
    val activity: List<Activity> = emptyList(),
    val models: List<ModelUsage> = emptyList(),
) {
    @Serializable
    data class Range(val from: Double, val to: Double)

    @Serializable
    data class Tools(val mode: String, val totals: Totals? = null)

    @Serializable
    data class Totals(val calls: Int = 0, val succeeded: Int = 0, val failed: Int = 0, val unfinished: Int = 0)

    @Serializable
    data class Activity(val date: String, val steps: Int = 0)

    @Serializable
    data class ModelUsage(
        val model: OpenCodeModelRef? = null,
        val steps: Int = 0,
        val tokens: TokensPayload? = null,
        val cost: Double = 0.0,
    )
}

@Serializable
internal data class UsageLimitsPayload(
    val workspace: Workspace? = null,
    val go: Go? = null,
    val budgets: List<Budget> = emptyList(),
) {
    @Serializable
    data class Workspace(val id: String, val name: String? = null, val usageURL: String = "")

    @Serializable
    data class Meter(val percent: Double = 0.0, val limited: Boolean = false, val resetsAt: Double = 0.0)

    @Serializable
    data class Go(val rolling: Meter = Meter(), val weekly: Meter = Meter(), val monthly: Meter = Meter())

    @Serializable
    data class Budget(
        val id: String = "",
        val limit: Double = 0.0,
        val spent: Double = 0.0,
        val scope: String = "",
        val per: String = "",
        val coverage: String = "",
        val models: List<BudgetModel> = emptyList(),
        val vendors: List<String> = emptyList(),
        val picked: Boolean = false,
        val shared: Boolean = false,
        val resetsAt: Double = 0.0,
    )

    @Serializable
    data class BudgetModel(
        val providerID: String = "",
        val modelID: String = "",
        val name: String = "",
        val spent: Double = 0.0,
    )
}

@Serializable
internal data class ServerPluginPayload(
    val id: String? = null,
    val source: Source? = null,
    val features: Features? = null,
    val state: State? = null,
) {
    @Serializable
    data class Source(
        val type: String = "",
        val target: String? = null,
        val version: String? = null,
        val outdated: Boolean = false,
        val updating: Boolean = false,
        val path: String? = null,
    )

    @Serializable
    data class Features(
        val server: Boolean = false,
        val tui: Boolean = false,
        val rpc: Boolean = false,
        val gui: Boolean = false,
    )

    @Serializable
    data class State(val status: String = "active", val error: String? = null)
}

private fun TokensPayload.usage() = OpenCodeTokenUsage(input, output, reasoning, cache.read, cache.write)

private fun UsageLimitsPayload.Meter.meter() = OpenCodeUsageMeter(percent, limited, resetsAt.toLong())

private fun UsageLimitsPayload.toModel(): OpenCodeUsageLimits {
    val workspace = workspace ?: throw OpenCodeClientError("The usage limits do not match the current OpenCode V2 contract.")
    return OpenCodeUsageLimits(
        workspaceID = workspace.id,
        workspaceName = workspace.name,
        usageURL = workspace.usageURL,
        go = go?.let { OpenCodeUsageGo(it.rolling.meter(), it.weekly.meter(), it.monthly.meter()) },
        budgets = budgets.map {
            OpenCodeUsageBudget(
                id = it.id,
                limit = it.limit,
                spent = it.spent,
                scope = it.scope,
                per = it.per,
                coverage = it.coverage,
                models = it.models.map { model ->
                    ai.opencode.server.model.OpenCodeBudgetModel(model.providerID, model.modelID, model.name, model.spent)
                },
                vendors = it.vendors,
                picked = it.picked,
                shared = it.shared,
                resetsAt = it.resetsAt.toLong(),
            )
        },
    )
}

internal fun ServerPluginPayload.toModel(idFallback: Int): OpenCodePlugin {
    val features = buildSet {
        if (features?.server == true) add("server")
        if (features?.tui == true) add("tui")
        if (features?.rpc == true) add("rpc")
        if (features?.gui == true) add("gui")
    }
    return OpenCodePlugin(
        id = id ?: source?.target ?: source?.path ?: "plugin-$idFallback",
        sourceType = source?.type ?: "unknown",
        target = source?.target,
        version = source?.version,
        outdated = source?.outdated == true,
        updating = source?.updating == true,
        path = source?.path,
        features = features,
        status = if (state?.status == "failed") OpenCodePlugin.Status.failed else OpenCodePlugin.Status.active,
        error = state?.error,
    )
}

private fun StatsPayload.toModel(): OpenCodeSessionStats = OpenCodeSessionStats(
    range = OpenCodeStatsRange(range?.from?.toLong() ?: 0L, range?.to?.toLong() ?: 0L),
    sessions = sessions,
    subagents = subagents,
    prompts = prompts,
    steps = steps,
    tokens = tokens?.usage() ?: OpenCodeTokenUsage(0.0, 0.0, 0.0, 0.0, 0.0),
    cost = cost,
    toolCalls = tools?.totals?.calls,
    toolSucceeded = tools?.totals?.succeeded,
    toolFailed = tools?.totals?.failed,
    toolUnfinished = tools?.totals?.unfinished,
    activeDays = activeDays,
    streak = streak,
    activity = activity.map { OpenCodeStatActivity(it.date, it.steps) },
    models = models.mapNotNull { usage ->
        val model = usage.model ?: return@mapNotNull null
        OpenCodeModelUsage(model, usage.steps, usage.tokens?.usage() ?: OpenCodeTokenUsage(0.0, 0.0, 0.0, 0.0, 0.0), usage.cost)
    },
)

/** Endpoints that arrived after the original client: `/btw`, usage stats, limits and plugins. */
interface OpenCodeInsightsClient {
    suspend fun generate(server: OpenCodeServer, sessionID: String, prompt: String): OpenCodeGenerateResult
    suspend fun sessionStats(server: OpenCodeServer, from: Long? = null, to: Long? = null, projectID: String? = null): OpenCodeSessionStats
    suspend fun usageLimits(server: OpenCodeServer, directory: String? = null): OpenCodeUsageLimits?
    suspend fun plugins(server: OpenCodeServer, directory: String? = null): List<OpenCodePlugin>

    companion object Key : DependencyKey<OpenCodeInsightsClient> {
        override val liveValue: OpenCodeInsightsClient = LiveOpenCodeInsightsClient
        override val testValue: OpenCodeInsightsClient = EmptyOpenCodeInsightsClient
    }
}

private object LiveOpenCodeInsightsClient : OpenCodeInsightsClient {
    override suspend fun generate(server: OpenCodeServer, sessionID: String, prompt: String): OpenCodeGenerateResult {
        val payload = request<DataPayload<GeneratePayload>>(
            "/api/session/$sessionID/generate",
            method = "POST",
            body = encodedBody(GenerateBody(prompt), "side question"),
            timeout = 5.minutes,
            server = server,
        ).data
        return OpenCodeGenerateResult(payload.text, payload.tokens.usage(), payload.cost)
    }

    override suspend fun sessionStats(
        server: OpenCodeServer,
        from: Long?,
        to: Long?,
        projectID: String?,
    ): OpenCodeSessionStats {
        val query = buildList {
            from?.let { add("from" to it.toString()) }
            to?.let { add("to" to it.toString()) }
            projectID?.let { add("project" to it) }
            add("timezone" to ZoneId.systemDefault().id)
            add("tools" to "summary")
        }
        return request<DataPayload<StatsPayload>>(
            "/api/experimental/session/stats",
            query = query,
            timeout = 30.seconds,
            server = server,
        ).data.toModel()
    }

    override suspend fun usageLimits(server: OpenCodeServer, directory: String?): OpenCodeUsageLimits? {
        val payload = request<LocatedPayload<UsageLimitsPayload?>>(
            "/api/experimental/usage/limits",
            query = locationQuery(directory),
            timeout = 20.seconds,
            server = server,
        ).data ?: return null
        return payload.toModel()
    }

    override suspend fun plugins(server: OpenCodeServer, directory: String?): List<OpenCodePlugin> =
        request<LocatedPayload<List<ServerPluginPayload>>>(
            "/api/plugin",
            query = locationQuery(directory),
            timeout = 20.seconds,
            server = server,
        ).data.mapIndexed { index, plugin -> plugin.toModel(index) }
}

private object EmptyOpenCodeInsightsClient : OpenCodeInsightsClient {
    override suspend fun generate(server: OpenCodeServer, sessionID: String, prompt: String) =
        OpenCodeGenerateResult("", OpenCodeTokenUsage(0.0, 0.0, 0.0, 0.0, 0.0), 0.0)

    override suspend fun sessionStats(server: OpenCodeServer, from: Long?, to: Long?, projectID: String?) =
        OpenCodeSessionStats(
            OpenCodeStatsRange(0L, 0L), 0, 0, 0, 0, OpenCodeTokenUsage(0.0, 0.0, 0.0, 0.0, 0.0), 0.0,
            null, null, null, null, 0, 0, emptyList(), emptyList(),
        )

    override suspend fun usageLimits(server: OpenCodeServer, directory: String?) = null
    override suspend fun plugins(server: OpenCodeServer, directory: String?) = emptyList<OpenCodePlugin>()
}
