package ai.opencode.server.model

/** Token counts as the usage endpoints report them. */
data class OpenCodeTokenUsage(
    val input: Double,
    val output: Double,
    val reasoning: Double,
    val cacheRead: Double,
    val cacheWrite: Double,
) {
    val total: Long get() = (input + output + reasoning + cacheRead + cacheWrite).toLong()
}

/** A one-shot answer from `POST /api/session/{id}/generate` (desktop's `/btw`). */
data class OpenCodeGenerateResult(
    val text: String,
    val tokens: OpenCodeTokenUsage,
    val cost: Double,
)

data class OpenCodeStatsRange(val from: Long, val to: Long)

data class OpenCodeStatActivity(val date: String, val steps: Int)

data class OpenCodeModelUsage(
    val model: OpenCodeModelRef,
    val steps: Int,
    val tokens: OpenCodeTokenUsage,
    val cost: Double,
)

/** `GET /api/experimental/session/stats` for the current server location. */
data class OpenCodeSessionStats(
    val range: OpenCodeStatsRange,
    val sessions: Int,
    val subagents: Int,
    val prompts: Int,
    val steps: Int,
    val tokens: OpenCodeTokenUsage,
    val cost: Double,
    val toolCalls: Int?,
    val toolSucceeded: Int?,
    val toolFailed: Int?,
    val toolUnfinished: Int?,
    val activeDays: Int,
    val streak: Int,
    val activity: List<OpenCodeStatActivity>,
    val models: List<OpenCodeModelUsage>,
)

data class OpenCodeUsageMeter(val percent: Double, val limited: Boolean, val resetsAt: Long)

data class OpenCodeUsageGo(
    val rolling: OpenCodeUsageMeter,
    val weekly: OpenCodeUsageMeter,
    val monthly: OpenCodeUsageMeter,
)

data class OpenCodeBudgetModel(
    val providerID: String,
    val modelID: String,
    val name: String,
    val spent: Double,
)

data class OpenCodeUsageBudget(
    val id: String,
    val limit: Double,
    val spent: Double,
    val scope: String,
    val per: String,
    val coverage: String,
    val models: List<OpenCodeBudgetModel>,
    val vendors: List<String>,
    val picked: Boolean,
    val shared: Boolean,
    val resetsAt: Long,
)

/** `GET /api/experimental/usage/limits`; null when the workspace exposes no limits. */
data class OpenCodeUsageLimits(
    val workspaceID: String,
    val workspaceName: String?,
    val usageURL: String,
    val go: OpenCodeUsageGo?,
    val budgets: List<OpenCodeUsageBudget>,
)

/** One enabled server plugin (`GET /api/plugin`). */
data class OpenCodePlugin(
    val id: String,
    val sourceType: String,
    val target: String?,
    val version: String?,
    val outdated: Boolean,
    val updating: Boolean,
    val path: String?,
    val features: Set<String>,
    val status: Status,
    val error: String?,
) {
    enum class Status { active, failed }
}

/** One stage of the connection doctor. */
data class OpenCodeConnectionCheck(
    val label: String,
    val status: Status,
    val detail: String,
    val millis: Long? = null,
) {
    enum class Status { ok, failed, skipped }
}

/** What the doctor saw for one server address. */
data class OpenCodeConnectionReport(
    val url: String,
    val checks: List<OpenCodeConnectionCheck>,
    val version: String?,
    val addresses: List<String>,
)
