package com.victor.leeme

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class Doc(
    val id: String,
    var title: String,
    var length: Int,
    var position: Int,
    var updatedAt: Long,
    var bookmark: Int = -1,
    var author: String = "",
    /** Temas separados por coma, ej: "gracia, fe, oración" */
    var topics: String = ""
) {
    fun topicList(): List<String> =
        topics.split(',').map { it.trim() }.filter { it.isNotEmpty() }
}

/** Guarda los documentos y la posición de lectura de cada uno en el almacenamiento interno. */
object Storage {

    private fun indexFile(ctx: Context) = File(ctx.filesDir, "docs.json")

    private fun textFile(ctx: Context, id: String): File {
        val dir = File(ctx.filesDir, "docs")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "$id.txt")
    }

    @Synchronized
    fun list(ctx: Context): MutableList<Doc> {
        val f = indexFile(ctx)
        if (!f.exists()) return mutableListOf()
        return parse(f.readText())
    }

    /** Lee una lista de libros en formato JSON (la biblioteca o la de una copia de seguridad). */
    fun parse(json: String): MutableList<Doc> {
        return try {
            val arr = JSONArray(json)
            val out = mutableListOf<Doc>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(
                    Doc(
                        o.getString("id"),
                        o.getString("title"),
                        o.getInt("length"),
                        o.getInt("position"),
                        o.getLong("updatedAt"),
                        o.optInt("bookmark", -1),
                        o.optString("author", ""),
                        o.optString("topics", "")
                    )
                )
            }
            out.sortByDescending { it.updatedAt }
            out
        } catch (e: Exception) {
            mutableListOf()
        }
    }

    /** Carpeta donde se guardan los textos, títulos y portadas. */
    fun docsDir(ctx: Context): File = File(ctx.filesDir, "docs").apply { mkdirs() }

    @Synchronized
    fun saveAll(ctx: Context, docs: List<Doc>) = saveList(ctx, docs)

    @Synchronized
    private fun saveList(ctx: Context, docs: List<Doc>) {
        val arr = JSONArray()
        for (d in docs) {
            arr.put(
                JSONObject()
                    .put("id", d.id)
                    .put("title", d.title)
                    .put("length", d.length)
                    .put("position", d.position)
                    .put("updatedAt", d.updatedAt)
                    .put("bookmark", d.bookmark)
                    .put("author", d.author)
                    .put("topics", d.topics)
            )
        }
        val target = indexFile(ctx)
        val tmp = File(target.path + ".tmp")
        tmp.writeText(arr.toString())
        if (!tmp.renameTo(target)) {
            target.writeText(arr.toString())
            tmp.delete()
        }
    }

    @Synchronized
    fun add(ctx: Context, title: String, text: String, author: String = ""): Doc {
        val doc = Doc(
            UUID.randomUUID().toString(), title, text.length, 0, System.currentTimeMillis(),
            author = author.trim()
        )
        textFile(ctx, doc.id).writeText(text)
        val docs = list(ctx)
        docs.add(0, doc)
        saveList(ctx, docs)
        return doc
    }

    @Synchronized
    fun get(ctx: Context, id: String): Doc? = list(ctx).firstOrNull { it.id == id }

    fun text(ctx: Context, id: String): String {
        val f = textFile(ctx, id)
        return if (f.exists()) f.readText() else ""
    }

    @Synchronized
    fun savePosition(ctx: Context, id: String, position: Int) {
        val docs = list(ctx)
        val d = docs.firstOrNull { it.id == id } ?: return
        if (d.position == position) return
        d.position = position
        d.updatedAt = System.currentTimeMillis()
        saveList(ctx, docs)
    }

    /** Cambia título, autor y temas de un libro. */
    @Synchronized
    fun updateInfo(ctx: Context, id: String, title: String, author: String, topics: String) {
        val docs = list(ctx)
        val d = docs.firstOrNull { it.id == id } ?: return
        d.title = title.trim().ifBlank { d.title }
        d.author = author.trim()
        d.topics = topics.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }.joinToString(", ")
        saveList(ctx, docs)
    }

    /** Todos los temas usados en la biblioteca (para sugerirlos). */
    @Synchronized
    fun allTopics(ctx: Context): List<String> =
        list(ctx).flatMap { it.topicList() }.distinctBy { it.lowercase() }.sortedBy { it.lowercase() }

    /** Todos los autores usados (para sugerirlos). */
    @Synchronized
    fun allAuthors(ctx: Context): List<String> =
        list(ctx).map { it.author.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
            .sortedBy { it.lowercase() }

    /** Marcador del libro (-1 = sin marcador). */
    @Synchronized
    fun setBookmark(ctx: Context, id: String, position: Int) {
        val docs = list(ctx)
        val d = docs.firstOrNull { it.id == id } ?: return
        d.bookmark = position
        d.updatedAt = System.currentTimeMillis()
        saveList(ctx, docs)
    }

    @Synchronized
    fun delete(ctx: Context, id: String) {
        val docs = list(ctx)
        docs.removeAll { it.id == id }
        saveList(ctx, docs)
        textFile(ctx, id).delete()
        headingsFile(ctx, id).delete()
        coverFile(ctx, id).delete()
        Bible.forgetCites(ctx, id)
        Notes.removeDoc(ctx, id)
    }

    // ---------- Portada ----------

    fun coverFile(ctx: Context, id: String) = File(docsDir(ctx), "$id.portada.jpg")

    // ---------- Editar el texto ----------

    /**
     * Reemplaza un pedazo del texto del libro (por ejemplo, un párrafo corregido) y corre
     * todo lo que estaba después: dónde quedaste, el marcador y los títulos del índice.
     */
    @Synchronized
    fun replaceRange(ctx: Context, id: String, start: Int, end: Int, newText: String) {
        val old = text(ctx, id)
        val s = start.coerceIn(0, old.length)
        val e = end.coerceIn(s, old.length)
        val updated = old.substring(0, s) + newText + old.substring(e)
        textFile(ctx, id).writeText(updated)
        val delta = newText.length - (e - s)
        fun shift(p: Int) = when {
            p >= e -> p + delta
            p > s -> s
            else -> p
        }
        val docs = list(ctx)
        docs.firstOrNull { it.id == id }?.let { d ->
            d.length = updated.length
            d.position = shift(d.position).coerceIn(0, updated.length)
            if (d.bookmark >= 0) d.bookmark = shift(d.bookmark).coerceIn(0, updated.length)
            d.updatedAt = System.currentTimeMillis()
        }
        saveList(ctx, docs)
        loadHeadings(ctx, id)?.let { hs ->
            saveHeadings(ctx, id, hs.map { Heading(it.title, shift(it.pos).coerceIn(0, updated.length)) })
        }
        Notes.shiftDoc(ctx, id, s, e, delta)
        Bible.forgetCites(ctx, id)
    }

    // ---------- Títulos internos (se guardan para no escanear de nuevo) ----------

    private fun headingsFile(ctx: Context, id: String) =
        File(File(ctx.filesDir, "docs").apply { mkdirs() }, "$id.titulos2.json")

    fun saveHeadings(ctx: Context, id: String, list: List<Heading>) {
        headingsFile(ctx, id).writeText(Headings.toJson(list))
    }

    /** Títulos guardados, o null si este libro todavía no se escaneó. */
    fun loadHeadings(ctx: Context, id: String): List<Heading>? {
        val f = headingsFile(ctx, id)
        return if (f.exists()) Headings.fromJson(f.readText()) else null
    }

    /** Devuelve los títulos guardados; si no hay, escanea el libro (sin el índice del PDF) y los guarda. */
    fun headingsOrScan(ctx: Context, id: String): List<Heading> {
        loadHeadings(ctx, id)?.let { return it }
        val doc = get(ctx, id) ?: return emptyList()
        val list = Headings.extract(text(ctx, id), emptyList(), doc.title)
        saveHeadings(ctx, id, list)
        return list
    }
}
