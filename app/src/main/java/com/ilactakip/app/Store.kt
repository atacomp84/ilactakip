package com.ilactakip.app

import android.annotation.SuppressLint
import android.content.Context
import androidx.compose.runtime.mutableIntStateOf
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

/** Bütün bilgiler yalnızca bu telefonda, uygulamanın kendi alanında saklanır. */
@SuppressLint("ApplySharedPref")
class Store private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("ilac", Context.MODE_PRIVATE)
    val photoDir = File(context.filesDir, "photos").apply { mkdirs() }

    /** Ekranlar bunu okuyarak değişiklikten haberdar olur. */
    val version = mutableIntStateOf(0)

    var medicines: List<Medicine> = readMedicines(); private set
    var taken: Set<String> = prefs.getStringSet("taken", emptySet())!!.toSet(); private set
    var nags: Map<String, Nag> = readNags(); private set

    @Synchronized fun save(m: Medicine) {
        val old = medicines.find { it.id == m.id }
        if (old?.photo != null && old.photo != m.photo) File(photoDir, old.photo).delete()
        medicines = if (old == null) medicines + m else medicines.map { if (it.id == m.id) m else it }
        write()
    }

    @Synchronized fun delete(id: String) {
        medicines.find { it.id == id }?.photo?.let { File(photoDir, it).delete() }
        medicines = medicines.filter { it.id != id }
        write()
    }

    @Synchronized fun setTaken(d: Dose, value: Boolean) {
        taken = if (value) taken + d.key else taken - d.key
        write()
    }

    @Synchronized fun setNags(changes: Map<String, Nag>) {
        nags = nags + changes
        write()
    }

    private fun recent(key: String) =
        (key.split("|").getOrNull(1)?.toLongOrNull() ?: 0) >= LocalDate.now().toEpochDay() - 7

    private fun write() {
        taken = taken.filter(::recent).toSet()
        nags = nags.filterKeys(::recent)
        val meds = JSONArray(medicines.map { m ->
            JSONObject().put("id", m.id).put("name", m.name).putOpt("photo", m.photo).put(
                "times", JSONArray(m.times.map { JSONObject().put("minute", it.minute).put("since", it.since) })
            )
        })
        val n = JSONObject()
        nags.forEach { (k, v) -> n.put(k, JSONArray(listOf(v.last, v.gap))) }
        prefs.edit().putString("medicines", meds.toString()).putStringSet("taken", taken)
            .remove("nags").putString("nags2", n.toString()).commit()
        version.intValue++
    }

    private fun readMedicines(): List<Medicine> {
        val a = JSONArray(prefs.getString("medicines", "[]"))
        return (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            val t = o.getJSONArray("times")
            Medicine(o.getString("id"), o.getString("name"), if (o.has("photo")) o.getString("photo") else null,
                (0 until t.length()).map { t.getJSONObject(it).run { DoseTime(getInt("minute"), getLong("since")) } })
        }
    }

    private fun readNags(): Map<String, Nag> {
        val o = JSONObject(prefs.getString("nags2", "{}")!!)
        return o.keys().asSequence().associateWith { k -> o.getJSONArray(k).let { Nag(it.getLong(0), it.getLong(1)) } }
    }

    companion object {
        @Volatile private var instance: Store? = null
        fun get(context: Context): Store = instance ?: synchronized(this) {
            instance ?: Store(context.applicationContext).also { instance = it }
        }
    }
}
