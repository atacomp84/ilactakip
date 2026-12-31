package com.ilactakip.app

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalTime

/** Verilen ekran boyutunda her sayfanın kaydırmadan sığdığını denetler ve görüntüsünü alır. */
@RunWith(AndroidJUnit4::class)
class ScreensTest {
    private val c: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dev = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val prefix = InstrumentationRegistry.getArguments().getString("prefix") ?: "ekran"

    private fun shot(n: String) = dev.takeScreenshot(File(c.getExternalFilesDir(null), "$prefix-$n.png"))
    private fun get(s: BySelector, what: String) = dev.wait(Until.findObject(s), 30_000).also {
        if (it == null) shot("hata")
        assertNotNull("$prefix: görünmüyor: $what", it)
    }!!
    private fun tap(text: String) = get(By.text(text), text).click()

    /** [visible] metinleri ekranda olmalı, "Aşağıda devamı var" düğmesi çıkmamalı. */
    private fun page(n: String, vararg visible: String) {
        visible.forEach { get(By.textContains(it), it) }
        Thread.sleep(600)
        shot(n)
        assertNull("$prefix: $n sığmıyor", dev.findObject(By.textContains("Aşağıda devamı var")))
    }

    @Test fun sayfalarSigar() {
        val store = Store.get(c)
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.cancelAll()
        Health.testHeard(c); dev.wakeUp(); dev.pressMenu()
        store.medicines.forEach { store.delete(it.id) }
        val now = LocalTime.now().let { it.hour * 60 + it.minute }
        c.startActivity(c.packageManager.getLaunchIntentForPackage(c.packageName)!!
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK))
        page("1-bos", "İlaç ekle")
        tap("+ İlaç ekle")
        get(By.clazz("android.widget.EditText"), "ad kutusu").text = "Kolesterol ilacı"
        page("2-ad", "Geri", "İlacın adı ne?", "Devam")
        tap("Devam")
        page("3-foto", "Fotoğraf çek", "Fotoğrafsız devam et")
        tap("Fotoğrafsız devam et")
        tap("Sabah 08:00")
        tap("+ Başka saat")
        page("4-saat-ayar", "Saat", "Dakika", "Bu saati ekle")
        get(By.desc("Dakika artır"), "+").click()
        tap("Bu saati ekle")
        page("5-saatler", "Gece 22:00", "09:05", "+ Başka saat", "Kaydet")
        tap("Kaydet")
        tap("Düzenle / Sil")
        page("6-duzenle-sil", "Düzenle", "Sil", "Alarm kontrolü")
        tap("Alarm kontrolü")
        page("6b-kontrol", "Sıradaki alarm", "Bilinen eksik ayar yok", "İzinler ve deneme", "Alarm kaydını gönder")
        dev.pressBack()
        tap("Düzenle")
        page("7-duzenle", "Adı", "Saatleri", "Fotoğrafı", "Tamam")
        tap("Tamam")
        dev.pressBack()
        // Alarm ekranı: iki ilaç aynı anda.
        store.save(Medicine("a-$prefix", "Tansiyon ilacı", null, listOf(DoseTime(now, System.currentTimeMillis() - 2 * Engine.MINUTE))))
        store.save(Medicine("b-$prefix", "Şeker ilacı", null, listOf(DoseTime(now, System.currentTimeMillis() - 2 * Engine.MINUTE))))
        Alarms.changed(c)
        get(By.textContains("Şimdi içilecek"), "sırası gelen ilaç"); Thread.sleep(600); shot("8-liste")
        val end = System.currentTimeMillis() + 30_000
        while (nm.activeNotifications.isEmpty() && System.currentTimeMillis() < end) Thread.sleep(200)
        assertTrue("$prefix: alarm çalmadı", nm.activeNotifications.isNotEmpty())
        c.startActivity(Intent(c, AlarmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        page("9-alarm", "İlaç vakti", "Tansiyon ilacı", "Sonra 1 ilaç daha var", "Aldım", "10 dakika sonra hatırlat")
        tap("Aldım")
        get(By.text("Şeker ilacı"), "ikinci ilaç")
    }
}
