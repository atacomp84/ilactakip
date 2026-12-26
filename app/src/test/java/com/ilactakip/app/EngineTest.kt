package com.ilactakip.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class EngineTest {
    private val zone = ZoneId.of("Europe/Istanbul")
    private fun t(d: Int, h: Int, m: Int) = LocalDateTime.of(2026, 12, d, h, m).atZone(zone).toInstant().toEpochMilli()
    private fun med(vararg minutes: Int, since: Long = 0) = listOf(Medicine("a", "A", null, minutes.map { DoseTime(it, since) }))
    private fun key(d: Int, minute: Int) = "a|${LocalDate.of(2026, 12, d).toEpochDay()}|$minute"

    @Test fun sonrakiDozBugun() =
        assertEquals(t(26, 13, 0), Engine.next(med(480, 780), setOf(key(26, 480)), emptyMap(), t(26, 10, 0), zone))

    @Test fun gunBitinceYarin() =
        assertEquals(t(27, 8, 0), Engine.next(med(480), setOf(key(26, 480)), emptyMap(), t(26, 8, 1), zone))

    @Test fun alinmayincaYarimSaatSonraTekrar() {
        val nags = mapOf(key(26, 480) to Nag(t(26, 8, 0)))
        assertEquals(t(26, 8, 30), Engine.next(med(480), emptySet(), nags, t(26, 8, 0), zone))
        assertTrue(Engine.due(med(480), emptySet(), nags, t(26, 8, 29), zone).isEmpty())
        assertEquals(1, Engine.due(med(480), emptySet(), nags, t(26, 8, 30), zone).size)
    }

    /** Uyarıları sırayla oynatır; "alınmadı" bildirimi dahil saatlerini döndürür. */
    private fun play(meds: List<Medicine>, until: Long): List<Long> {
        var nags = emptyMap<String, Nag>()
        var now = t(26, 7, 0)
        return buildList {
            while (true) {
                now = Engine.next(meds, emptySet(), nags, now, zone) ?: break
                if (now >= until) break
                add(now)
                nags = nags + Engine.due(meds, emptySet(), nags, now, zone).associate { it.key to Nag(now) }
            }
        }
    }

    @Test fun tekrarlarUcSaatteBiter() =
        assertEquals((0..6).map { t(26, 8, 0) + it * Engine.GAP }, play(med(480), t(26, 23, 0)))

    @Test fun sonrakiSaatGelinceOncekiBiter() {
        val nags = mapOf(key(26, 480) to Nag(t(26, 8, 30)))
        val due = Engine.due(med(480, 540), emptySet(), nags, t(26, 9, 0), zone)
        assertEquals(listOf(480 to true, 540 to false), due.map { it.minute to (it.until <= t(26, 9, 0)) })
        assertEquals(listOf(540), Engine.ringing(med(480, 540), emptySet(),
            nags + due.associate { it.key to Nag(t(26, 9, 0)) }, t(26, 9, 0), zone).map { it.minute })
    }

    @Test fun ertelemeOnDakikaSonraCalarAmaSiniriUzatmaz() {
        assertEquals(t(26, 8, 15), Engine.next(med(480), emptySet(),
            mapOf(key(26, 480) to Nag(t(26, 8, 5), Engine.SNOOZE)), t(26, 8, 5), zone))
        assertEquals(t(26, 11, 0), Engine.next(med(480), emptySet(),
            mapOf(key(26, 480) to Nag(t(26, 10, 55), Engine.SNOOZE)), t(26, 10, 55), zone))
    }

    @Test fun alinincaSusar() {
        val nags = mapOf(key(26, 480) to Nag(t(26, 8, 0)))
        assertEquals(1, Engine.ringing(med(480), emptySet(), nags, t(26, 8, 1), zone).size)
        assertTrue(Engine.ringing(med(480), setOf(key(26, 480)), nags, t(26, 8, 1), zone).isEmpty())
    }

    @Test fun saatiGecmisYeniIlacBugunCalmaz() =
        assertEquals(t(27, 8, 0), Engine.next(med(480, since = t(26, 8, 30)), emptySet(), emptyMap(), t(26, 8, 30), zone))

    @Test fun telefonKisaSureKapaliysaAcilincaCalar() {
        assertEquals(1, Engine.due(med(480), emptySet(), emptyMap(), t(26, 8, 40), zone).size)
        assertTrue(Engine.due(med(480), emptySet(), emptyMap(), t(26, 11, 0), zone).isEmpty())
    }

    @Test fun geceYarisiniGecenTekrar() {
        val nags = mapOf(key(26, 1435) to Nag(t(26, 23, 55)))
        assertEquals(t(27, 0, 25), Engine.next(med(1435), emptySet(), nags, t(26, 23, 56), zone))
    }

    @Test fun ilacYoksaAlarmYok() = assertNull(Engine.next(emptyList(), emptySet(), emptyMap(), t(26, 8, 0), zone))
}
