package com.joy.sleeppause

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.KeyEvent
import java.util.Locale

class SleepService : Service() {

    companion object {
        const val ACTION_START = "com.joy.sleeppause.START"
        const val ACTION_ADD_5 = "com.joy.sleeppause.ADD_5"
        const val ACTION_CANCEL = "com.joy.sleeppause.CANCEL"
        const val EXTRA_MINUTES = "minutes"
        const val EXTRA_FADE = "fade"
        const val BROADCAST_TICK = "com.joy.sleeppause.TICK"

        private const val CHANNEL_ID = "sleeppause_channel"
        private const val NOTIF_ID = 5050

        var isRunning = false
            private set
        var remainingSec = 0
            private set
        var finishedRecently = false
            private set
    }

    private val handler = Handler(Looper.getMainLooper())
    private var wakeLock: PowerManager.WakeLock? = null
    private var fadeEnabled = true
    private var savedVol = -1

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (!isRunning) return
            if (remainingSec <= 0) {
                onTimerFinished()
                return
            }

            if (fadeEnabled && remainingSec <= 10) {
                applyFadeStep(remainingSec)
            }

            updateNotif(formatSec(remainingSec))
            sendTick()
            remainingSec -= 1
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val mins = intent.getIntExtra(EXTRA_MINUTES, 30).coerceIn(1, 360)
                fadeEnabled = intent.getBooleanExtra(EXTRA_FADE, true)
                startTimer(mins * 60)
            }
            ACTION_ADD_5 -> {
                if (isRunning) {
                    remainingSec += 300
                    restoreVolumeIfSaved()
                    updateNotif(formatSec(remainingSec))
                    sendTick()
                }
            }
            ACTION_CANCEL -> {
                stopTimer(finished = false)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun startTimer(totalSec: Int) {
        handler.removeCallbacks(tickRunnable)
        finishedRecently = false
        savedVol = -1
        remainingSec = totalSec
        isRunning = true

        acquireWakeLock(totalSec)
        updateNotif(formatSec(remainingSec))
        sendTick()
        handler.postDelayed(tickRunnable, 1000L)
    }

    private fun applyFadeStep(secLeft: Int) {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (savedVol < 0) {
            savedVol = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        }
        if (savedVol > 0) {
            val target = ((savedVol * secLeft) / 10.0).toInt().coerceAtLeast(0)
            am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
        }
    }

    private fun restoreVolumeIfSaved() {
        if (savedVol >= 0) {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.setStreamVolume(AudioManager.STREAM_MUSIC, savedVol, 0)
            savedVol = -1
        }
    }

    private fun onTimerFinished() {
        pauseAllMedia()
        // Restore volume 1.2s later so next playback isn't muted
        val volToRestore = savedVol
        savedVol = -1
        if (volToRestore >= 0) {
            handler.postDelayed({
                try {
                    val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, volToRestore, 0)
                } catch (_: Exception) {
                }
            }, 1200L)
        }

        stopTimer(finished = true)
        handler.postDelayed({ stopSelf() }, 1500L)
    }

    private fun pauseAllMedia() {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager

        // 1. Request permanent AudioFocus to pause YouTube, Spotify, Light Music (with AudioFocus), etc.
        try {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .build()
            am.requestAudioFocus(req)
        } catch (_: Exception) {
        }

        // 2. Dispatch standard Media Pause key event
        try {
            val now = SystemClock.uptimeMillis()
            am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE, 0))
            am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE, 0))
        } catch (_: Exception) {
        }
    }

    private fun stopTimer(finished: Boolean) {
        handler.removeCallbacks(tickRunnable)
        isRunning = false
        remainingSec = 0
        finishedRecently = finished
        if (!finished) {
            restoreVolumeIfSaved()
        }
        releaseWakeLock()
        stopForeground(STOP_FOREGROUND_REMOVE)
        sendTick()
    }

    private fun acquireWakeLock(totalSec: Int) {
        releaseWakeLock()
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SleepPause::TimerLock").apply {
                acquire((totalSec + 30) * 1000L)
            }
        } catch (_: Exception) {
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Exception) {
        }
        wakeLock = null
    }

    private fun updateNotif(timeText: String) {
        val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val ch = NotificationChannel(CHANNEL_ID, "SleepPause Timer", NotificationManager.IMPORTANCE_LOW)
        mgr.createNotificationChannel(ch)

        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val add5Intent = PendingIntent.getService(
            this, 1,
            Intent(this, SleepService::class.java).setAction(ACTION_ADD_5),
            PendingIntent.FLAG_IMMUTABLE
        )
        val cancelIntent = PendingIntent.getService(
            this, 2,
            Intent(this, SleepService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_IMMUTABLE
        )

        val notif = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("SleepPause চলছে")
            .setContentText("বাকি সময়: $timeText")
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentIntent(openIntent)
            .addAction(Notification.Action.Builder(null, "+৫ মি.", add5Intent).build())
            .addAction(Notification.Action.Builder(null, "বাতিল", cancelIntent).build())
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun sendTick() {
        sendBroadcast(Intent(BROADCAST_TICK).setPackage(packageName))
    }

    private fun formatSec(sec: Int): String {
        val m = sec / 60
        val s = sec % 60
        return String.format(Locale.US, "%02d:%02d", m, s)
    }

    override fun onDestroy() {
        handler.removeCallbacks(tickRunnable)
        releaseWakeLock()
        super.onDestroy()
    }
}
