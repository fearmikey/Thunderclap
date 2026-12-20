package com.fearmikey.thunderclap.ui.components

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.app.ActivityCompat
import androidx.core.content.edit
import com.fearmikey.thunderclap.R
import com.fearmikey.thunderclap.audio.MicSources
import com.fearmikey.thunderclap.core.MicAccess
import com.fearmikey.thunderclap.ui.theme.Tc

/** Asks for the microphone the same way everywhere (START, Allow microphone, Calibrate). */
@Stable
class MicPermissionRequester internal constructor(
    private val ask: (onGranted: () -> Unit, rationale: Boolean) -> Unit,
    private val isBlocked: () -> Boolean,
) {
    /**
     * Runs [onGranted] now when the mic is allowed; otherwise explains why it's needed and asks. A denial
     * explains what still works without the mic; once Android stops asking, the dialog opens the app's
     * system settings instead of a button that silently does nothing.
     */
    fun request(onGranted: () -> Unit = {}, rationale: Boolean = true) = ask(onGranted, rationale)

    /** Android won't show its prompt again: only the app's settings page can turn the mic on. */
    fun blocked(): Boolean = isBlocked()
}

private enum class MicDialog { NONE, RATIONALE, DENIED, BLOCKED }

private const val PREFS = "mic_permission"
private const val KEY_DENIED = "denied_before"

/** Opens this app's page in system settings (Permissions > Microphone). */
fun openAppSettings(context: Context) {
    val i = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(i) }
}

@Composable
fun rememberMicPermission(onResult: (Boolean) -> Unit = {}): MicPermissionRequester {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val prefs = remember(context) { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    var dialog by rememberSaveable { mutableStateOf(MicDialog.NONE) }
    val pending = remember { mutableStateOf<(() -> Unit)?>(null) }
    val result by rememberUpdatedState(onResult)

    fun granted() = MicSources.hasPermission(context)
    fun rationale() = (activity as? Activity)?.let {
        ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.RECORD_AUDIO)
    } ?: false
    fun deniedBefore() = prefs.getBoolean(KEY_DENIED, false)

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        when (MicAccess.afterRequest(ok, rationale(), deniedBefore())) {
            MicAccess.Outcome.GRANTED -> {
                prefs.edit { putBoolean(KEY_DENIED, false) }
                pending.value?.invoke()
                pending.value = null
            }
            MicAccess.Outcome.DENIED -> { prefs.edit { putBoolean(KEY_DENIED, true) }; dialog = MicDialog.DENIED }
            MicAccess.Outcome.BLOCKED -> dialog = MicDialog.BLOCKED
        }
        result(ok)
    }
    val launch = { launcher.launch(Manifest.permission.RECORD_AUDIO) }

    val requester = remember(launcher) {
        MicPermissionRequester(
            ask = { onGranted, withRationale ->
                if (granted()) onGranted()
                else {
                    pending.value = onGranted
                    dialog = when {
                        MicAccess.blocked(false, rationale(), deniedBefore()) -> MicDialog.BLOCKED
                        withRationale -> MicDialog.RATIONALE
                        else -> { launch(); MicDialog.NONE }
                    }
                }
            },
            isBlocked = { MicAccess.blocked(granted(), rationale(), deniedBefore()) },
        )
    }

    val close = { dialog = MicDialog.NONE; pending.value = null }
    when (dialog) {
        MicDialog.NONE -> Unit
        MicDialog.RATIONALE -> AlertDialog(
            onDismissRequest = close,
            icon = { Icon(Icons.Rounded.Mic, null) },
            title = { Text(stringResource(R.string.mic_rationale_title)) },
            text = { Text(stringResource(R.string.mic_rationale_body)) },
            confirmButton = { TextButton({ dialog = MicDialog.NONE; launch() }) { Text(stringResource(R.string.mic_rationale_allow)) } },
            dismissButton = { TextButton(close) { Text(stringResource(R.string.mic_not_now)) } },
            containerColor = Tc.Surface2,
        )
        MicDialog.DENIED -> AlertDialog(
            onDismissRequest = close,
            icon = { Icon(Icons.Rounded.MicOff, null) },
            title = { Text(stringResource(R.string.mic_denied_title)) },
            text = { Text(stringResource(R.string.mic_denied_body)) },
            confirmButton = { TextButton({ dialog = MicDialog.NONE; launch() }) { Text(stringResource(R.string.mic_try_again)) } },
            dismissButton = { TextButton(close) { Text(stringResource(R.string.mic_not_now)) } },
            containerColor = Tc.Surface2,
        )
        MicDialog.BLOCKED -> AlertDialog(
            onDismissRequest = close,
            icon = { Icon(Icons.Rounded.MicOff, null) },
            title = { Text(stringResource(R.string.mic_blocked_title)) },
            text = { Text(stringResource(R.string.mic_blocked_body)) },
            confirmButton = { TextButton({ close(); openAppSettings(context) }) { Text(stringResource(R.string.mic_open_settings)) } },
            dismissButton = { TextButton(close) { Text(stringResource(R.string.mic_not_now)) } },
            containerColor = Tc.Surface2,
        )
    }
    return requester
}
