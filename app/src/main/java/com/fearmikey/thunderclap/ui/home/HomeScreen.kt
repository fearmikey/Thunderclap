package com.fearmikey.thunderclap.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fearmikey.thunderclap.R
import com.fearmikey.thunderclap.core.FireMode
import com.fearmikey.thunderclap.core.QuickStart
import com.fearmikey.thunderclap.timer.TimerViewModel
import com.fearmikey.thunderclap.ui.components.TcCard
import com.fearmikey.thunderclap.ui.setup.SmallButton
import com.fearmikey.thunderclap.ui.setup.accentOf
import com.fearmikey.thunderclap.ui.setup.dashedBorder
import com.fearmikey.thunderclap.ui.setup.onAccentOf
import com.fearmikey.thunderclap.ui.theme.Condensed
import com.fearmikey.thunderclap.ui.theme.Tc

/** Home (mockup g1): pick live or dry fire, score a video, or Quick start the last setup. */
@Composable
fun HomeScreen(
    vm: TimerViewModel,
    onMode: (FireMode) -> Unit,
    onScoreVideo: () -> Unit,
    onHistory: () -> Unit,
    onSettings: () -> Unit,
) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val drills by vm.drills.collectAsStateWithLifecycle()
    val quick = QuickStart.mode(s.quickStartMode, s.liveSetupDone, s.drySetupDone)
    BoxWithConstraints(Modifier.fillMaxSize()) {
    // Short phones (the mockup is 915 dp tall) drop the feature tags so "Score a video" stays on screen.
    val tags = maxHeight >= 800.dp
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().height(56.dp).padding(start = 20.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Bolt, null, Modifier.size(24.dp), tint = Tc.Live)
            Spacer(Modifier.width(6.dp))
            // Large system text: the title shrinks to fit so History and Settings keep their full size.
            BasicText(
                stringResource(R.string.brand_title), Modifier.weight(1f), maxLines = 1, softWrap = false,
                style = TextStyle(fontFamily = Condensed, fontWeight = FontWeight.Bold, fontSize = 21.sp, letterSpacing = 0.08.em, color = Tc.Ink),
                autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 21.sp, stepSize = 0.5.sp),
            )
            IconButton(onClick = onHistory) { Icon(Icons.Rounded.History, stringResource(R.string.cd_history), tint = Tc.Ink) }
            IconButton(onClick = onSettings) { Icon(Icons.Rounded.Settings, stringResource(R.string.cd_settings), tint = Tc.Ink) }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Text(
                stringResource(R.string.home_title), fontSize = 30.sp, lineHeight = 33.sp, fontWeight = FontWeight.SemiBold, color = Tc.Ink,
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 4.dp),
            )
            Text(stringResource(R.string.home_sub), fontSize = 15.sp, lineHeight = 20.sp, color = Tc.Muted, modifier = Modifier.padding(horizontal = 4.dp))
            ModeCard(
                FireMode.LIVE, Icons.Rounded.LocalFireDepartment, stringResource(R.string.home_live_title), stringResource(R.string.home_live_body),
                listOf(stringResource(R.string.home_live_tag_detection), stringResource(R.string.home_live_tag_splits), stringResource(R.string.home_tag_par)),
                onClick = { onMode(FireMode.LIVE) }, modifier = Modifier.padding(top = 16.dp), showTags = tags,
            )
            ModeCard(
                FireMode.DRY, Icons.Rounded.AcUnit, stringResource(R.string.home_dry_title), stringResource(R.string.home_dry_body),
                listOf(stringResource(R.string.home_dry_tag_safety), stringResource(R.string.home_tag_par), stringResource(R.string.home_dry_tag_reps)),
                onClick = { onMode(FireMode.DRY) }, modifier = Modifier.padding(top = 12.dp), showTags = tags,
            )
            TcCard(Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button, onClick = onScoreVideo)) {
                MiniRow(Icons.Rounded.VideoLibrary, Tc.Live, stringResource(R.string.home_video_title), stringResource(R.string.home_video_sub)) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Tc.Muted)
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        if (quick != null) {
            val drillId = s.lastDrillFor(quick)
            val name = drills.firstOrNull { it.id == drillId }?.name ?: drills.firstOrNull()?.name.orEmpty()
            val modeName = stringResource(if (quick == FireMode.LIVE) R.string.quick_start_live else R.string.quick_start_dry)
            Box(
                Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp).fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp)).background(Tc.Surface1).dashedBorder(Tc.Line, 18.dp)
                    .clickable(role = Role.Button) { onMode(quick) },
            ) {
                MiniRow(Icons.Rounded.Bolt, Tc.Ink, stringResource(R.string.quick_start_title, name), stringResource(R.string.quick_start_sub, modeName), titleSp = 15) {
                    SmallButton(stringResource(R.string.quick_start_go), { onMode(quick) }, filled = accentOf(quick), fg = onAccentOf(quick))
                }
            }
        }
    }
    }
}

@Composable
private fun MiniRow(
    icon: ImageVector,
    tint: androidx.compose.ui.graphics.Color,
    title: String,
    sub: String,
    titleSp: Int = 16,
    trailing: @Composable () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(Tc.Surface2), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = tint)
        }
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = titleSp.sp, fontWeight = FontWeight.SemiBold, color = Tc.Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(sub, fontSize = 13.sp, color = Tc.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        trailing()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModeCard(
    mode: FireMode,
    icon: ImageVector,
    title: String,
    body: String,
    tags: List<String>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showTags: Boolean = true,
) {
    val accent = accentOf(mode)
    val onAccent = onAccentOf(mode)
    val shape = RoundedCornerShape(22.dp)
    Box(
        modifier.fillMaxWidth().clip(shape)
            .background(Brush.linearGradient(listOf(accent.copy(alpha = if (mode == FireMode.LIVE) 0.16f else 0.13f), Tc.Surface1, Tc.Surface1)))
            .border(1.dp, accent.copy(alpha = if (mode == FireMode.LIVE) 0.45f else 0.4f), shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 16.dp),
    ) {
        Column {
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(15.dp)).background(accent), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(28.dp), tint = onAccent)
            }
            Text(
                title, color = Tc.Ink, modifier = Modifier.padding(top = 12.dp),
                style = TextStyle(fontFamily = Condensed, fontWeight = FontWeight.Bold, fontSize = 30.sp, letterSpacing = 1.8.sp),
            )
            Text(body, fontSize = 14.sp, lineHeight = 19.sp, color = Tc.Muted, modifier = Modifier.padding(top = 2.dp))
            if (showTags) FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                tags.forEach {
                    Text(
                        it, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Tc.Ink,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Tc.Surface2).padding(horizontal = 9.dp, vertical = 5.dp),
                    )
                }
            }
        }
        Box(
            Modifier.align(Alignment.TopEnd).size(40.dp).clip(CircleShape).background(accent),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.AutoMirrored.Rounded.ArrowForward, stringResource(R.string.cd_open_mode, title), tint = onAccent) }
    }
}
