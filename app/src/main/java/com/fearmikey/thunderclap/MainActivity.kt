package com.fearmikey.thunderclap

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.fearmikey.thunderclap.audio.MicSources
import com.fearmikey.thunderclap.timer.TimerViewModel
import com.fearmikey.thunderclap.ui.nav.AppNav
import com.fearmikey.thunderclap.ui.theme.ThunderclapTheme

class MainActivity : ComponentActivity() {
    private val vm: TimerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        // The UI is always dark, so the system bar icons must be light even when the phone is in light mode.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        handleDebugExtras(intent)
        setContent {
            ThunderclapTheme {
                Surface(Modifier.fillMaxSize()) { AppNav(vm) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDebugExtras(intent)
    }

    /**
     * Leaving the app (Home, another app, screen off) stops a running string and pauses auto reps instead of
     * timing and beeping unseen with no way back; rotation and other configuration changes don't count.
     */
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) vm.onLeftScreen()
    }

    /** Debug builds: `--ez debug_file_mic true|false` switches the mic to files/mic.pcm (emulator testing). */
    private fun handleDebugExtras(i: Intent?) {
        if (i == null || !MicSources.isDebuggable(this) || !i.hasExtra(EXTRA_FILE_MIC)) return
        vm.setDebugFileMic(i.getBooleanExtra(EXTRA_FILE_MIC, false))
    }

    companion object { const val EXTRA_FILE_MIC = "debug_file_mic" }
}
