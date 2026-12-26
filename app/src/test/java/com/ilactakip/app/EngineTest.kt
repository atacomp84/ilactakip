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
        assertEquals(t(26, 13, 0), Engine.next(med(480, 780), emptySet(), emptyMap(), t(26, 10, 0), zone))

    @Test fun gunBitinceYarin() =
        assertEquals(t(27, 8, 0), Engine.next(med(480), setOf(key(26, 480)), emptyMap(), t(26, 8, 1), zone))

    @Test fun alinmayincaOnDakikaSonraTekrar() {
        val nags = mapOf(key(26, 480) to Nag(t(26, 8, 0), 1))
        assertEquals(t(26, 8, 10), Engine.next(med(480), emptySet(), nags, t(26, 8, 0), zone))
        assertEquals(1, Engine.due(med(480), emptySet(), nags, t(26, 8, 10), zone).size)
        assertTrue(Engine.due(med(480), emptySet(), nags, t(26, 8, 9), zone).isEmpty())
    }

    @Test fun tekrarlarBirYerdeBiter() {
        val nags = mapOf(key(26, 480) to Nag(t(26, 9, 0), Engine.MAX_RINGS))
        assertEquals(t(27, 8, 0), Engine.next(med(480), emptySet(), nags, t(26, 9, 0), zone))
    }

    @Test fun alinincaSusar() {
        val nags = mapOf(key(26, 480) to Nag(t(26, 8, 0), 1))
        assertEquals(1, Engine.ringing(med(480), emptySet(), nags, t(26, 8, 1), zone).size)
        assertTrue(Engine.ringing(med(480), setOf(key(26, 480)), nags, t(26, 8, 1), zone).isEmpty())
    }

    @Test fun saatiGecmisYeniIlacBugunCalmaz() =
        assertEquals(t(27, 8, 0), Engine.next(med(480, since = t(26, 8, 30)), emptySet(), emptyMap(), t(26, 8, 30), zone))

    @Test fun telefonKisaSureKapaliysaAcilincaCalar() {
        assertEquals(1, Engine.due(med(480), emptySet(), emptyMap(), t(26, 8, 40), zone).size)
        assertTrue(Engine.due(med(480), emptySet(), emptyMap(), t(26, 9, 40), zone).isEmpty())
    }

    @Test fun geceYarisiniGecenTekrar() {
        val nags = mapOf(key(26, 1435) to Nag(t(26, 23, 55), 1))
        assertEquals(t(27, 0, 5), Engine.next(med(1435), emptySet(), nags, t(26, 23, 56), zone))
    }

    @Test fun ilacYoksaAlarmYok() = assertNull(Engine.next(emptyList(), emptySet(), emptyMap(), t(26, 8, 0), zone))
}
