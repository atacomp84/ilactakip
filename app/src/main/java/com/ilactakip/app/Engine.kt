package com.ilactakip.app

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** [minute]: gün içindeki dakika. [since]: bu saatin eklendiği an; öncesi için hatırlatma yapılmaz. */
data class DoseTime(val minute: Int, val since: Long)

data class Medicine(val id: String, val name: String, val photo: String?, val times: List<DoseTime>)

/** Bir doz için son uyarının zamanı ve sonrakine kadar beklenecek süre. */
data class Nag(val last: Long, val gap: Long = Engine.GAP)

/** [until]: bu andan sonra hatırlatma biter ve doz "alınmadı" sayılır. */
data class Dose(
    val medicine: Medicine, val minute: Int, val since: Long, val day: Long, val at: Long, val until: Long
) {
    val key get() = "${medicine.id}|$day|$minute"
    val started get() = at >= since
}

/** Hangi ilacın ne zaman çalacağını hesaplar. Android'e bağlı değildir. */
object Engine {
    const val MINUTE = 60_000L
    /** "Aldım" denmezse tekrar aralığı. */
    const val GAP = 30 * MINUTE
    /** Tekrarların süreceği en uzun süre. Aynı ilacın sonraki saati daha erkense orada biter. */
    const val LIMIT = 180 * MINUTE
    /** Alarm ekranındaki "10 dakika sonra hatırlat". */
    const val SNOOZE = 10 * MINUTE
    /** Saatinden ne kadar önce "Aldım" denebileceği. */
    const val EARLY = 60 * MINUTE

    fun doses(meds: List<Medicine>, date: LocalDate, zone: ZoneId): List<Dose> = meds.flatMap { m ->
        m.times.map { t ->
            val at = date.atTime(LocalTime.of(t.minute / 60, t.minute % 60)).atZone(zone).toInstant().toEpochMilli()
            val toNext = m.times.minOf { o -> (o.minute - t.minute + 1439) % 1440 + 1 } * MINUTE
            Dose(m, t.minute, t.since, date.toEpochDay(), at, at + minOf(LIMIT, toNext))
        }
    }.sortedWith(compareBy({ it.at }, { it.medicine.name }))

    /** Dozun sıradaki uyarı anı; geçmişteyse hemen verilmelidir. [Dose.until] anındaki uyarı "alınmadı" bildirimidir. */
    fun nextRing(d: Dose, taken: Set<String>, nags: Map<String, Nag>, now: Long): Long? {
        if (!d.started || d.key in taken) return null
        val nag = nags[d.key]
        return when {
            nag != null -> if (nag.last >= d.until) null else minOf(nag.last + nag.gap, d.until)
            now >= d.until -> null
            else -> d.at
        }
    }

    private fun around(meds: List<Medicine>, now: Long, zone: ZoneId): List<Dose> {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return (-1L..1L).flatMap { doses(meds, today.plusDays(it), zone) }
    }

    fun due(meds: List<Medicine>, taken: Set<String>, nags: Map<String, Nag>, now: Long, zone: ZoneId): List<Dose> =
        around(meds, now, zone).filter { d -> nextRing(d, taken, nags, now)?.let { it <= now } == true }

    fun next(meds: List<Medicine>, taken: Set<String>, nags: Map<String, Nag>, now: Long, zone: ZoneId): Long? =
        around(meds, now, zone).mapNotNull { nextRing(it, taken, nags, now) }.minOrNull()

    /** Uyarısı verilmiş ama henüz "Aldım" denmemiş dozlar. */
    fun ringing(meds: List<Medicine>, taken: Set<String>, nags: Map<String, Nag>, now: Long, zone: ZoneId): List<Dose> =
        around(meds, now, zone).filter { d -> d.key !in taken && d.key in nags && now < d.until }
}
