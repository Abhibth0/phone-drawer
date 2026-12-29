package com.abhishek.phonedrawer.core.transfer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.abhishek.phonedrawer.MainActivity
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.common.Formats
import com.abhishek.phonedrawer.data.transfer.ActiveTransfer
import com.abhishek.phonedrawer.data.transfer.TransferManager
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Keeps the process alive while files are being transferred and shows the progress. */
@AndroidEntryPoint
class TransferService : LifecycleService() {
    @Inject lateinit var transfers: TransferManager

    override fun onCreate() {
        super.onCreate()
        createChannel(this)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        runCatching { ServiceCompat.startForeground(this, ID, build(transfers.active.value), type) }
            .onFailure { stopSelf() }
        lifecycleScope.launch {
            transfers.active.collect { active ->
                if (active == null) {
                    // The next queued job may start immediately, so wait briefly before leaving.
                    delay(700)
                    if (transfers.active.value == null) {
                        ServiceCompat.stopForeground(this@TransferService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                } else {
                    getSystemService(NotificationManager::class.java).notify(ID, build(active))
                    delay(500)
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_PAUSE -> transfers.pause()
            ACTION_RESUME -> transfers.resume()
            ACTION_CANCEL -> transfers.active.value?.let { transfers.cancel(it.jobId) }
        }
        return START_NOT_STICKY
    }

    /** Android 15+ limits data-sync services to six hours a day. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        transfers.interrupt()
        stopSelf()
    }

    private fun build(active: ActiveTransfer?): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).setAction(MainActivity.ACTION_TRANSFERS),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_drawer)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(open)
            // File names are private, so a locked screen only shows that a transfer is running.
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (active == null) return builder.setContentTitle(getString(R.string.transfer_preparing)).build()
        val p = active.progress
        val waiting = active.state == JobState.WAITING
        builder.setContentTitle(
            if (waiting) getString(R.string.transfer_needs_decision) else getString(titleOf(active.type), active.sourceLabel),
        )
        val percent = (p.fraction * 100).toInt()
        builder.setProgress(100, percent, active.state == JobState.SCANNING || p.totalFiles == 0)
        val status = when (active.state) {
            JobState.PAUSED -> getString(R.string.transfer_paused)
            JobState.SCANNING -> getString(R.string.transfer_preparing)
            else -> listOfNotNull(
                "$percent%",
                active.speed.takeIf { it > 0 }?.let { getString(R.string.speed_format, Formats.size(this, it)) },
                active.remainingSeconds?.let { Formats.duration(it * 1000) },
            ).joinToString(" · ")
        }
        builder.setContentText(status)
        if (active.state == JobState.PAUSED) {
            builder.addAction(0, getString(R.string.action_resume), service(ACTION_RESUME, 1))
        } else if (!waiting) {
            builder.addAction(0, getString(R.string.action_pause), service(ACTION_PAUSE, 2))
        }
        builder.addAction(0, getString(R.string.action_cancel), service(ACTION_CANCEL, 3))
        return builder.build()
    }

    private fun service(action: String, code: Int) = PendingIntent.getService(
        this, code, Intent(this, TransferService::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        private const val ID = 41
        const val CHANNEL = "transfers"
        private const val ACTION_PAUSE = "com.abhishek.phonedrawer.PAUSE"
        private const val ACTION_RESUME = "com.abhishek.phonedrawer.RESUME"
        private const val ACTION_CANCEL = "com.abhishek.phonedrawer.CANCEL"

        fun titleOf(type: TransferType) = when (type) {
            TransferType.COPY -> R.string.transfer_copying
            TransferType.MOVE -> R.string.transfer_moving
            TransferType.DELETE -> R.string.transfer_deleting
            TransferType.TRASH -> R.string.transfer_trashing
            TransferType.COMPRESS -> R.string.transfer_compressing
            TransferType.EXTRACT -> R.string.transfer_extracting
        }

        fun createChannel(context: Context) {
            val channel = NotificationChannel(CHANNEL, context.getString(R.string.channel_transfers), NotificationManager.IMPORTANCE_LOW)
            channel.setShowBadge(false)
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }
}
