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
    var updatedAt: Long
)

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
        return try {
            val arr = JSONArray(f.readText())
            val out = mutableListOf<Doc>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(
                    Doc(
                        o.getString("id"),
                        o.getString("title"),
                        o.getInt("length"),
                        o.getInt("position"),
                        o.getLong("updatedAt")
                    )
                )
            }
            out.sortByDescending { it.updatedAt }
            out
        } catch (e: Exception) {
            mutableListOf()
        }
    }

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
    fun add(ctx: Context, title: String, text: String): Doc {
        val doc = Doc(UUID.randomUUID().toString(), title, text.length, 0, System.currentTimeMillis())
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

    @Synchronized
    fun delete(ctx: Context, id: String) {
        val docs = list(ctx)
        docs.removeAll { it.id == id }
        saveList(ctx, docs)
        textFile(ctx, id).delete()
    }
}
