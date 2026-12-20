package com.fearmikey.thunderclap.ui.nav

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.fearmikey.thunderclap.timer.TimerViewModel
import com.fearmikey.thunderclap.ui.drill.DrillScreen
import com.fearmikey.thunderclap.ui.history.HistoryScreen
import com.fearmikey.thunderclap.ui.history.ReviewScreen
import com.fearmikey.thunderclap.ui.settings.SettingsScreen
import com.fearmikey.thunderclap.ui.timer.TimerScreen
import com.fearmikey.thunderclap.ui.video.VideoAnalysisRoute

/** App destinations, encoded as strings so the back stack survives configuration changes. */
sealed interface Dest {
    data object Timer : Dest
    data object Drill : Dest
    data object Settings : Dest
    data object History : Dest
    data class Review(val sessionId: String) : Dest
    data class Video(val parTimesMs: List<Long>) : Dest

    fun encode(): String = when (this) {
        Timer -> "timer"
        Drill -> "drill"
        Settings -> "settings"
        History -> "history"
        is Review -> "review:$sessionId"
        is Video -> "video:" + parTimesMs.joinToString(",")
    }

    companion object {
        fun decode(s: String): Dest = when {
            s == "drill" -> Drill
            s == "settings" -> Settings
            s == "history" -> History
            s.startsWith("review:") -> Review(s.removePrefix("review:"))
            s.startsWith("video:") -> Video(s.removePrefix("video:").split(',').mapNotNull { it.toLongOrNull() })
            else -> Timer
        }
    }
}

/** Hand-rolled back stack: only the top destination is composed; each keeps its saveable state. */
@Composable
fun AppNav(vm: TimerViewModel) {
    var stack by rememberSaveable { mutableStateOf(listOf(Dest.Timer.encode())) }
    val holder = rememberSaveableStateHolder()
    fun push(d: Dest) { stack = stack + d.encode() }
    fun pop() {
        if (stack.size > 1) {
            holder.removeState("${stack.lastIndex}:${stack.last()}")
            stack = stack.dropLast(1)
        }
    }
    BackHandler(enabled = stack.size > 1) { pop() }

    val top = stack.last()
    holder.SaveableStateProvider("${stack.lastIndex}:$top") {
        Box(Modifier.fillMaxSize()) {
            when (val d = Dest.decode(top)) {
                Dest.Timer -> TimerScreen(
                    vm,
                    onOpenDrill = { push(Dest.Drill) },
                    onOpenSettings = { push(Dest.Settings) },
                    onOpenHistory = { push(Dest.History) },
                    onReview = { push(Dest.Review(it)) },
                    onScoreVideo = { push(Dest.Video(emptyList())) },
                )
                Dest.Drill -> DrillScreen(vm, onBack = ::pop)
                Dest.Settings -> SettingsScreen(vm, onBack = ::pop)
                Dest.History -> HistoryScreen(vm, onBack = ::pop, onOpen = { push(Dest.Review(it)) })
                is Dest.Review -> ReviewScreen(vm, d.sessionId, onBack = ::pop, onAnalyzeVideo = { push(Dest.Video(it)) })
                is Dest.Video -> VideoAnalysisRoute(onBack = ::pop, parTimesMs = d.parTimesMs)
            }
        }
    }
}
