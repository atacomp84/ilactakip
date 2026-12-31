package com.ilactakip.app

import android.content.Context
import android.content.Intent
import android.os.PowerManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.regex.Pattern

/** Kurulum sayfaları: eksik izin sorulur, verilince geçilir, sonunda deneme alarmı gerçekten çalar. */
@RunWith(AndroidJUnit4::class)
class SetupTest {
    private val c: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dev = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val prefix = InstrumentationRegistry.getArguments().getString("prefix") ?: "kurulum"

    private fun shot(n: String) = dev.takeScreenshot(File(c.getExternalFilesDir(null), "$prefix-izin-$n.png"))
    private fun find(text: String, wait: Long = 20_000) =
        (1..(wait / 2_000).toInt()).firstNotNullOfOrNull {
            // Test aracı bazen eski sayfayı önbellekte tutuyor.
            if (android.os.Build.VERSION.SDK_INT >= 34) InstrumentationRegistry.getInstrumentation().uiAutomation.clearCache()
            dev.wait(Until.findObject(By.textContains(text)), 2_000)
        }.also {
            if (it == null) shot("hata")
            assertNotNull("$prefix: görünmüyor: $text", it)
        }!!
    private fun tap(text: String) = dev.wait(Until.findObject(By.text(text)), 20_000).also {
        if (it == null) shot("hata")
        assertNotNull("$prefix: düğme yok: $text", it)
    }!!.click()
    private fun page(n: String, title: String) {
        find(title); Thread.sleep(700); shot(n)
        // Sayfa değişirken eski düğüm bir an kalabiliyor; yerleşmiş sayfada devam işareti olmamalı.
        assertTrue("$prefix: $title sığmıyor", dev.wait(Until.gone(By.textContains("Aşağıda devamı var")), 3_000))
    }
    private fun exempt() = c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName)

    /** Önceki denemeden kalan "durduruldu" ve "ekran açılmadı" izleri. */
    @After fun forgetSigns() {
        Health.pretendXiaomi = false
        c.alwaysReadable().getSharedPreferences("durum", Context.MODE_PRIVATE).edit().remove("lost").remove("darkRing").commit()
    }

    @Test fun izinlerVeDeneme() {
        forgetSigns()
        Health.pretendXiaomi = true; dev.wakeUp(); dev.pressMenu()
        Health.forgetConfirmations(c)
        dev.executeShellCommand("dumpsys deviceidle whitelist -${c.packageName}")
        assertFalse(exempt())
        c.startActivity(c.packageManager.getLaunchIntentForPackage(c.packageName)!!
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK))

        // Eksik izinle açılınca kurulum gelir; tek düğme sistemin sorusunu açar, verilince sayfa kendiliğinden geçer.
        page("1-pil", "Pil izni")
        tap("İzin ver")
        dev.wait(Until.findObject(By.text(Pattern.compile("allow", Pattern.CASE_INSENSITIVE))), 15_000).click()
        page("2-otomatik", "Otomatik başlatma")
        assertTrue("Pil izni verilmiş olmalı", exempt())

        // Xiaomi sayfaları burada yok; ayar açma yolu uygulama bilgisine düşmeli, "Yaptım" yalnızca ondan sonra çıkmalı.
        assertNull(dev.findObject(By.text("Yaptım")))
        fun confirmPage(n: String, title: String) {
            find(title)
            Thread.sleep(800) // önceki sayfanın düğmesi yakalanmasın
            tap(if (title == "Otomatik başlatma") "Listeyi aç" else "Sayfayı aç")
            dev.wait(Until.gone(By.textContains("İzinler  ")), 15_000)
            Thread.sleep(1500)
            dev.pressBack()
            find("Yaptım"); page(n, title)
            tap("Yaptım")
        }
        confirmPage("3-otomatik", "Otomatik başlatma")
        find("Alarmı deneyelim") // onay kaydedilince bu sayfa gelir
        assertEquals(emptyList<String>(), Health.problems(c).map { it.id })

        page("6-dene", "Alarmı deneyelim")
        tap("Alarmı dene")
        find("Alarm bir dakika sonra")
        dev.sleep()
        val heard = dev.wait(Until.findObject(By.text("Duydum")), 100_000)
        shot("7-deneme-alarmi")
        assertNotNull("Deneme alarmı açılmadı", heard)
        assertTrue(dev.isScreenOn)
        heard.click()
        Thread.sleep(1500)
        assertTrue(Health.tested(c))
        assertEquals(0, c.getSystemService(android.app.NotificationManager::class.java)
            .activeNotifications.count { it.notification.channelId == Alarms.CHANNEL })
        assertEquals("Ekran kendiliğinden açıldı, başka izin sorulmamalı", emptyList<String>(), Health.problems(c).map { it.id })

        // Ekran kapalıyken çalıp açılmayan alarm ve durdurulan uygulama ek sayfaları getirir.
        dev.sleep(); Thread.sleep(1500)
        Health.rang(c, System.currentTimeMillis() - Engine.MINUTE)
        assertEquals(listOf("kilit"), Health.problems(c).map { it.id })
        Health.noteLost(c)
        dev.wakeUp(); dev.pressMenu()
        c.startActivity(c.packageManager.getLaunchIntentForPackage(c.packageName)!!
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK))
        confirmPage("3b-otomatik", "Otomatik başlatma")
        confirmPage("4-kilit", "Kilit ekranı izni")
        confirmPage("5-pil", "Pil tasarrufu")
        find("Alarmı deneyelim") // onay kaydedilince bu sayfa gelir
        assertEquals(emptyList<String>(), Health.problems(c).map { it.id })
    }
}
