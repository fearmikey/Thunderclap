package com.fearmikey.thunderclap

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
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
        enableEdgeToEdge()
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

    /** Debug builds: `--ez debug_file_mic true|false` switches the mic to files/mic.pcm (emulator testing). */
    private fun handleDebugExtras(i: Intent?) {
        if (i == null || !MicSources.isDebuggable(this) || !i.hasExtra(EXTRA_FILE_MIC)) return
        vm.setDebugFileMic(i.getBooleanExtra(EXTRA_FILE_MIC, false))
    }

    companion object { const val EXTRA_FILE_MIC = "debug_file_mic" }
}
