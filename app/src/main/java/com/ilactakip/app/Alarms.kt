package com.ilactakip.app

import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.provider.Settings
import androidx.core.app.NotificationCompat
import java.time.ZoneId

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(Alarms.CHANNEL, "İlaç alarmı", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(
                    Settings.System.DEFAULT_ALARM_ALERT_URI,
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
                )
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 800, 600, 800, 600)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(Alarms.MISSED, "Alınmayan ilaçlar", NotificationManager.IMPORTANCE_DEFAULT)
        )
    }
}

object Alarms {
    const val CHANNEL = "alarm"
    const val MISSED = "missed"
    private const val RING_ID = 1
    private const val MISSED_ID = 2
    private const val RING_FOR = 3 * Engine.MINUTE

    private fun activity(c: Context, cls: Class<*>) = PendingIntent.getActivity(
        c, 0, Intent(c, cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    /** Sıradaki tek alarmı kurar. İlaç bilgisi her değiştiğinde çağrılır. */
    fun arm(c: Context) {
        val am = c.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(
            c, 0, Intent(c, AlarmReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val s = Store.get(c)
        val now = System.currentTimeMillis()
        val next = Engine.next(s.medicines, s.taken, s.nags, now, ZoneId.systemDefault())
        if (next == null) { am.cancel(pi); return }
        val at = maxOf(next, now + 500)
        try {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(at, activity(c, MainActivity::class.java)), pi)
        } catch (e: SecurityException) {
            // Kesin alarm izni kapalı: ana ekran uyarı gösterir, bu arada yaklaşık alarm kurulur.
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    fun ringing(c: Context): List<Dose> {
        val s = Store.get(c)
        return Engine.ringing(s.medicines, s.taken, s.nags, System.currentTimeMillis(), ZoneId.systemDefault())
    }

    fun fire(c: Context) {
        val s = Store.get(c)
        val now = System.currentTimeMillis()
        val due = Engine.due(s.medicines, s.taken, s.nags, now, ZoneId.systemDefault())
        if (due.isNotEmpty()) {
            s.setNags(due.associate { it.key to Nag(now, (s.nags[it.key]?.count ?: 0) + 1) })
            val (last, ring) = due.partition { s.nags.getValue(it.key).count >= Engine.MAX_RINGS }
            val nm = c.getSystemService(NotificationManager::class.java)
            if (ring.isNotEmpty()) {
                val open = activity(c, AlarmActivity::class.java)
                val n = NotificationCompat.Builder(c, CHANNEL)
                    .setSmallIcon(R.drawable.ic_pill)
                    .setContentTitle("İlaç vakti")
                    .setContentText(names(ring))
                    .setPriority(NotificationCompat.PRIORITY_MAX)
                    .setCategory(NotificationCompat.CATEGORY_ALARM)
                    .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                    .setOngoing(true)
                    .setTimeoutAfter(RING_FOR)
                    .setContentIntent(open)
                    .setFullScreenIntent(open, true)
                    .build()
                n.flags = n.flags or Notification.FLAG_INSISTENT
                nm.notify(RING_ID, n)
            }
            if (last.isNotEmpty()) nm.notify(
                MISSED_ID,
                NotificationCompat.Builder(c, MISSED).setSmallIcon(R.drawable.ic_pill)
                    .setContentTitle("Alınmadı görünüyor").setContentText(names(last))
                    .setContentIntent(activity(c, MainActivity::class.java)).setAutoCancel(true).build()
            )
        }
        arm(c)
    }

    private fun names(d: List<Dose>) = d.joinToString(", ") { "${clock(it.minute)} ${it.medicine.name}" }

    private fun silenceIfDone(c: Context) {
        if (ringing(c).isEmpty()) c.getSystemService(NotificationManager::class.java).cancel(RING_ID)
    }

    fun setTaken(c: Context, d: Dose, value: Boolean) {
        Store.get(c).setTaken(d, value)
        silenceIfDone(c)
        arm(c)
    }

    fun changed(c: Context) {
        silenceIfDone(c)
        arm(c)
    }

    fun snooze(c: Context) {
        val now = System.currentTimeMillis()
        Store.get(c).setNags(ringing(c).associate { it.key to Nag(now, 1) })
        c.getSystemService(NotificationManager::class.java).cancel(RING_ID)
        arm(c)
    }
}

fun clock(minute: Int) = "%02d:%02d".format(minute / 60, minute % 60)

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) = Alarms.fire(c)
}

/** Telefon yeniden açılınca, saat değişince veya uygulama güncellenince alarmı yeniden kurar. */
class RestartReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) = Alarms.arm(c)
}
