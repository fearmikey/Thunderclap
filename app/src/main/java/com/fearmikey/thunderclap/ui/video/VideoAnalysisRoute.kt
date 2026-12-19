package com.fearmikey.thunderclap.ui.video

import androidx.compose.runtime.Composable

/**
 * Entry point of the video analysis flow (pick video -> detect beep + shots -> edit -> overlay -> export).
 * Contract for the app navigation: call this as a full screen; it calls [onBack] to leave.
 * [parTimesMs] preselects the par used for the overlay's par result (empty = none).
 */
@Composable
fun VideoAnalysisRoute(onBack: () -> Unit, parTimesMs: List<Long> = emptyList()) {
    // Built on the video-analysis branch.
}
