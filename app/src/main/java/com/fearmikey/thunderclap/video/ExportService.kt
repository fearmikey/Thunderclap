package com.fearmikey.thunderclap.video

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.compose.ui.graphics.toArgb
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.fearmikey.thunderclap.R
import com.fearmikey.thunderclap.core.MediaTime
import com.fearmikey.thunderclap.ui.theme.Tc
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** What the export notification shows; written by the ViewModel, read by [ExportService]. */
sealed interface ExportNotice {
    data class Running(val percent: Int, val etaMs: Long?) : ExportNotice
    data object Saving : ExportNotice
    data class Saved(val uri: Uri) : ExportNotice
    data object Failed : ExportNotice
    /** Cancelled, or the screen was left: the notification goes away. */
    data object Gone : ExportNotice
}

/** Link between the export (ViewModel) and its notification (service). */
object ExportNotifier {
    val notice = MutableStateFlow<ExportNotice>(ExportNotice.Gone)

    /** Called on the main thread when "Cancel" is tapped in the notification. */
    @Volatile var onCancel: (() -> Unit)? = null

    /** The video screen is visible: no "saved" notification, the screen shows the result. */
    @Volatile var screenVisible: Boolean = true
}

/**
 * Foreground service for the minutes an export takes: keeps the process alive and un-frozen while
 * the shooter switches apps, shows progress with a Cancel action, and a "Video saved" notification
 * (tap to watch, Share) when it finishes while the app is in the background.
 */
class ExportService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var watch: Job? = null
    private val nm by lazy { getSystemService(NotificationManager::class.java) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            Handler(Looper.getMainLooper()).post { ExportNotifier.onCancel?.invoke() }
            return START_NOT_STICKY
        }
        ensureChannel()
        val first = (ExportNotifier.notice.value as? ExportNotice.Running) ?: ExportNotice.Running(0, null)
        val type = if (Build.VERSION.SDK_INT >= 35) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
        else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        try {
            startForeground(ID_PROGRESS, progress(first), type)
        } catch (e: Exception) {
            // Not allowed right now (e.g. started from the background): the export still runs.
            stopSelf()
            return START_NOT_STICKY
        }
        if (watch == null) watch = scope.launch {
            ExportNotifier.notice.collect { n ->
                when (n) {
                    is ExportNotice.Running -> nm.notify(ID_PROGRESS, progress(n))
                    ExportNotice.Saving -> nm.notify(ID_PROGRESS, progress(null))
                    is ExportNotice.Saved -> finish(if (ExportNotifier.screenVisible) null else saved(n.uri))
                    ExportNotice.Failed -> finish(if (ExportNotifier.screenVisible) null else failed())
                    ExportNotice.Gone -> finish(null)
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun finish(done: Notification?) {
        stopForeground(STOP_FOREGROUND_REMOVE)
        if (done != null) nm.notify(ID_DONE, done)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun ensureChannel() {
        if (nm.getNotificationChannel(CHANNEL) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.video_notif_channel), NotificationManager.IMPORTANCE_LOW).apply {
                description = getString(R.string.video_notif_channel_desc)
            },
        )
    }

    private fun base() = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_notify_video)
        .setColor(Tc.Live.toArgb())
        .setContentIntent(openApp())

    /** [n] null = saving (indeterminate). */
    private fun progress(n: ExportNotice.Running?): Notification = base()
        .setContentTitle(getString(if (n == null) R.string.video_saving else R.string.video_notif_rendering))
        .setContentText(
            when {
                n == null -> null
                n.etaMs != null -> getString(R.string.video_notif_progress_eta, n.percent, MediaTime.whole(n.etaMs + 999))
                else -> getString(R.string.video_notif_progress, n.percent)
            },
        )
        .setProgress(100, n?.percent ?: 0, n == null)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setSilent(true)
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        .apply {
            if (n != null) addAction(0, getString(R.string.video_cancel_export), cancelIntent())
        }
        .build()

    private fun saved(uri: Uri): Notification {
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        val share = Intent.createChooser(VideoShare.sendIntent(uri), getString(R.string.video_share))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return base()
            .setContentTitle(getString(R.string.video_notif_saved))
            .setContentText(getString(R.string.video_notif_saved_body))
            .setContentIntent(PendingIntent.getActivity(this, 1, view, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .addAction(0, getString(R.string.video_share), PendingIntent.getActivity(this, 2, share, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .setAutoCancel(true)
            .build()
    }

    private fun failed(): Notification = base()
        .setContentTitle(getString(R.string.video_export_failed))
        .setContentText(getString(R.string.video_notif_failed_body))
        .setAutoCancel(true)
        .build()

    private fun openApp(): PendingIntent? {
        val launch = packageManager.getLaunchIntentForPackage(packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        } ?: return null
        return PendingIntent.getActivity(this, 0, launch, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun cancelIntent(): PendingIntent = PendingIntent.getService(
        this, 3, Intent(this, ExportService::class.java).setAction(ACTION_CANCEL),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        private const val CHANNEL = "video_export"
        private const val ID_PROGRESS = 4201
        private const val ID_DONE = 4202
        private const val ACTION_CANCEL = "com.fearmikey.thunderclap.video.CANCEL_EXPORT"

        /** Call when an export starts (from the foreground, as the user tapped Export). */
        fun start(context: Context) {
            runCatching { ContextCompat.startForegroundService(context, Intent(context, ExportService::class.java)) }
        }

        /** Clears a "saved" notification (the user is looking at the result already). */
        fun clearDone(context: Context) {
            context.getSystemService(NotificationManager::class.java)?.cancel(ID_DONE)
        }
    }
}

/** Share sheet for an exported video. */
object VideoShare {
    fun sendIntent(uri: Uri): Intent = Intent(Intent.ACTION_SEND)
        .setType("video/mp4")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

    fun share(context: Context, uri: Uri) {
        val chooser = Intent.createChooser(sendIntent(uri), context.getString(R.string.video_share))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(chooser) }
    }

    /** Opens the video in the gallery app in its own task (Back and the launcher return to Thunderclap). */
    fun open(context: Context, uri: Uri) {
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(i) }
    }
}
