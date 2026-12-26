package com.example.services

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
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.SananApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Persistent foreground service (foregroundServiceType="microphone") with clean PARTIAL_WAKE_LOCK
 * management so SANAN stays alive when the screen is locked and exposes an instant wake action.
 */
class SananForegroundService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                releaseWakeLock()
                controller.stopBackgroundListening()
                // Remember the choice so opening the app does not restart listening.
                CoroutineScope(Dispatchers.IO).launch {
                    val prefs = (application as SananApplication).container.preferencesRepository
                    prefs.setForegroundServiceEnabled(false)
                    prefs.setWakeWordEnabled(false)
                }
                ServiceStateBus.setRunning(false)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_PAUSE -> {
                releaseWakeLock()
                ServiceStateBus.setPaused(true)
                updateNotification(isPaused = true, isListening = false)
                return START_NOT_STICKY
            }
            ACTION_RESUME -> {
                acquireWakeLock()
                ServiceStateBus.setPaused(false)
                updateNotification(isPaused = false, isListening = false)
                return START_NOT_STICKY
            }
            ACTION_SET_LISTENING -> {
                val listening = intent.getBooleanExtra(EXTRA_IS_LISTENING, false)
                ServiceStateBus.setMicCapturing(listening)
                updateNotification(isPaused = ServiceStateBus.isPaused.value, isListening = listening)
                return START_NOT_STICKY
            }
        }

        val notification = buildNotification(isPaused = false, isListening = false)
        // Android refuses a microphone service that is not started from a visible screen.
        val started = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }.isSuccess
        if (!started) {
            stopSelf()
            return START_NOT_STICKY
        }
        acquireWakeLock()
        ServiceStateBus.setRunning(true)
        ServiceStateBus.setPaused(false)
        controller.startBackgroundListening()
        return START_NOT_STICKY
    }

    private val controller
        get() = (application as SananApplication).container.controller

    override fun onDestroy() {
        controller.stopBackgroundListening()
        releaseWakeLock()
        ServiceStateBus.setRunning(false)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(PowerManager::class.java) ?: return
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SANAN::VoiceStandbyWakeLock").apply {
            setReferenceCounted(false)
            acquire(12 * 60 * 60 * 1000L) // Capped; released on pause and stop
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.fgs_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.fgs_channel_description)
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    private fun updateNotification(isPaused: Boolean, isListening: Boolean) {
        val manager = getSystemService(NotificationManager::class.java)
        manager?.notify(NOTIFICATION_ID, buildNotification(isPaused, isListening))
    }

    private fun buildNotification(isPaused: Boolean, isListening: Boolean): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            putExtra(EXTRA_WAKE_VOICE, true)
        }
        val openAppPending = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val toggleActionIntent = Intent(this, SananForegroundService::class.java).apply {
            action = if (isPaused) ACTION_RESUME else ACTION_PAUSE
        }
        val toggleActionPending = PendingIntent.getService(
            this,
            1,
            toggleActionIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, SananForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            2,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = when {
            isPaused -> getString(R.string.fgs_title_paused)
            isListening -> getString(R.string.fgs_title_listening)
            else -> getString(R.string.fgs_title_standby)
        }
        val text = when {
            isPaused -> getString(R.string.fgs_text_paused)
            isListening -> getString(R.string.fgs_text_listening)
            else -> getString(R.string.fgs_text_standby)
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openAppPending)
            .addAction(0, "تحدث الآن", openAppPending)
            .addAction(
                0,
                if (isPaused) getString(R.string.fgs_action_resume) else getString(R.string.fgs_action_pause),
                toggleActionPending
            )
            .addAction(0, getString(R.string.fgs_action_stop), stopPending)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "sanan_foreground_mic_channel"
        private const val NOTIFICATION_ID = 4109
        const val ACTION_START = "com.example.sanan.ACTION_START_FGS"
        const val ACTION_PAUSE = "com.example.sanan.ACTION_PAUSE_FGS"
        const val ACTION_RESUME = "com.example.sanan.ACTION_RESUME_FGS"
        const val ACTION_STOP = "com.example.sanan.ACTION_STOP_FGS"
        const val ACTION_SET_LISTENING = "com.example.sanan.ACTION_SET_LISTENING"
        const val EXTRA_IS_LISTENING = "extra_is_listening"
        const val EXTRA_WAKE_VOICE = "extra_wake_voice"

        fun start(context: Context) {
            val intent = Intent(context, SananForegroundService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            if (!ServiceStateBus.isRunning.value) return
            val intent = Intent(context, SananForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }

        fun notifyListening(context: Context, isListening: Boolean) {
            if (!ServiceStateBus.isRunning.value) return
            val intent = Intent(context, SananForegroundService::class.java).apply {
                action = ACTION_SET_LISTENING
                putExtra(EXTRA_IS_LISTENING, isListening)
            }
            context.startService(intent)
        }
    }
}
