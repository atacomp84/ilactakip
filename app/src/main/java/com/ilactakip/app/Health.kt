package com.ilactakip.app

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.AlarmManager
import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Telefonda tutulan kısa alarm kaydı. İlaç adı yazılmaz. */
object Log {
    private fun file(c: Context) = File(c.alwaysReadable().filesDir, "kayit.txt")

    @Synchronized fun add(c: Context, text: String) {
        try {
            val f = file(c)
            f.appendText(LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM HH:mm:ss")) + "  " + text + "\n")
            if (f.length() > 40_000) f.writeText(f.readLines().takeLast(300).joinToString("\n", postfix = "\n"))
        } catch (_: java.io.IOException) {}
    }

    @Synchronized fun read(c: Context, lines: Int = 200): String =
        file(c).takeIf { it.exists() }?.readLines()?.takeLast(lines)?.joinToString("\n") ?: ""
}

/** [confirm]: telefon bu ayarı güvenilir biçimde bildirmiyor, kullanıcı "Yaptım" diyerek onaylar. */
class Problem(
    val id: String, val title: String, val text: String, val button: String,
    val confirm: Boolean = false, val ops: List<Int> = emptyList(), val fix: (Context) -> Unit
)

/** Alarmın çalmasını engelleyen telefon ayarlarını ve kaçan alarmları bulur. */
@SuppressLint("ApplySharedPref")
object Health {
    private fun prefs(c: Context) = c.alwaysReadable().getSharedPreferences("durum", Context.MODE_PRIVATE)
    /** Yalnızca testler için: Xiaomi sayfalarını başka telefonda da gösterir. */
    var pretendXiaomi = false
    private val xiaomi get() = pretendXiaomi || listOf(Build.MANUFACTURER, Build.BRAND).any { it.lowercase() in setOf("xiaomi", "redmi", "poco") }

    private fun boots(c: Context) = Settings.Global.getInt(c.contentResolver, Settings.Global.BOOT_COUNT, 0)
    private fun updated(c: Context) = c.packageManager.getPackageInfo(c.packageName, 0).lastUpdateTime

    fun armed(c: Context, at: Long) {
        val p = prefs(c)
        if (p.getLong("armed", 0) != at) Log.add(c, if (at == 0L) "Kurulu alarm yok" else "Alarm kuruldu: ${moment(at)}")
        p.edit().putLong("armed", at).putInt("boots", boots(c)).putLong("updated", updated(c)).commit()
    }

    /**
     * Kurulu olması gereken alarm sistemde yoksa telefon uygulamayı zorla durdurmuş demektir.
     * Yeniden başlatma ve güncelleme de alarmı siler ama onlarda [RestartReceiver] yeniden kurar.
     */
    fun noticeLostAlarm(c: Context) {
        val p = prefs(c)
        if (p.getLong("armed", 0) == 0L || p.getInt("boots", 0) != boots(c) || p.getLong("updated", 0) != updated(c)) return
        // Zorla durdurmada bazı sürümler kaydı bırakıp yalnızca alarmı siler; o yüzden sistemin sıradaki alarmına da bakılır.
        val am = c.getSystemService(AlarmManager::class.java)
        val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        val gone = exact && p.getLong("armed", 0).let { at ->
            at > System.currentTimeMillis() + 5_000 && (am.nextAlarmClock?.triggerTime ?: Long.MAX_VALUE) > at + 1_000
        }
        if (Alarms.existing(c) != null && !gone) return
        Log.add(c, "UYARI: kurulu alarm silinmiş, telefon uygulamayı durdurmuş")
        noteLost(c)
    }

    /** Vakti geçtiği halde hiç çalmamış dozları kayda yazar ve ana ekranda gösterir. */
    fun noticeMissed(c: Context) {
        val s = Store.get(c)
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val seen = prefs(c).getStringSet("missedKeys", emptySet())!!
        val missed = (Engine.doses(s.medicines, today.minusDays(1), zone) + Engine.doses(s.medicines, today, zone)).filter {
            it.started && it.at < now - 2 * Engine.MINUTE && it.key !in s.taken && it.key !in s.nags && it.key !in seen
        }
        if (missed.isEmpty()) return
        Log.add(c, "UYARI: çalmamış: " + missed.joinToString { moment(it.at) })
        val e = prefs(c).edit().putStringSet("missedKeys", (seen + missed.map { it.key }).toList().takeLast(60).toSet())
            .putLong("missed", missed.last().at)
        // Telefon açıktı ama alarm çalmadı: uygulama durdurulmuş demektir.
        if (prefs(c).getInt("boots", 0) == boots(c)) e.putLong("lost", now)
        e.commit()
    }

    fun noteLost(c: Context) { prefs(c).edit().putLong("lost", System.currentTimeMillis()).commit() }
    fun missedAt(c: Context): Long? = prefs(c).getLong("missed", 0).takeIf { it > 0 }
    fun forgetMissed(c: Context) { prefs(c).edit().remove("missed").commit() }

    private const val OPENS_WITHIN = 8_000L

    /** Ekran kapalıyken çalan alarmın ekranı kendiliğinden açıp açmadığı izlenir; Xiaomi'nin kilit ekranı izni ancak böyle anlaşılır. */
    fun rang(c: Context, at: Long = System.currentTimeMillis()) {
        val dark = !c.getSystemService(PowerManager::class.java).isInteractive
        prefs(c).edit().putLong("darkRing", if (dark) at else 0).commit()
    }
    fun screenOpened(c: Context) {
        val at = prefs(c).getLong("darkRing", 0)
        if (at > 0 && System.currentTimeMillis() - at < OPENS_WITHIN) prefs(c).edit().putLong("darkRing", 0).commit()
    }
    /** Ekranın açılmadığı son alarm; 0: böyle bir sorun görülmedi. */
    private fun stayedDark(c: Context) =
        prefs(c).getLong("darkRing", 0).takeIf { System.currentTimeMillis() - it > OPENS_WITHIN } ?: 0

    fun testRang(c: Context) { prefs(c).edit().putLong("testAt", System.currentTimeMillis()).commit() }
    /** Deneme sürerken gerçek alarm geldiyse ekranda o görünür. */
    fun testOver(c: Context) { prefs(c).edit().remove("testAt").commit() }
    fun testHeard(c: Context) { prefs(c).edit().remove("testAt").putBoolean("tested", true).commit() }
    fun testRinging(c: Context) = System.currentTimeMillis() - prefs(c).getLong("testAt", 0) in 0..Alarms.RING_FOR
    fun tested(c: Context) = prefs(c).getBoolean("tested", false)

    /** false: telefon iznin hâlâ kapalı olduğunu söylüyor; ikinci kez basılırsa yine de kabul edilir. */
    fun confirm(c: Context, p: Problem, again: Boolean): Boolean {
        val state = p.ops.map { miui(c, it) }
        if (false in state && !again) return false
        Log.add(c, "Kullanıcı onayladı: ${p.id}, telefonun bildirdiği: $state")
        prefs(c).edit().putLong("ok-${p.id}", System.currentTimeMillis())
            .putBoolean("on-${p.id}", p.ops.isNotEmpty() && state.all { it == true }).commit()
        return true
    }

    /** Kullanıcının "Yaptım" dediği ayarları yeniden sordurur. */
    fun forgetConfirmations(c: Context) {
        val p = prefs(c)
        p.edit().apply { p.all.keys.filter { it.startsWith("ok-") }.forEach { remove(it) } }.commit()
    }

    private fun open(c: Context, vararg intents: Intent) {
        val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}"))
        for (i in listOf(*intents, details)) try {
            c.startActivity(i)
            return
        } catch (_: ActivityNotFoundException) {
        } catch (_: SecurityException) {}
    }

    /** Xiaomi'nin kendi izinleri. true/false: telefonun bildirdiği durum, null: okunamadı. */
    private fun miui(c: Context, op: Int): Boolean? = try {
        AppOpsManager::class.java.getMethod("checkOpNoThrow", Int::class.java, Int::class.java, String::class.java)
            .invoke(c.getSystemService(AppOpsManager::class.java), op, Process.myUid(), c.packageName) == AppOpsManager.MODE_ALLOWED
    } catch (e: Exception) { null }

    private const val AUTOSTART = 10008
    private const val LOCK_SCREEN = 10020
    private const val BACKGROUND_WINDOW = 10021

    /** Verilmemiş izinler, sorulacakları sırayla. Boşsa alarmı engelleyen bilinen bir ayar yoktur. */
    @SuppressLint("BatteryLife")
    fun problems(c: Context): List<Problem> = buildList {
        val pkg = Uri.parse("package:${c.packageName}")
        val nm = c.getSystemService(NotificationManager::class.java)
        val channel = nm.getNotificationChannel(Alarms.CHANNEL)?.importance ?: NotificationManager.IMPORTANCE_HIGH
        if (!NotificationManagerCompat.from(c).areNotificationsEnabled() || channel < NotificationManager.IMPORTANCE_HIGH)
            add(Problem("bildirim", "Bildirim izni", "İlaç vakti gelince ekranda görebilmeniz için.", "İzin ver") {
                open(it, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, it.packageName))
            })
        if (Build.VERSION.SDK_INT >= 31 && !c.getSystemService(AlarmManager::class.java).canScheduleExactAlarms())
            add(Problem("alarm", "Alarm izni", "Alarmın tam saatinde çalması için.", "İzin ver") {
                open(it, Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg))
            })
        if (Build.VERSION.SDK_INT >= 34 && !nm.canUseFullScreenIntent())
            add(Problem("tam-ekran", "Tam ekran izni", "Alarm ekranının kendiliğinden açılması için.", "İzin ver") {
                open(it, Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkg))
            })
        if (!c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName))
            add(Problem("pil", "Pil izni", "Telefon pil için alarmı durdurmasın diye. Çıkan soruya izin verin.", "İzin ver") {
                open(it, Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg))
            })
        val lost = prefs(c).getLong("lost", 0)
        /** Telefonun kesin bildirmediği ayar: "Yaptım" denene kadar, sonra da kapandığı anlaşılırsa sorulur. */
        fun ask(p: Problem, since: Long = lost) {
            val ok = prefs(c).getLong("ok-${p.id}", 0)
            val closedLater = prefs(c).getBoolean("on-${p.id}", false) && p.ops.any { miui(c, it) == false }
            if (ok == 0L || ok < since || closedLater) add(p)
        }
        if (xiaomi) {
            ask(Problem("otomatik", "Otomatik başlatma", "Açılan listede bu satırı bulun ve düğmesini açın:", "Listeyi aç", true, listOf(AUTOSTART)) {
                open(it, Intent().setClassName("com.miui.securitycenter",
                    "com.miui.permcenter.autostart.AutoStartManagementActivity"))
            })
            // Bu iki sayfa yalnızca gerçekten sorun görülünce sorulur; herkesi baştan uğraştırmaz.
            val dark = stayedDark(c)
            if (dark > 0) ask(Problem("kilit", "Kilit ekranı izni", "Alarm çaldı ama ekran açılmadı. Açılan sayfada ikisini de açın:\n• Kilit ekranında göster\n" +
                "• Arka planda yeni pencere aç", "Sayfayı aç", true, listOf(LOCK_SCREEN, BACKGROUND_WINDOW)) {
                val i = Intent("miui.intent.action.APP_PERM_EDITOR").putExtra("extra_pkgname", it.packageName)
                open(it, Intent(i).setClassName("com.miui.securitycenter",
                    "com.miui.permcenter.permissions.PermissionsEditorActivity"), i)
            }, dark)
            if (lost > 0) ask(Problem("pil-xiaomi", "Pil tasarrufu", "Açılan sayfada “Kısıtlama yok” seçeneğine dokunun.",
                "Sayfayı aç", true) {
                open(it, Intent().setClassName("com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity")
                    .putExtra("package_name", it.packageName).putExtra("package_label", "İlaç Takip"))
            })
        } else if (lost > 0)
            ask(Problem("durdurma", "Pil ayarı", "Telefon bu uygulamayı durdurmuş. Açılan sayfada pil ayarını " +
                "“Kısıtlamasız” yapın.", "Sayfayı aç", true) { open(it) })
        if (Build.VERSION.SDK_INT >= 28 && c.getSystemService(ActivityManager::class.java).isBackgroundRestricted)
            add(Problem("arka-plan", "Arka planda çalışma", "Telefon bu uygulamayı kısıtlamış. Açılan sayfada pil ayarından " +
                "kısıtlamayı kaldırın.", "Sayfayı aç") { open(it) })
        if (nm.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_NONE)
            add(Problem("sessiz", "Telefon tamamen sessizde", "Bu açıkken alarm duyulmaz. “Rahatsız etme”yi kapatın.", "Ayarı aç") {
                open(it, Intent("android.settings.ZEN_MODE_SETTINGS"), Intent(Settings.ACTION_SOUND_SETTINGS))
            })
    }

    /** Sorun bildirmek için paylaşılan metin. İlaç adı içermez. */
    fun report(c: Context): String = buildString {
        appendLine("İlaç Takip ${c.packageManager.getPackageInfo(c.packageName, 0).versionName}")
        appendLine("${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}, ${Build.DISPLAY}")
        appendLine("Sorunlar: " + problems(c).joinToString { it.id }.ifEmpty { "yok" })
        if (stayedDark(c) > 0) appendLine("Ekran açılmadı: ${moment(stayedDark(c))}")
        if (xiaomi) appendLine("Xiaomi izinleri: otomatik=${miui(c, AUTOSTART)} kilit=${miui(c, LOCK_SCREEN)} pencere=${miui(c, BACKGROUND_WINDOW)}")
        appendLine("Sıradaki: ${Alarms.next(c)?.let(::moment) ?: "yok"}, sistemde kurulu: ${Alarms.existing(c) != null}")
        appendLine()
        append(Log.read(c))
    }
}
