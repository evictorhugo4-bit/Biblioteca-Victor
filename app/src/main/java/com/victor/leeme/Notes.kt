package com.victor.leeme

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Un resaltado (con o sin nota). En un libro: [start, end) del texto.
 * En la Biblia (docId = "biblia"): start = end = índice del versículo.
 */
class Note(
    val id: String,
    val docId: String,
    var start: Int,
    var end: Int,
    var color: Int,
    var text: String,
    var quote: String,
    val created: Long,
    var updated: Long
)

/** Colores de resaltado, como en Logos. */
object NoteColors {
    val NAMES = arrayOf("Amarillo", "Verde", "Celeste", "Rosa", "Naranja", "Sin color")
    /** Colores para pintar sobre el papel (semi transparentes). */
    val PAINT = intArrayOf(
        0x99FFE066.toInt(), 0x8CA8D88A.toInt(), 0x8C9FD3F2.toInt(), 0x8CF4A6C6.toInt(), 0x99FFB870.toInt(), 0x00000000
    )
    /** Colores sólidos para las marquitas de la lista. */
    val SOLID = intArrayOf(
        0xFFF2C94C.toInt(), 0xFF7CB65A.toInt(), 0xFF5AA9D6.toInt(), 0xFFE0709E.toInt(), 0xFFF0954A.toInt(), 0xFFB0A493.toInt()
    )
    const val NONE = 5
}

/** Todos los resaltados y notas, guardados en un archivo (y en la copia de Drive). */
object Notes {

    const val BIBLE = "biblia"

    private var cache: MutableList<Note>? = null

    private fun file(ctx: Context) = File(ctx.filesDir, "notas.json")

    @Synchronized
    fun all(ctx: Context): List<Note> = load(ctx).toList()

    @Synchronized
    fun forDoc(ctx: Context, docId: String): List<Note> = load(ctx).filter { it.docId == docId }.sortedBy { it.start }

    @Synchronized
    fun get(ctx: Context, id: String): Note? = load(ctx).firstOrNull { it.id == id }

    @Synchronized
    fun add(ctx: Context, docId: String, start: Int, end: Int, color: Int, text: String, quote: String): Note {
        val now = System.currentTimeMillis()
        val n = Note(UUID.randomUUID().toString(), docId, start, end, color, text, quote.take(600), now, now)
        load(ctx).add(n)
        save(ctx)
        return n
    }

    @Synchronized
    fun update(ctx: Context, n: Note) {
        n.updated = System.currentTimeMillis()
        val list = load(ctx)
        val i = list.indexOfFirst { it.id == n.id }
        if (i >= 0) list[i] = n else list.add(n)
        save(ctx)
    }

    @Synchronized
    fun delete(ctx: Context, id: String) {
        load(ctx).removeAll { it.id == id }
        save(ctx)
    }

    @Synchronized
    fun removeDoc(ctx: Context, docId: String) {
        if (load(ctx).removeAll { it.docId == docId }) save(ctx)
    }

    /** Después de corregir texto: corre los resaltados que estaban después del cambio. */
    @Synchronized
    fun shiftDoc(ctx: Context, docId: String, s: Int, e: Int, delta: Int) {
        var changed = false
        for (n in load(ctx)) {
            if (n.docId != docId) continue
            fun shift(p: Int) = when {
                p >= e -> p + delta
                p > s -> s
                else -> p
            }
            val ns = shift(n.start)
            val ne = shift(n.end).coerceAtLeast(ns + 1)
            if (ns != n.start || ne != n.end) {
                n.start = ns; n.end = ne; changed = true
            }
        }
        if (changed) save(ctx)
    }

    /** Une notas de una copia de seguridad: agrega las que faltan y actualiza las más nuevas. */
    @Synchronized
    fun merge(ctx: Context, json: String): Int {
        val incoming = parse(json)
        val list = load(ctx)
        var n = 0
        for (x in incoming) {
            val i = list.indexOfFirst { it.id == x.id }
            if (i < 0) {
                list.add(x); n++
            } else if (x.updated > list[i].updated) {
                list[i] = x; n++
            }
        }
        if (n > 0) save(ctx)
        return n
    }

    fun fileForBackup(ctx: Context): File = file(ctx)

    // ---------- Archivo ----------

    private fun load(ctx: Context): MutableList<Note> {
        cache?.let { return it }
        val f = file(ctx)
        val list = if (f.exists()) parse(f.readText()) else mutableListOf()
        cache = list
        return list
    }

    private fun parse(json: String): MutableList<Note> = try {
        val arr = JSONArray(json)
        MutableList(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            Note(
                o.getString("id"), o.getString("doc"), o.getInt("s"), o.getInt("e"), o.optInt("c", 0),
                o.optString("t", ""), o.optString("q", ""), o.optLong("cr", 0L), o.optLong("up", 0L)
            )
        }
    } catch (e: Exception) {
        mutableListOf()
    }

    private fun save(ctx: Context) {
        val arr = JSONArray()
        for (n in load(ctx)) {
            arr.put(
                JSONObject().put("id", n.id).put("doc", n.docId).put("s", n.start).put("e", n.end)
                    .put("c", n.color).put("t", n.text).put("q", n.quote).put("cr", n.created).put("up", n.updated)
            )
        }
        val f = file(ctx)
        val tmp = File(f.path + ".tmp")
        tmp.writeText(arr.toString())
        if (!tmp.renameTo(f)) {
            f.writeText(arr.toString()); tmp.delete()
        }
    }
}
