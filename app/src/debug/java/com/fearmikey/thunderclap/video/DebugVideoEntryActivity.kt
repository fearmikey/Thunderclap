package com.fearmikey.thunderclap.video

import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModelProvider
import com.fearmikey.thunderclap.ui.theme.ThunderclapTheme
import com.fearmikey.thunderclap.ui.video.VideoAnalysisRoute

/**
 * Debug-only entry to the video analysis screen:
 * `adb shell am start -n com.fearmikey.thunderclap/.video.DebugVideoEntryActivity --es par 2.00`
 * (`par`: optional comma-separated par times in seconds). `--es uri <uri>` opens that clip instead
 * of the photo picker, e.g. a test clip copied into the app's files with `run-as`:
 * `--es uri file:///data/user/0/com.fearmikey.thunderclap/files/clip.mp4`.
 */
class DebugVideoEntryActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        val par = intent.getStringExtra("par").orEmpty().split(',')
            .mapNotNull { it.trim().toDoubleOrNull() }
            .map { Math.round(it * 1000) }
        val uri = intent.getStringExtra("uri")?.let(Uri::parse)
        if (uri != null && savedInstanceState == null) {
            // The same activity-scoped ViewModel the route picks up, so the picker never opens.
            ViewModelProvider(this)[VideoAnalysisViewModel::class.java].open(uri)
        }
        setContent {
            ThunderclapTheme {
                VideoAnalysisRoute(onBack = { finish() }, parTimesMs = par)
            }
        }
    }
}
