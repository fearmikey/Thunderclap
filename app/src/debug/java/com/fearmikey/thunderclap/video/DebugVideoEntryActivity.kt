package com.fearmikey.thunderclap.video

import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.fearmikey.thunderclap.ui.theme.ThunderclapTheme
import com.fearmikey.thunderclap.ui.video.VideoAnalysisRoute

/**
 * Debug-only entry to the video analysis screen, until the app navigation links it:
 * `adb shell am start -n com.fearmikey.thunderclap/.video.DebugVideoEntryActivity --es par 2.00`
 * (`par`: optional comma-separated par times in seconds).
 */
class DebugVideoEntryActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        val par = intent.getStringExtra("par").orEmpty().split(',')
            .mapNotNull { it.trim().toDoubleOrNull() }
            .map { Math.round(it * 1000) }
        setContent {
            ThunderclapTheme {
                VideoAnalysisRoute(onBack = { finish() }, parTimesMs = par)
            }
        }
    }
}
