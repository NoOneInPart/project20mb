package com.betsuni.proj20mb.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.media3.common.util.UnstableApi
import com.betsuni.proj20mb.MainActivity
import com.betsuni.proj20mb.R
import com.betsuni.proj20mb.media.CompressionCoordinator
import com.betsuni.proj20mb.media.CompressionRunner
import com.betsuni.proj20mb.model.CompressionJobState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
class CompressionService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var runner: CompressionRunner? = null
    private var activeJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                runner?.cancel()
                return START_NOT_STICKY
            }

            ACTION_START -> {
                val request = CompressionCoordinator.pendingRequest
                if (request == null) {
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                if (activeJob?.isActive == true) {
                    return START_NOT_STICKY
                }

                startAsForeground(buildProgressNotification("Preparing compression…", 0))
                val newRunner = CompressionRunner(applicationContext)
                runner = newRunner

                activeJob = serviceScope.launch {
                    val resultState = newRunner.run(request) { jobState ->
                        CompressionCoordinator.updateState(jobState)
                        if (jobState is CompressionJobState.Encoding) {
                            updateNotification(
                                buildProgressNotification(
                                    title = jobState.statusText,
                                    progress = jobState.progressPercent
                                )
                            )
                        }
                    }
                    CompressionCoordinator.updateState(resultState)
                    runner = null
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    postCompletionNotification(resultState)
                    stopSelf(startId)
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        runner?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startAsForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Video Compression",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Shows progress while shrinking video clips"
        }
        manager.createNotificationChannel(channel)
    }

    private fun updateNotification(notification: Notification) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, notification)
    }

    private fun postCompletionNotification(state: CompressionJobState) {
        val contentText = when (state) {
            is CompressionJobState.Completed -> "Ready to share: ${state.result.outputFileName}"
            is CompressionJobState.Failed -> if (state.cancelled) return else state.message
            else -> return
        }
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(
                if (state is CompressionJobState.Completed) "Compression complete" else "Compression failed"
            )
            .setContentText(contentText)
            .setAutoCancel(true)
            .setContentIntent(openAppPendingIntent())
            .build()
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID + 1, notification)
    }

    private fun buildProgressNotification(title: String, progress: Int): Notification {
        val cancelIntent = Intent(this, CompressionService::class.java).apply {
            action = ACTION_CANCEL
        }
        val cancelPendingIntent = PendingIntent.getService(
            this,
            1,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(if (progress > 0) "$progress%" else "Starting encoder…")
            .setProgress(100, progress, progress == 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppPendingIntent())
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelPendingIntent)
            .build()
    }

    private fun openAppPendingIntent(): PendingIntent {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        private const val CHANNEL_ID = "compression_progress"
        private const val NOTIFICATION_ID = 2001
        const val ACTION_START = "com.betsuni.proj20mb.action.START"
        const val ACTION_CANCEL = "com.betsuni.proj20mb.action.CANCEL"

        fun start(context: Context) {
            val intent = Intent(context, CompressionService::class.java).apply {
                action = ACTION_START
            }
            context.startForegroundService(intent)
        }

        fun cancel(context: Context) {
            val intent = Intent(context, CompressionService::class.java).apply {
                action = ACTION_CANCEL
            }
            context.startService(intent)
        }
    }
}
