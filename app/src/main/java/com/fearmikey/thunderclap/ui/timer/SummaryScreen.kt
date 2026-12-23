package com.fearmikey.thunderclap.ui.timer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fearmikey.thunderclap.R
import com.fearmikey.thunderclap.core.FireMode
import com.fearmikey.thunderclap.core.TimeFormat
import com.fearmikey.thunderclap.data.SessionSummary
import com.fearmikey.thunderclap.timer.TimerViewModel
import com.fearmikey.thunderclap.ui.components.SecondaryButton
import com.fearmikey.thunderclap.ui.components.SectionLabel
import com.fearmikey.thunderclap.ui.components.TcCard
import com.fearmikey.thunderclap.ui.components.TcText
import com.fearmikey.thunderclap.ui.components.TopBar
import com.fearmikey.thunderclap.ui.setup.SetupBottomBar
import com.fearmikey.thunderclap.ui.setup.accentOf
import com.fearmikey.thunderclap.ui.theme.Digits
import com.fearmikey.thunderclap.ui.theme.Tc

private class SummaryStat(val label: String, val value: String, val color: Color = Tc.Ink)

/** The session that was just ended, at a glance: Done goes home, Open in History shows every string. */
@Composable
fun SummaryScreen(vm: TimerViewModel, sessionId: String, onDone: () -> Unit, onOpen: () -> Unit) {
    val sessions by vm.sessions.collectAsStateWithLifecycle()
    val session = sessions.firstOrNull { it.id == sessionId }
    val sum = session?.let(SessionSummary::of)
    if (session == null || sum == null) {
        LaunchedEffect(Unit) { onDone() }
        return
    }
    val dry = session.fireMode == FireMode.DRY
    val stats = buildList {
        val best = sum.bestMs
        val number = sum.bestNumber
        if (best != null) {
            val label = if (sum.count > 1 && number != null) {
                stringResource(if (dry) R.string.summary_best_rep else R.string.summary_best_string, number)
            } else stringResource(R.string.summary_best)
            add(SummaryStat(label, TimeFormat.seconds(best), Tc.Good))
        }
        sum.avgMs?.let { add(SummaryStat(stringResource(R.string.summary_avg), TimeFormat.seconds(it))) }
        // With one shot per rep the first shot is the whole rep: the average already says it.
        if (sum.bestSplitMs != null) {
            sum.firstShotAvgMs?.let { add(SummaryStat(stringResource(R.string.summary_first_avg), TimeFormat.seconds(it), accentOf(session.fireMode))) }
            add(SummaryStat(stringResource(R.string.summary_best_split), TimeFormat.seconds(sum.bestSplitMs)))
        }
        sum.parMs?.let { add(SummaryStat(stringResource(R.string.summary_par), TimeFormat.seconds(it))) }
        if (sum.withPar > 0) {
            add(SummaryStat(stringResource(R.string.summary_under_par), stringResource(R.string.summary_under_par_value, sum.underPar, sum.withPar)))
        }
    }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        TopBar(stringResource(R.string.summary_title), onDone)
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Text(
                session.drillName, fontSize = 28.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold, color = Tc.Ink,
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp),
            )
            Text(
                pluralStringResource(if (dry) R.plurals.reps_count else R.plurals.strings_count, sum.count, sum.count),
                fontSize = 17.sp, color = accentOf(session.fireMode), fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 16.dp),
            )
            stats.chunked(2).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { s ->
                        TcCard(Modifier.weight(1f)) {
                            Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                                SectionLabel(s.label)
                                Text(s.value, style = Digits.style(40), color = s.color, maxLines = 1, modifier = Modifier.padding(top = 4.dp))
                            }
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            val note = when {
                sum.timed == 0 -> stringResource(R.string.summary_no_times)
                sum.timed < sum.count -> stringResource(R.string.summary_untimed, sum.timed, sum.count)
                else -> null
            }
            if (note != null) Text(note, style = TcText.rowSub, modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp))
            SecondaryButton(stringResource(R.string.summary_open), onOpen, Modifier.fillMaxWidth().padding(top = 10.dp), icon = Icons.Rounded.History)
            Spacer(Modifier.height(12.dp))
        }
        SetupBottomBar(session.fireMode, stringResource(R.string.summary_done), enabled = true, onCta = onDone, arrow = false)
    }
}
