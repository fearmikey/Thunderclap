package com.fearmikey.thunderclap.ui.video

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fearmikey.thunderclap.R
import com.fearmikey.thunderclap.core.PlaybackSpeed
import com.fearmikey.thunderclap.ui.theme.Condensed
import com.fearmikey.thunderclap.ui.theme.Digits
import com.fearmikey.thunderclap.ui.theme.Tc

/** Mockup `.card`: surface 1, 1 dp line border, 18 dp corners. */
@Composable
internal fun TcCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(18.dp))
            .background(Tc.Surface1)
            .border(1.dp, Tc.Line, RoundedCornerShape(18.dp)),
    ) { content() }
}

/** Mockup `.lbl`: condensed caps section label. */
@Composable
internal fun SectionLabel(text: String, modifier: Modifier = Modifier, color: Color = Tc.Muted) {
    Text(text.uppercase(), modifier = modifier, style = Digits.label, color = color)
}

/** Mockup `.btn2`: small secondary button. */
@Composable
internal fun SmallButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, accent: Boolean = false) {
    Row(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (accent) Tc.Live else Tc.Surface2)
            .border(1.dp, if (accent) Tc.Live else Tc.Line, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(18.dp), tint = if (accent) Tc.OnLive else Tc.Ink)
        Text(text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = if (accent) Tc.OnLive else Tc.Ink)
    }
}

/** Mockup `.go`: the big pill action at the bottom. */
@Composable
internal fun GoButton(text: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, height: Dp = 60.dp) {
    Row(
        modifier
            .height(height)
            .shadow(if (enabled) 12.dp else 0.dp, RoundedCornerShape(height / 2), ambientColor = Tc.Live, spotColor = Tc.Live)
            .clip(RoundedCornerShape(height / 2))
            .background(if (enabled) Tc.Live else Tc.Surface3)
            .clickable(enabled = enabled, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, Modifier.size(28.dp), tint = if (enabled) Tc.OnLive else Tc.Dim)
        Spacer(Modifier.width(10.dp))
        Text(
            text.uppercase(),
            style = TextStyle(fontFamily = Condensed, fontWeight = FontWeight.Bold, fontSize = 20.sp, letterSpacing = 3.2.sp),
            color = if (enabled) Tc.OnLive else Tc.Dim,
        )
    }
}

/** Mockup `.round` + `.cap`: round secondary action with a caption ([compact]: smaller, no caption, for landscape). */
@Composable
internal fun RoundAction(icon: ImageVector, caption: String, onClick: () -> Unit, compact: Boolean = false) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        val d = if (compact) 44.dp else 52.dp
        Box(
            Modifier
                .size(d)
                .clip(RoundedCornerShape(d / 2))
                .background(Tc.Surface2)
                .border(1.dp, Tc.Line, RoundedCornerShape(d / 2))
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, caption, tint = Tc.Ink) }
        if (!compact) {
            Text(
                caption.uppercase(),
                modifier = Modifier.padding(top = 4.dp),
                fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp, color = Tc.Muted,
            )
        }
    }
}

/** Playback speed in a player's controls row: each tap goes 1x, 0.5x, 0.25x; orange while slowed down. */
@Composable
internal fun SpeedButton(speed: PlaybackSpeed, onClick: () -> Unit, height: Dp) {
    val label = stringResource(
        when (speed) {
            PlaybackSpeed.NORMAL -> R.string.video_speed_normal
            PlaybackSpeed.HALF -> R.string.video_speed_half
            PlaybackSpeed.QUARTER -> R.string.video_speed_quarter
        },
    )
    val description = stringResource(R.string.video_speed, label)
    Box(
        Modifier.height(height).widthIn(min = 52.dp).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 6.dp).clearAndSetSemantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label, style = Digits.style(15, FontWeight.SemiBold), maxLines = 1,
            color = if (speed == PlaybackSpeed.NORMAL) Color.White else Tc.Live,
        )
    }
}

/** Settings row with title, optional subtitle and a trailing control. */
@Composable
internal fun SettingRow(title: String, subtitle: String?, modifier: Modifier = Modifier, trailing: @Composable () -> Unit) {
    Row(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = Tc.Ink)
            if (subtitle != null) Text(subtitle, fontSize = 13.sp, color = Tc.Muted)
        }
        Spacer(Modifier.width(12.dp))
        trailing()
    }
}

@Composable
internal fun TcSwitch(checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    Switch(
        checked = checked,
        onCheckedChange = onChange,
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedTrackColor = Tc.Live, checkedThumbColor = Tc.OnLive, checkedBorderColor = Tc.Live,
            uncheckedTrackColor = Tc.Surface3, uncheckedThumbColor = Tc.Muted, uncheckedBorderColor = Tc.Surface3,
            disabledCheckedTrackColor = Tc.Live.copy(alpha = 0.5f), disabledCheckedThumbColor = Tc.OnLive,
            disabledCheckedBorderColor = Color.Transparent,
            disabledUncheckedTrackColor = Tc.Surface2, disabledUncheckedThumbColor = Tc.Dim,
            disabledUncheckedBorderColor = Tc.Surface2,
        ),
    )
}

@Composable
internal fun RowDivider() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(Tc.Line))
}
