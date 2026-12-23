package com.fearmikey.thunderclap.core

/**
 * The question Back asks while a string or rep runs. The string can end by itself while the question is up
 * (expected shots reached, silence, nothing heard). The dialog must stay up then, with matching words: closing
 * it lost a tap on Stop that was already on its way, so the string was saved but the timer stayed open.
 */
enum class BackDialog {
    CLOSED,

    /** The string is running: "Stop this string?" */
    RUNNING,

    /** The string ended behind the dialog: nothing left to stop, only whether to leave. */
    ENDED;

    val open: Boolean get() = this != CLOSED

    /** The timer started or stopped being active while the dialog may be up. */
    fun onActive(active: Boolean): BackDialog = when {
        this == CLOSED -> CLOSED
        active -> RUNNING
        else -> ENDED
    }

    companion object {
        /** Back was pressed: ask while something runs, else leave at once ([CLOSED]). */
        fun onBack(active: Boolean): BackDialog = if (active) RUNNING else CLOSED
    }
}

/** Where ending a session stands: the run in progress has to stop and be saved before it can be summed up. */
sealed interface SessionEnd {
    data object Idle : SessionEnd
    data object Stopping : SessionEnd

    /** Everything is saved; [sessionId] is null when the session has nothing in it. */
    data class Ended(val sessionId: String?) : SessionEnd
}

/** What follows End session: the "dry fire is over" confirmation always comes before the summary. */
object EndFlow {
    sealed interface Step {
        data object Wait : Step
        data object Home : Step
        data class Summary(val sessionId: String) : Step
    }

    /**
     * @param confirmOpen the "dry fire is over" confirmation is still unanswered.
     * @param end [SessionEnd.Idle] here means the app was restarted while the confirmation was up: just go home.
     */
    fun step(confirmOpen: Boolean, end: SessionEnd): Step = when {
        confirmOpen || end == SessionEnd.Stopping -> Step.Wait
        end is SessionEnd.Ended && end.sessionId != null -> Step.Summary(end.sessionId)
        else -> Step.Home
    }
}
