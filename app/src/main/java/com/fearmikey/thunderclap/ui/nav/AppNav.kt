package com.fearmikey.thunderclap.ui.nav

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.fearmikey.thunderclap.core.FireMode
import com.fearmikey.thunderclap.timer.TimerViewModel
import com.fearmikey.thunderclap.ui.drill.DrillScreen
import com.fearmikey.thunderclap.ui.history.HistoryScreen
import com.fearmikey.thunderclap.ui.history.ReviewScreen
import com.fearmikey.thunderclap.ui.home.HomeScreen
import com.fearmikey.thunderclap.ui.settings.SettingsScreen
import com.fearmikey.thunderclap.ui.setup.SetupEntry
import com.fearmikey.thunderclap.ui.setup.SetupScreen
import com.fearmikey.thunderclap.ui.timer.SummaryScreen
import com.fearmikey.thunderclap.ui.timer.TimerScreen
import com.fearmikey.thunderclap.ui.video.VideoAnalysisRoute

/** App destinations, encoded as strings so the back stack survives configuration changes. */
sealed interface Dest {
    data object Home : Dest
    /** Guided setup for one fire mode (HEAR/DRILL/GO or SAFETY/MODE/DRILL/GO). */
    data class Setup(val mode: FireMode, val entry: SetupEntry) : Dest
    /** Running and result screen. */
    data object Timer : Dest
    /** Drill editor for [drillId], or a new drill when null. */
    data class Drill(val drillId: String?) : Dest
    /** Numbers of the session that was just ended. */
    data class Summary(val sessionId: String) : Dest
    data object Settings : Dest
    data object History : Dest
    data class Review(val sessionId: String) : Dest
    data class Video(val parTimesMs: List<Long>) : Dest
    data object ScoredVideos : Dest

    fun encode(): String = when (this) {
        Home -> "home"
        is Setup -> "setup:${mode.name}:${entry.name}"
        Timer -> "timer"
        is Drill -> "drill:" + drillId.orEmpty()
        is Summary -> "summary:$sessionId"
        Settings -> "settings"
        History -> "history"
        is Review -> "review:$sessionId"
        is Video -> "video:" + parTimesMs.joinToString(",")
        ScoredVideos -> "scored"
    }

    companion object {
        fun decode(s: String): Dest = when {
            s == "timer" -> Timer
            s.startsWith("drill:") -> Drill(s.removePrefix("drill:").ifEmpty { null })
            s.startsWith("summary:") -> Summary(s.removePrefix("summary:"))
            s == "settings" -> Settings
            s == "history" -> History
            s == "scored" -> ScoredVideos
            s.startsWith("setup:") -> s.split(':').let { p ->
                val mode = FireMode.entries.firstOrNull { it.name == p.getOrNull(1) } ?: FireMode.LIVE
                Setup(mode, SetupEntry.entries.firstOrNull { it.name == p.getOrNull(2) } ?: SetupEntry.HOME)
            }
            s.startsWith("review:") -> Review(s.removePrefix("review:"))
            s.startsWith("video:") -> Video(s.removePrefix("video:").split(',').mapNotNull { it.toLongOrNull() })
            else -> Home
        }
    }
}

/**
 * Hand-rolled back stack: only the top destination is composed; each keeps its saveable state.
 * Every push gets a fresh number in its state key ("7:setup:LIVE:HOME"), so a screen opened again never
 * gets the state of an earlier visit back: removeState alone missed state that had already been saved when
 * the app went to the background, which reopened Live fire setup mid-way in the old (dry) mode.
 */
@Composable
fun AppNav(vm: TimerViewModel) {
    var stack by rememberSaveable { mutableStateOf(listOf("0:" + Dest.Home.encode())) }
    var pushes by rememberSaveable { mutableIntStateOf(0) }
    val holder = rememberSaveableStateHolder()
    fun entry(d: Dest): String { pushes++; return "$pushes:${d.encode()}" }
    fun push(d: Dest) { stack = stack + entry(d) }
    fun pop() {
        if (stack.size > 1) {
            holder.removeState(stack.last())
            stack = stack.dropLast(1)
        }
    }
    /** Replaces everything above Home with [top] (or returns Home when null). */
    fun resetTo(top: Dest?) {
        stack.drop(1).forEach { holder.removeState(it) }
        stack = listOfNotNull(stack.first(), top?.let(::entry))
    }
    BackHandler(enabled = stack.size > 1) { pop() }

    val top = stack.last()
    holder.SaveableStateProvider(top) {
        Box(Modifier.fillMaxSize()) {
            when (val d = Dest.decode(top.substringAfter(':'))) {
                Dest.Home -> HomeScreen(
                    vm,
                    onMode = { push(Dest.Setup(it, SetupEntry.HOME)) },
                    onScoreVideo = { push(Dest.Video(emptyList())) },
                    onHistory = { push(Dest.History) },
                    onSettings = { push(Dest.Settings) },
                )
                is Dest.Setup -> SetupScreen(
                    vm, d.mode, d.entry,
                    onExit = ::pop,
                    onOpenDrillEditor = { id -> push(Dest.Drill(id)) },
                    onStarted = {
                        resetTo(Dest.Timer)
                        vm.start()
                    },
                )
                Dest.Timer -> TimerScreen(
                    vm,
                    onHome = { resetTo(null) },
                    onSummary = { resetTo(Dest.Summary(it)) },
                    onReview = { push(Dest.Review(it)) },
                    onChangeDrill = { push(Dest.Setup(vm.settings.value.fireMode, SetupEntry.CHANGE_DRILL)) },
                    onOpenHistory = { push(Dest.History) },
                    onOpenSettings = { push(Dest.Settings) },
                )
                is Dest.Drill -> DrillScreen(vm, d.drillId, onBack = ::pop)
                is Dest.Summary -> SummaryScreen(vm, d.sessionId, onDone = { resetTo(null) }, onOpen = { push(Dest.Review(d.sessionId)) })
                Dest.Settings -> SettingsScreen(vm, onBack = ::pop)
                Dest.History -> HistoryScreen(vm, onBack = ::pop, onOpen = { push(Dest.Review(it)) }, onScoredVideos = { push(Dest.ScoredVideos) })
                is Dest.Review -> ReviewScreen(vm, d.sessionId, onBack = ::pop, onAnalyzeVideo = { push(Dest.Video(it)) })
                is Dest.Video -> VideoAnalysisRoute(onBack = ::pop, parTimesMs = d.parTimesMs)
                Dest.ScoredVideos -> VideoAnalysisRoute(onBack = ::pop, startInList = true)
            }
        }
    }
}
