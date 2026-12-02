package com.victor.leeme

import android.content.Context
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.graphics.Typeface
import androidx.core.content.ContextCompat
import java.text.Normalizer

/**
 * Índice maestro: guarda en memoria una versión "plana" de cada libro (minúsculas y sin tildes)
 * para buscar un tema en todos los libros a la vez. Se actualiza solo cuando agregás o borrás libros.
 */
object SearchIndex {

    class Entry(
        val id: String, var title: String, val length: Int, val folded: String,
        var author: String = "", var topics: List<String> = emptyList(),
        var headings: List<Heading> = emptyList()
    )

    /** Olvida lo que había en memoria de un libro (por ejemplo, después de volver a escanearlo). */
    @Synchronized
    fun invalidate(id: String) {
        cache.remove(id)
    }

    class Hit(val pos: Int, val percent: Int, val snippet: CharSequence)

    class Group(val id: String, val title: String, val count: Int, val hits: List<Hit>)

    private val cache = HashMap<String, Entry>()
    private val foldMap = HashMap<Char, Char>()

    private const val MAX_HITS_PER_BOOK = 60

    /** Devuelve el índice de todos los libros (arma lo que falte). Llamar fuera del hilo principal. */
    @Synchronized
    fun entries(ctx: Context): List<Entry> {
        val docs = Storage.list(ctx)
        val ids = docs.map { it.id }.toSet()
        cache.keys.retainAll(ids)
        return docs.map { d ->
            val cached = cache[d.id]
            if (cached != null && cached.length == d.length) {
                cached.title = d.title
                cached.author = d.author
                cached.topics = d.topicList()
                cached
            } else {
                val e = Entry(
                    d.id, d.title, d.length, fold(Storage.text(ctx, d.id)), d.author, d.topicList(),
                    Storage.headingsOrScan(ctx, d.id)
                )
                cache[d.id] = e
                e
            }
        }
    }

    /** Pasa a minúsculas y saca tildes, letra por letra (mismo largo que el original). */
    fun fold(s: String): String {
        val out = CharArray(s.length)
        for (i in s.indices) out[i] = foldChar(s[i])
        return String(out)
    }

    @Synchronized
    private fun foldChar(c: Char): Char {
        if (c.code < 128) return c.lowercaseChar()
        return foldMap.getOrPut(c) {
            val n = Normalizer.normalize(c.toString(), Normalizer.Form.NFD)
            (if (n.isNotEmpty()) n[0] else c).lowercaseChar()
        }
    }

    private fun words(query: String): List<String> =
        fold(query).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 2 }.distinct()

    /**
     * Busca párrafos que contengan todas las palabras (por comienzo de palabra:
     * "salv" encuentra salvación, salvo, salvador). Llamar fuera del hilo principal.
     */
    fun search(ctx: Context, entries: List<Entry>, query: String): List<Group> {
        val ws = words(query)
        if (ws.isEmpty()) return emptyList()
        val key = ws.maxByOrNull { it.length } ?: return emptyList()
        val groups = ArrayList<Group>()

        for (e in entries) {
            val t = e.folded
            val positions = ArrayList<Int>()
            var count = 0
            var lastChecked = -1
            var i = t.indexOf(key)
            while (i >= 0) {
                if (isWordStart(t, i)) {
                    val ps = t.lastIndexOf('\n', i) + 1
                    if (ps != lastChecked) {
                        lastChecked = ps
                        var pe = t.indexOf('\n', i)
                        if (pe < 0) pe = t.length
                        if (ws.all { w -> w == key || containsWordStart(t, w, ps, pe) }) {
                            count++
                            if (positions.size < MAX_HITS_PER_BOOK) positions.add(i)
                        }
                    }
                }
                i = t.indexOf(key, i + key.length)
            }
            if (count > 0) {
                val original = Storage.text(ctx, e.id)
                val hits = positions.map { p ->
                    Hit(p, (p.toLong() * 100 / maxOf(1, e.length)).toInt(), snippet(ctx, original, t, p, ws))
                }
                groups.add(Group(e.id, e.title, count, hits))
            }
        }
        groups.sortByDescending { it.count }
        return groups
    }

    private fun isWordStart(t: String, i: Int) = i == 0 || !t[i - 1].isLetterOrDigit()

    private fun containsWordStart(t: String, w: String, from: Int, to: Int): Boolean {
        var j = t.indexOf(w, from)
        while (j in from until to) {
            if (isWordStart(t, j)) return true
            j = t.indexOf(w, j + 1)
        }
        return false
    }

    /** Pedacito de texto alrededor de la coincidencia, con las palabras buscadas resaltadas. */
    private fun snippet(ctx: Context, original: String, folded: String, pos: Int, ws: List<String>): CharSequence {
        if (original.length != folded.length) return ""
        val ps = folded.lastIndexOf('\n', pos) + 1
        var pe = folded.indexOf('\n', pos)
        if (pe < 0) pe = folded.length
        var start = maxOf(ps, pos - 70)
        var end = minOf(pe, pos + 150)
        if (start > ps) {
            val sp = original.indexOf(' ', start)
            if (sp in start until pos) start = sp + 1
        }
        if (end < pe) {
            val sp = original.lastIndexOf(' ', end)
            if (sp > pos) end = sp
        }
        val sb = SpannableStringBuilder()
        if (start > ps) sb.append("…")
        val offset = sb.length
        sb.append(original, start, end)
        if (end < pe) sb.append("…")

        val bg = ContextCompat.getColor(ctx, R.color.hl_search_bg)
        val fg = ContextCompat.getColor(ctx, R.color.hl_search_fg)
        val part = folded.substring(start, end)
        for (w in ws) {
            var j = part.indexOf(w)
            while (j >= 0) {
                if (isWordStart(part, j)) {
                    var k = j + w.length
                    while (k < part.length && part[k].isLetterOrDigit()) k++
                    val a = offset + j
                    val b = offset + k
                    sb.setSpan(BackgroundColorSpan(bg), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.setSpan(ForegroundColorSpan(fg), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.setSpan(StyleSpan(Typeface.BOLD), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    j = part.indexOf(w, k)
                } else {
                    j = part.indexOf(w, j + 1)
                }
            }
        }
        return sb
    }
}
