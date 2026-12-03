package com.victor.leeme

import android.content.Context
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.zip.GZIPInputStream

/** Una palabra del diccionario Strong (hebreo o griego). */
class LexEntry(
    val code: String,
    val lemma: String,
    val translit: String,
    val pron: String,
    val definition: String,
    val kjv: String,
    val derivation: String
) {
    val hebrew: Boolean get() = code.startsWith("H")
    val language: String get() = if (hebrew) "Hebreo" else "Griego"
}

/** Una palabra de un versículo y su número Strong: "gracia" → G5485. */
class WordSpan(val start: Int, val end: Int, val codes: List<String>)

/**
 * Estudio de palabra (como el de Logos): qué palabra hebrea o griega hay detrás de cada
 * palabra de la RV1909, qué significa, cómo se traduce y dónde aparece en toda la Biblia.
 */
object WordStudy {

    private var spansRaw: Array<String>? = null
    private var lexicon: HashMap<String, LexEntry>? = null
    private var concordance: HashMap<String, IntArray>? = null

    @Synchronized
    private fun raw(ctx: Context): Array<String> {
        spansRaw?.let { return it }
        Bible.load(ctx)
        val list = ArrayList<String>(31000)
        ctx.assets.open("palabras.tsv.gz").use { input ->
            BufferedReader(InputStreamReader(GZIPInputStream(input), Charsets.UTF_8)).useLines { lines ->
                for (line in lines) {
                    val tab = line.indexOf('\t')
                    if (tab < 0) continue
                    val idx = line.substring(0, tab).toIntOrNull() ?: continue
                    while (list.size < idx) list.add("")
                    list.add(line.substring(tab + 1))
                }
            }
        }
        val arr = list.toTypedArray()
        spansRaw = arr
        return arr
    }

    private fun parseSpans(s: String): List<WordSpan> {
        if (s.isEmpty()) return emptyList()
        return s.split(';').mapNotNull { part ->
            val p = part.split(':')
            if (p.size < 3) null else WordSpan(p[0].toInt(), p[1].toInt(), p[2].split('+'))
        }
    }

    /** Las palabras con número Strong de un versículo. */
    fun spans(ctx: Context, verseIndex: Int): List<WordSpan> =
        parseSpans(raw(ctx).getOrElse(verseIndex) { "" })

    /** La palabra que está en una posición del versículo (o null). */
    fun spanAt(ctx: Context, verseIndex: Int, offset: Int): WordSpan? =
        spans(ctx, verseIndex).firstOrNull { offset >= it.start && offset < it.end }

    @Synchronized
    fun lex(ctx: Context, code: String): LexEntry? {
        val map = lexicon ?: HashMap<String, LexEntry>(15000).also { m ->
            ctx.assets.open("lexico.tsv.gz").use { input ->
                BufferedReader(InputStreamReader(GZIPInputStream(input), Charsets.UTF_8)).useLines { lines ->
                    for (line in lines) {
                        val p = line.split('\t')
                        if (p.size < 7) continue
                        m[p[0]] = LexEntry(p[0], p[1], p[2], p[3], p[4], p[5], p[6])
                    }
                }
            }
            lexicon = m
        }
        return map[code]
    }

    /** En qué versículos aparece una palabra hebrea o griega (toda la Biblia). */
    @Synchronized
    fun occurrences(ctx: Context, code: String): IntArray {
        val conc = concordance ?: run {
            val tmp = HashMap<String, ArrayList<Int>>(14000)
            val all = raw(ctx)
            for (i in all.indices) {
                for (sp in parseSpans(all[i])) for (c in sp.codes) {
                    val l = tmp.getOrPut(c) { ArrayList() }
                    if (l.isEmpty() || l[l.size - 1] != i) l.add(i)
                }
            }
            HashMap<String, IntArray>(tmp.size).also { m ->
                for ((k, v) in tmp) m[k] = v.toIntArray()
                concordance = m
            }
        }
        return conc[code] ?: IntArray(0)
    }

    private val leading = Regex(
        "^((y|e|o|u|ni|el|la|los|las|lo|un|una|unos|unas|de|del|al|a|á|en|con|por|para|que|sus|su|mi|mis|tu|tus|se|le|les|me|te|nos|os)\\s+)+",
        RegexOption.IGNORE_CASE
    )

    /** Cómo traduce la RV1909 esa palabra: "gracia" 122 veces, "favor" 8 veces… */
    fun renderings(ctx: Context, code: String): List<Pair<String, Int>> {
        val counts = HashMap<String, Int>()
        for (v in occurrences(ctx, code)) {
            val text = Bible.verseText(ctx, v)
            for (sp in spans(ctx, v)) {
                if (code !in sp.codes) continue
                var w = text.substring(sp.start.coerceIn(0, text.length), sp.end.coerceIn(0, text.length))
                    .lowercase().trim().trim(',', '.', ';', ':', '¿', '?', '¡', '!', '(', ')')
                val stripped = w.replace(leading, "").trim()
                if (stripped.isNotEmpty()) w = stripped
                if (w.isNotEmpty()) counts[w] = (counts[w] ?: 0) + 1
            }
        }
        return counts.entries.sortedByDescending { it.value }.map { it.key to it.value }
    }

    // ---------- Traducción al español de las definiciones (se guarda para no repetir) ----------

    private fun cacheFile(ctx: Context) = File(ctx.filesDir, "definiciones_es.json")

    @Synchronized
    fun cachedSpanish(ctx: Context, code: String): String? = try {
        val f = cacheFile(ctx)
        if (f.exists()) JSONObject(f.readText()).optString(code, "").ifEmpty { null } else null
    } catch (e: Exception) {
        null
    }

    @Synchronized
    fun saveSpanish(ctx: Context, code: String, text: String) {
        try {
            val f = cacheFile(ctx)
            val o = if (f.exists()) JSONObject(f.readText()) else JSONObject()
            o.put(code, text)
            f.writeText(o.toString())
        } catch (e: Exception) {
        }
    }
}
