package com.hapuya.android.ai

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import com.hapuya.android.Graph
import com.hapuya.android.MainActivity
import com.hapuya.android.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Downloads the offline AI model (2.6 GB) with a progress notification, so it keeps
 * going while the user does other things. It resumes a partial file, and the file is
 * used only after its SHA-256 matches the pinned value.
 */
class ModelDownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val hub = Graph.get(this).ai
        if (intent?.action == STOP) {
            job?.cancel()
            hub.model.value = ModelStore.partFile(this).takeIf { it.exists() }?.let { ModelState.Paused(it.length()) } ?: ModelState.Missing
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(NOTE_ID, note(0, "Starting…"), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (job?.isActive == true) return START_NOT_STICKY
        val wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "hapuya:model").apply { acquire(3 * 60 * 60 * 1000L) }
        job = scope.launch {
            try {
                if (!ModelStore.file(this@ModelDownloadService).exists()) {
                    ModelStore.download(this@ModelDownloadService) { have ->
                        hub.model.value = ModelState.Downloading(have)
                        update((have * 100 / ModelStore.SIZE).toInt(), "Downloading · ${have / 1_000_000} of ${ModelStore.SIZE / 1_000_000} MB")
                    }
                }
                val ok = ModelStore.verify(this@ModelDownloadService) { done ->
                    hub.model.value = ModelState.Checking(done)
                    update((done * 100 / ModelStore.SIZE).toInt(), "Checking the file…")
                }
                if (ok) hub.model.value = ModelState.Ready else {
                    ModelStore.delete(this@ModelDownloadService)
                    hub.model.value = ModelState.Failed("The downloaded file didn't pass its safety check, so it was removed. Please try again.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                hub.model.value = ModelState.Failed("The download stopped (${e.message ?: "connection lost"}). Tap to resume: it carries on from where it stopped.")
            } finally {
                if (wake.isHeld) wake.release()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        job?.cancel()
        super.onDestroy()
    }

    private fun update(pct: Int, text: String) = getSystemService(NotificationManager::class.java).notify(NOTE_ID, note(pct, text))

    private fun note(pct: Int, text: String): Notification {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Offline AI download", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(
            this, 1, Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, "ai").addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_hapuya)
            .setContentTitle("Offline AI for Hapuya")
            .setContentText(text)
            .setProgress(100, pct, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .build()
    }

    companion object {
        private const val CHANNEL = "model_download"
        private const val NOTE_ID = 42
        private const val STOP = "stop"
        fun start(ctx: Context) = ctx.startForegroundService(Intent(ctx, ModelDownloadService::class.java))
        fun stop(ctx: Context) { runCatching { ctx.startService(Intent(ctx, ModelDownloadService::class.java).setAction(STOP)) } }
    }
}
