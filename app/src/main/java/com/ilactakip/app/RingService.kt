package com.ilactakip.app

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import androidx.core.app.ServiceCompat

/** Alarm sesini ve titreşimi verir; üç dakika sonra ya da "Aldım" denince susar. */
class RingService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var tone: ToneGenerator? = null
    private var wake: PowerManager.WakeLock? = null
    private var oldVolume: Int? = null
    private var raisedTo = 0
    private var text = ""

    override fun onBind(i: Intent?) = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        text = i?.getStringExtra("text") ?: text
        try {
            ServiceCompat.startForeground(this, Alarms.newRingId(), Alarms.alarmNotification(this, text, Alarms.CHANNEL).build(),
                if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED else 0)
        } catch (e: RuntimeException) {
            Log.add(this, "Alarm servisi açılamadı: ${e.javaClass.simpleName}")
            Alarms.ringByNotification(this, text)
            stopSelf()
            return START_NOT_STICKY
        }
        if (wake == null) wake = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ilactakip:alarm").apply { acquire(Alarms.RING_FOR + 10_000) }
        stopSound()
        raiseVolume()
        startSound()
        vibrate()
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({
            Log.add(this, "Ses üç dakika çaldı, cevap yok")
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            Alarms.waiting(this, text)
            stopSelf()
        }, Alarms.RING_FOR)
        return START_NOT_STICKY
    }

    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()

    private fun startSound() {
        val sounds = listOf(RingtoneManager.TYPE_ALARM, RingtoneManager.TYPE_RINGTONE, RingtoneManager.TYPE_NOTIFICATION)
            .mapNotNull<Int, Uri> { RingtoneManager.getActualDefaultRingtoneUri(this, it) } +
            // Telefonun kilidi henüz açılmamışken yalnızca bu adres okunabilir.
            Settings.System.DEFAULT_ALARM_ALERT_URI
        for (uri in sounds) {
            val p = MediaPlayer()
            try {
                p.setAudioAttributes(attributes)
                p.setDataSource(this, uri)
                p.isLooping = true
                p.prepare()
                p.start()
                player = p
                Log.add(this, "Ses başladı")
                return
            } catch (e: Exception) {
                p.release()
            }
        }
        // Telefonda çalınabilen zil sesi yoksa bip sesi.
        try {
            tone = ToneGenerator(AudioManager.STREAM_ALARM, ToneGenerator.MAX_VOLUME)
                .apply { startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, Alarms.RING_FOR.toInt()) }
            Log.add(this, "Bip sesi başladı")
        } catch (e: RuntimeException) {
            Log.add(this, "Ses başlamadı: ${e.javaClass.simpleName}")
        }
    }

    /** Alarm sesi kısıksa çalarken yükseltir, susunca eski haline getirir. */
    private fun raiseVolume() {
        val am = getSystemService(AudioManager::class.java)
        val now = am.getStreamVolume(AudioManager.STREAM_ALARM)
        val want = (am.getStreamMaxVolume(AudioManager.STREAM_ALARM) * 7 + 9) / 10
        if (now >= want) return
        try {
            am.setStreamVolume(AudioManager.STREAM_ALARM, want, 0)
            if (oldVolume == null) oldVolume = now
            raisedTo = want
        } catch (e: SecurityException) {
            Log.add(this, "Ses yükseltilemedi")
        }
    }

    @Suppress("DEPRECATION")
    private fun vibrator() = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator

    @Suppress("DEPRECATION")
    private fun vibrate() =
        vibrator().vibrate(VibrationEffect.createWaveform(longArrayOf(0, 800, 600), 0), attributes)

    private fun stopSound() {
        player?.release(); player = null
        tone?.release(); tone = null
        vibrator().cancel()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        stopSound()
        val am = getSystemService(AudioManager::class.java)
        oldVolume?.let { old ->
            // Kullanıcı çalarken sesi kendisi değiştirdiyse dokunulmaz.
            if (am.getStreamVolume(AudioManager.STREAM_ALARM) == raisedTo) try {
                am.setStreamVolume(AudioManager.STREAM_ALARM, old, 0)
            } catch (_: SecurityException) {}
        }
        wake?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }
}
