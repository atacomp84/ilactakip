package com.ilactakip.app

import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(Alarms.CHANNEL, "İlaç alarmı", NotificationManager.IMPORTANCE_HIGH).apply {
                // Sesi ve titreşimi RingService verir; telefonun bildirim sesi ayarına bağlı kalmaz.
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(Alarms.BACKUP, "İlaç alarmı (yedek)", NotificationManager.IMPORTANCE_HIGH).apply {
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
        Health.noticeLostAlarm(this)
        WatchJob.schedule(this)
    }
}

object Alarms {
    const val CHANNEL = "alarm2"
    const val BACKUP = "alarm"
    const val MISSED = "missed"
    /** Her çalışta diğeri kullanılır: güncellenen bildirim ekranı açmaz, yeni bildirim açar. */
    private val RING_IDS = listOf(1, 4)
    private var ringId = RING_IDS[0]
    private const val MISSED_ID = 2
    private const val WAITING_ID = 3
    const val RING_FOR = 3 * Engine.MINUTE
    const val TEST = "com.ilactakip.app.TEST"
    const val SECOND = "com.ilactakip.app.SECOND"
    private const val TEST_TEXT = "Deneme alarmı"

    // CLEAR_TASK: cevapsız kalmış eski alarm ekranı yeniden kullanılmasın; yeni ekran telefonu uyandırsın.
    private fun activity(c: Context, cls: Class<*>) = PendingIntent.getActivity(
        c, 0, Intent(c, cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    /** Kurulu alarmın kaydı. null: sistemde böyle bir alarm yok. */
    fun existing(c: Context): PendingIntent? = PendingIntent.getBroadcast(
        c, 0, Intent(c, AlarmReceiver::class.java), PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
    )

    private fun set(c: Context, at: Long, pi: PendingIntent) {
        val am = c.getSystemService(AlarmManager::class.java)
        try {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(at, activity(c, MainActivity::class.java)), pi)
        } catch (e: SecurityException) {
            // Kesin alarm izni kapalı: ana ekran uyarı gösterir, bu arada yaklaşık alarm kurulur.
            Log.add(c, "Kesin alarm izni yok")
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    fun next(c: Context): Long? = Store.get(c).let {
        Engine.next(it.medicines, it.taken, it.nags, System.currentTimeMillis(), ZoneId.systemDefault())
    }

    /** Asıl alarm uygulamaya ulaşmazsa bir dakika sonra çalan ikinci alarm; ulaştıysa sessizce geçer. */
    private fun second(c: Context, flags: Int): PendingIntent? = PendingIntent.getBroadcast(
        c, 2, Intent(c, AlarmReceiver::class.java).setAction(SECOND), flags or PendingIntent.FLAG_IMMUTABLE
    )

    /** Sıradaki alarmı ve yedeğini kurar. İlaç bilgisi her değiştiğinde çağrılır. */
    @Synchronized fun arm(c: Context) {
        val next = next(c)
        if (next == null) {
            listOfNotNull(existing(c), second(c, PendingIntent.FLAG_NO_CREATE))
                .forEach { c.getSystemService(AlarmManager::class.java).cancel(it); it.cancel() }
        } else {
            val at = maxOf(next, System.currentTimeMillis() + 500)
            set(c, at, PendingIntent.getBroadcast(
                c, 0, Intent(c, AlarmReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            ))
            set(c, at + Engine.MINUTE, second(c, PendingIntent.FLAG_UPDATE_CURRENT)!!)
        }
        Health.armed(c, next ?: 0)
    }

    fun ringing(c: Context): List<Dose> {
        val s = Store.get(c)
        return Engine.ringing(s.medicines, s.taken, s.nags, System.currentTimeMillis(), ZoneId.systemDefault())
    }

    /** Vakti gelenleri çalar. Aynı doz için birden çok kez çağrılması zararsızdır. */
    @Synchronized fun fire(c: Context, source: String) {
        val s = Store.get(c)
        val now = System.currentTimeMillis()
        val due = Engine.due(s.medicines, s.taken, s.nags, now, ZoneId.systemDefault())
        if (due.isNotEmpty()) s.setNags(due.associate { it.key to Nag(now) })
        // Önce sıradaki kurulur: aşağıda bir hata çıksa bile zincir kopmaz.
        arm(c)
        val (last, ring) = due.partition { now >= it.until }
        if (due.isNotEmpty()) Log.add(c, "$source: " + due.joinToString { clock(it.minute) } +
            if (ring.isEmpty()) " alınmadı sayıldı" else " çalıyor")
        if (ring.isNotEmpty()) { Health.testOver(c); ring(c, names(ring)) }
        if (last.isNotEmpty()) {
            if (ringing(c).isEmpty()) silence(c)
            show(c, MISSED_ID, NotificationCompat.Builder(c, MISSED).setSmallIcon(R.drawable.ic_pill)
                .setContentTitle("Alınmadı görünüyor").setContentText(names(last))
                .setContentIntent(activity(c, MainActivity::class.java)).setAutoCancel(true).build())
        }
    }

    private fun show(c: Context, id: Int, n: Notification) = try {
        c.getSystemService(NotificationManager::class.java).notify(id, n)
    } catch (e: RuntimeException) {
        Log.add(c, "Bildirim gösterilemedi: ${e.javaClass.simpleName}")
    }

    private fun ring(c: Context, text: String) {
        Health.rang(c)
        c.getSystemService(NotificationManager::class.java).cancel(WAITING_ID)
        try {
            ContextCompat.startForegroundService(c, Intent(c, RingService::class.java).putExtra("text", text))
        } catch (e: RuntimeException) {
            Log.add(c, "Alarm servisi başlamadı: ${e.javaClass.simpleName}")
            ringByNotification(c, text)
        }
    }

    fun newRingId(): Int = RING_IDS.first { it != ringId }.also { ringId = it }

    fun alarmNotification(c: Context, text: String, channel: String): NotificationCompat.Builder {
        val open = activity(c, AlarmActivity::class.java)
        return NotificationCompat.Builder(c, channel).setSmallIcon(R.drawable.ic_pill)
            .setContentTitle("İlaç vakti").setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_MAX).setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setOngoing(true).setContentIntent(open).setFullScreenIntent(open, true)
    }

    /** Servis çalışamazsa sesi bildirimin kendisi verir. */
    fun ringByNotification(c: Context, text: String) {
        val n = alarmNotification(c, text, BACKUP).setTimeoutAfter(RING_FOR).build()
        n.flags = n.flags or Notification.FLAG_INSISTENT
        RING_IDS.forEach { c.getSystemService(NotificationManager::class.java).cancel(it) }
        show(c, newRingId(), n)
    }

    /** Ses sustu ama ilaç alınmadı: sessiz bir bildirim ekranda kalır. */
    fun waiting(c: Context, text: String) {
        if (ringing(c).isEmpty()) return
        show(c, WAITING_ID, NotificationCompat.Builder(c, MISSED).setSmallIcon(R.drawable.ic_pill)
            .setContentTitle("İlaç henüz alınmadı").setContentText(text).setSilent(true).setOngoing(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(activity(c, AlarmActivity::class.java)).build())
    }

    private fun names(d: List<Dose>) = d.joinToString(", ") { "${clock(it.minute)} ${it.medicine.name}" }

    private fun silence(c: Context) {
        c.stopService(Intent(c, RingService::class.java))
        val nm = c.getSystemService(NotificationManager::class.java)
        (RING_IDS + WAITING_ID).forEach { nm.cancel(it) }
    }

    fun setTaken(c: Context, d: Dose, value: Boolean) {
        Store.get(c).setTaken(d, value)
        Log.add(c, clock(d.minute) + if (value) " alındı" else " geri alındı")
        changed(c)
    }

    fun changed(c: Context) {
        if (ringing(c).isEmpty()) silence(c)
        arm(c)
    }

    fun snooze(c: Context) {
        val now = System.currentTimeMillis()
        Store.get(c).setNags(ringing(c).associate { it.key to Nag(now, Engine.SNOOZE) })
        Log.add(c, "10 dakika ertelendi")
        silence(c)
        arm(c)
    }

    /** Gerçek alarmla aynı yoldan geçen deneme alarmı. */
    fun startTest(c: Context) {
        set(c, System.currentTimeMillis() + Engine.MINUTE, PendingIntent.getBroadcast(
            c, 1, Intent(c, AlarmReceiver::class.java).setAction(TEST),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        ))
        Log.add(c, "Deneme alarmı kuruldu")
    }

    fun fireTest(c: Context) {
        Health.testRang(c)
        Log.add(c, "Deneme alarmı çalıyor")
        ring(c, TEST_TEXT)
    }

    fun finishTest(c: Context) {
        Health.testHeard(c)
        Log.add(c, "Deneme alarmı duyuldu")
        silence(c)
    }
}

fun clock(minute: Int) = "%02d:%02d".format(minute / 60, minute % 60)

fun moment(at: Long): String =
    Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd.MM HH:mm"))

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) = when (i.action) {
        Alarms.TEST -> Alarms.fireTest(c)
        Alarms.SECOND -> Alarms.fire(c, "İkinci alarm")
        else -> Alarms.fire(c, "Alarm")
    }
}

/** Telefon yeniden açılınca, saat değişince veya uygulama güncellenince alarmı yeniden kurar. */
class RestartReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        Log.add(c, "Yeniden kuruldu: ${i.action?.substringAfterLast('.')}")
        // Saat değişince geçmişte kalan dozlar "çalmadı" sayılmasın.
        if (i.action != Intent.ACTION_TIME_CHANGED && i.action != Intent.ACTION_TIMEZONE_CHANGED) Health.noticeMissed(c)
        Alarms.arm(c)
    }
}

/** Yedek kontrol: alarm herhangi bir nedenle silinmiş ya da gecikmişse yakalar. */
class WatchJob : JobService() {
    override fun onStartJob(p: JobParameters): Boolean {
        Alarms.fire(this, "Yedek kontrol")
        return false
    }

    override fun onStopJob(p: JobParameters) = false

    companion object {
        fun schedule(c: Context) {
            val js = c.getSystemService(JobScheduler::class.java)
            if (js.getPendingJob(1) != null) return
            js.schedule(JobInfo.Builder(1, ComponentName(c, WatchJob::class.java))
                .setPeriodic(15 * Engine.MINUTE).setPersisted(true).build())
        }
    }
}
