package ai.opencode.feature.session

import ai.opencode.core.store.Effect
import ai.opencode.core.store.Reduced
import ai.opencode.core.store.cancellable
import ai.opencode.feature.session.SessionFeature.Action
import ai.opencode.feature.session.SessionFeature.CancelID
import ai.opencode.feature.session.SessionFeature.State
import kotlinx.coroutines.CancellationException

/**
 * `/btw`: one-shot answers outside the transcript. The endpoint receives the same instruction the
 * web client prepends; the answer is kept in the sheet and its history only.
 */
internal fun SessionFeature.reduceBtw(state: State, action: Action): Reduced<State, Action>? {
    val btwAction = (action as? Action.Btw)?.action ?: return null

    fun startAsk(source: State, rawQuestion: String): Reduced<State, Action> {
        val question = rawQuestion.trim()
        val btw = source.btw.copy(isPresented = true, question = rawQuestion)
        if (source.session == null) {
            return Reduced(source.copy(btw = btw.copy(isAsking = false, answer = null, error = "Open a session before asking a side question.")))
        }
        if (question.isEmpty()) {
            return Reduced(source.copy(btw = btw.copy(isAsking = false, answer = null, error = "Add a question after /btw.")))
        }
        val requestID = btw.requestID + 1
        val next = source.copy(
            btw = btw.copy(requestID = requestID, question = question, answer = null, error = null, isAsking = true),
        )
        val server = source.server
        val sessionID = source.session.id
        return Reduced(
            next,
            Effect.run<Action> { send ->
                try {
                    val result = insights.generate(server, sessionID, "$BTW_PROMPT_PREFIX\n\n$question")
                    send(Action.Btw(BtwAction.Answered(requestID, question, result)))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    send(Action.Btw(BtwAction.Failed(requestID, failure.message ?: "Couldn’t answer that question.")))
                }
            }.cancellable(CancelID.Btw, cancelInFlight = true),
        )
    }

    return when (btwAction) {
        is BtwAction.Opened -> {
            val next = state.copy(
                btw = state.btw.copy(
                    isPresented = true,
                    question = btwAction.question ?: state.btw.question,
                    answer = if (btwAction.question != null) null else state.btw.answer,
                    error = null,
                ),
            )
            if (btwAction.askNow) startAsk(next, next.btw.question) else Reduced(next)
        }
        is BtwAction.QuestionChanged -> Reduced(
            state.copy(btw = state.btw.copy(question = btwAction.question, error = null)),
        )
        BtwAction.AskTapped, BtwAction.RetryTapped -> startAsk(state, state.btw.question)
        BtwAction.Reset -> Reduced(
            state.copy(btw = state.btw.copy(question = "", answer = null, error = null, isAsking = false)),
            Effect.cancel(CancelID.Btw),
        )
        BtwAction.Dismissed -> Reduced(
            state.copy(btw = state.btw.copy(isPresented = false, isAsking = false)),
            Effect.cancel(CancelID.Btw),
        )
        is BtwAction.Answered -> {
            if (state.btw.requestID != btwAction.requestID) return Reduced(state)
            val entry = BtwState.Entry(btwAction.question, btwAction.result.text, btwAction.result.cost)
            Reduced(
                state.copy(
                    btw = state.btw.copy(
                        answer = btwAction.result.text,
                        error = null,
                        isAsking = false,
                        history = (state.btw.history + entry).takeLast(20),
                    ),
                ),
            )
        }
        is BtwAction.Failed -> {
            if (state.btw.requestID != btwAction.requestID) return Reduced(state)
            Reduced(
                state.copy(
                    btw = state.btw.copy(answer = null, error = btwAction.message, isAsking = false),
                ),
            )
        }
    }
}
