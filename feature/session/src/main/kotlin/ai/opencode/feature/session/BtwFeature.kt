package ai.opencode.feature.session

import ai.opencode.server.model.OpenCodeGenerateResult

/**
 * Desktop's `/btw`: a side question answered without adding a turn to the conversation. The
 * sheet keeps the last answer and a short history for the session.
 */
data class BtwState(
    val isPresented: Boolean = false,
    val question: String = "",
    val answer: String? = null,
    val error: String? = null,
    val isAsking: Boolean = false,
    val requestID: Int = 0,
    val history: List<Entry> = emptyList(),
) {
    data class Entry(val question: String, val answer: String, val cost: Double)
}

sealed interface BtwAction {
    data class Opened(val question: String? = null, val askNow: Boolean = false) : BtwAction
    data class QuestionChanged(val question: String) : BtwAction
    data object AskTapped : BtwAction
    data object RetryTapped : BtwAction
    data object Reset : BtwAction
    data object Dismissed : BtwAction
    data class Answered(val requestID: Int, val question: String, val result: OpenCodeGenerateResult) : BtwAction
    data class Failed(val requestID: Int, val message: String) : BtwAction
}

/** The instruction OpenCode Web prepends to `/btw`; the endpoint otherwise treats it as a prompt. */
const val BTW_PROMPT_PREFIX =
    "The user is asking a quick side question about the conversation so far. " +
        "Answer directly and concisely in markdown from what you already know. " +
        "Do not call any tools and do not take any actions."
