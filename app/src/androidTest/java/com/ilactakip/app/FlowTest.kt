package com.ilactakip.app

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** İlacı ekrandan ekler, ekranı kapatıp gerçek alarmın çalmasını bekler ve "Aldım" der. */
@RunWith(AndroidJUnit4::class)
class FlowTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val c: Context = ins.targetContext
    private val dev = UiDevice.getInstance(ins)
    private val store = Store.get(c)

    private fun shot(n: String) = File(c.getExternalFilesDir(null), "$n.png").let { dev.takeScreenshot(it) }
    private fun find(text: String, wait: Long = 15_000) =
        dev.wait(Until.findObject(By.textContains(text)), wait).also {
            if (it == null) { shot("hata"); dev.dumpWindowHierarchy(File(c.getExternalFilesDir(null), "hata.xml")) }
            assertNotNull("Bulunamadı: $text", it)
        }!!
    private fun open() = c.startActivity(
        c.packageManager.getLaunchIntentForPackage(c.packageName)!!
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK))

    private fun fakePhoto(name: String, color: Int): String {
        val b = Bitmap.createBitmap(1600, 1200, Bitmap.Config.ARGB_8888)
        Canvas(b).apply {
            drawColor(Color.rgb(200, 215, 230))
            drawRect(300f, 350f, 1300f, 850f, Paint().apply { this.color = Color.WHITE })
            drawRect(300f, 650f, 1300f, 850f, Paint().apply { this.color = color })
        }
        val f = File(store.photoDir, name)
        f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        assertTrue(shrinkPhoto(f))
        return name
    }

    @Test fun ekleCalAldim() {
        Health.testHeard(c); dev.wakeUp(); dev.pressMenu()
        open()
        find("Henüz ilaç yok", 60_000); shot("1-bos")
        find("İlaç ekle").click()
        find("İlacın adı ne?")
        dev.wait(Until.findObject(By.clazz("android.widget.EditText")), 10_000).text = "Tansiyon ilacı"
        find("Devam").click()
        find("Fotoğrafsız devam et").click()
        find("Sabah 08:00").click()
        find("Akşam 20:00").click()
        shot("2-ekle")
        find("Kaydet").click()
        find("Tansiyon ilacı")
        assertEquals(listOf(480, 1200), store.medicines.single().times.map { it.minute })

        // Fotoğraflı ikinci ilaç, saati bir sonraki dakika.
        val soon = LocalTime.now().plusMinutes(1).let { it.hour * 60 + it.minute }
        store.save(Medicine("test", "Şeker ilacı", fakePhoto("t.jpg", Color.rgb(194, 65, 12)), listOf(DoseTime(soon, System.currentTimeMillis() - Engine.MINUTE))))
        Alarms.changed(c)
        find("Şeker ilacı"); shot("3-liste")

        // Ekran kapalıyken alarm kendiliğinden açılmalı.
        dev.pressHome()
        dev.sleep()
        val taken = dev.wait(Until.findObject(By.text("10 dakika sonra hatırlat")), 100_000)
        shot("4-alarm")
        assertNotNull("Alarm ekranı açılmadı", taken)
        assertTrue("Ekran açık olmalı", dev.isScreenOn)
        val nm = c.getSystemService(android.app.NotificationManager::class.java)
        assertTrue("Alarm bildirimi çalmalı", nm.activeNotifications.any { it.notification.channelId == Alarms.CHANNEL })

        // "Aldım" denmeden kapatılırsa yarım saat sonra yeniden çalmalı (son uyarı 29 dakika önceymiş gibi yapılır).
        val key = "test|${LocalDate.now(ZoneId.systemDefault()).toEpochDay()}|$soon"
        assertEquals(Engine.GAP, store.nags.getValue(key).gap)
        dev.pressHome()
        nm.cancelAll()
        store.setNags(mapOf(key to Nag(System.currentTimeMillis() - 29 * Engine.MINUTE)))
        Alarms.changed(c)
        dev.sleep()
        assertNotNull("Tekrar çalmadı", dev.wait(Until.findObject(By.text("10 dakika sonra hatırlat")), 100_000))
        assertTrue("Tekrar bildirimi", nm.activeNotifications.any { it.notification.channelId == Alarms.CHANNEL })

        // Ses servisi çalışıyor olmalı.
        assertTrue("Ses başladı kaydı", Log.read(c).contains("Ses başladı"))
        find("Aldım").click()
        dev.wait(Until.gone(By.text("10 dakika sonra hatırlat")), 10_000)
        assertTrue("Alındı kaydı", key in store.taken)
        Thread.sleep(1500)
        assertTrue("Ses susmalı", nm.activeNotifications.none { it.notification.channelId == Alarms.CHANNEL })
        dev.wakeUp(); dev.pressMenu()
        open(); find("Alındı"); shot("5-alindi")
        find("Düzenle / Sil").click()
        dev.wait(Until.findObject(By.text("Sil")), 10_000)

        // Silme: vazgeçilirse kalmalı, onaylanınca bütün saatleriyle gitmeli.
        dev.findObject(By.text("Sil")).click()
        find("silinsin mi?"); Thread.sleep(700); shot("6-sil")
        find("Vazgeç").click()
        dev.wait(Until.gone(By.textContains("silinsin mi?")), 10_000)
        assertEquals(2, store.medicines.size)
        dev.findObject(By.text("Sil")).click()
        find("Evet, sil").click()
        assertTrue("Listeden kalkmalı", dev.wait(Until.gone(By.text("Tansiyon ilacı")), 10_000))
        assertEquals(listOf("test"), store.medicines.map { it.id })
        Thread.sleep(700); shot("7-silindi")
    }
}
