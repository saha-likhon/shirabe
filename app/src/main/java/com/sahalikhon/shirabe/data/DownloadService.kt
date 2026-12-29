package com.sahalikhon.shirabe.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.Manifest
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.sahalikhon.shirabe.MainActivity
import com.sahalikhon.shirabe.R
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground service that keeps offline downloads alive while the app
 * is backgrounded. [DownloadManager] starts it when a transfer
 * actually begins and stops it when no download jobs remain; the
 * service also stops itself once nothing is in "Downloading" state
 * (progress empty, or only Paused/Failed entries left), so it can
 * never hold a foreground slot for a dead transfer.
 *
 * START_NOT_STICKY on purpose: if the process dies there is no
 * transfer left to protect — pending downloads are persisted and
 * [DownloadManager.resumePending] restarts them on next app launch.
 *
 * Note: dataSync foreground services have a runtime cap on newer
 * Android (6h per 24h on Android 15+); a download stopped by that
 * cap is recovered by the same pending-resume path.
 */
class DownloadService : Service() {

    // Supervisor + handler: a notification update failure must never
    // crash the process (same rule as PlaybackService).
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, error ->
            android.util.Log.w("ShirabeDownloads", "download service job failed", error)
        },
    )

    override fun onCreate() {
        super.onCreate()
        createChannel()
        // Must be foreground within ~5s of startForegroundService().
        startForegroundCompat(buildNotification(activeProgress()))
        scope.launch {
            DownloadManager.progress.collect { progress ->
                val active = progress.values.firstOrNull { it.state == "Downloading" }
                if (active == null) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else {
                    // POST_NOTIFICATIONS is a runtime permission on
                    // Android 13+; the foreground-service notification
                    // itself is exempt, this progress update is not.
                    if (Build.VERSION.SDK_INT < 33 ||
                        ContextCompat.checkSelfPermission(
                            this@DownloadService,
                            Manifest.permission.POST_NOTIFICATIONS,
                        ) == PackageManager.PERMISSION_GRANTED
                    ) {
                        val manager =
                            getSystemService(NotificationManager::class.java)
                        manager?.notify(
                            NOTIFICATION_ID,
                            buildNotification(active),
                        )
                    }
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Already running and startForegroundService() called again
        // (second download): re-assert foreground within the timeout
        // or Android kills the process.
        startForegroundCompat(buildNotification(activeProgress()))
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /**
     * Android 15+ dataSync foreground-service time cap: the system
     * tells us to stop instead of killing the process. Pending
     * downloads are persisted, so they resume on next launch / Wi-Fi.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf(startId)
    }

    @Deprecated("Pre-API-35 timeout callback")
    override fun onTimeout(startId: Int) {
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf(startId)
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun activeProgress(): DownloadManager.Progress? =
        DownloadManager.progress.value.values.firstOrNull { it.state == "Downloading" }

    private fun startForegroundCompat(notification: Notification) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Downloads",
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
    }

    @Suppress("DEPRECATION") // Notification.Builder(Context) pre-API 26
    private fun buildNotification(active: DownloadManager.Progress?): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            Notification.Builder(this)
        }
        val title = active?.title?.takeIf { it.isNotBlank() }
        return builder
            .setContentTitle("Downloading")
            .setContentText(
                if (active == null) {
                    "Preparing download…"
                } else {
                    listOfNotNull(title, "${active.percent}%").joinToString(" · ")
                },
            )
            .setSmallIcon(R.drawable.ic_notification)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    this,
                    0,
                    Intent(this, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            .apply {
                if (active != null) {
                    setProgress(100, active.percent.coerceIn(0, 100), false)
                }
            }
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "downloads"
        const val NOTIFICATION_ID = 1002

        fun start(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, DownloadService::class.java),
                )
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, DownloadService::class.java))
            }
        }
    }
}
