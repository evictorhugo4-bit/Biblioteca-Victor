package com.victor.leeme

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.zip.GZIPInputStream

/** Una cita bíblica: libro (0–65), capítulo, y versículos (v1 = 0 → capítulo entero). */
data class Ref(val book: Int, val chap: Int, val v1: Int = 0, val v2: Int = 0) {
    fun label(): String {
        val name = Bible.NAMES[book]
        return when {
            v1 == 0 -> "$name $chap"
            v2 > v1 -> "$name $chap:$v1-$v2"
            else -> "$name $chap:$v1"
        }
    }

    /** ¿Esta cita y otra hablan de los mismos versículos? */
    fun overlaps(o: Ref): Boolean {
        if (book != o.book || chap != o.chap) return false
        if (v1 == 0 || o.v1 == 0) return true
        val a2 = if (v2 >= v1) v2 else v1
        val b2 = if (o.v2 >= o.v1) o.v2 else o.v1
        return v1 <= b2 && o.v1 <= a2
    }
}

/** Una cita encontrada dentro de un libro: dónde está y a qué pasaje apunta. */
class Cite(val start: Int, val end: Int, val ref: Ref)

/** La Biblia Reina-Valera 1909 (dominio público), incluida en la app. */
object Bible {

    const val VERSION = "RV1909"

    val NAMES = arrayOf(
        "Génesis", "Éxodo", "Levítico", "Números", "Deuteronomio", "Josué", "Jueces", "Rut",
        "1 Samuel", "2 Samuel", "1 Reyes", "2 Reyes", "1 Crónicas", "2 Crónicas", "Esdras", "Nehemías",
        "Ester", "Job", "Salmos", "Proverbios", "Eclesiastés", "Cantares", "Isaías", "Jeremías",
        "Lamentaciones", "Ezequiel", "Daniel", "Oseas", "Joel", "Amós", "Abdías", "Jonás", "Miqueas",
        "Nahúm", "Habacuc", "Sofonías", "Hageo", "Zacarías", "Malaquías",
        "Mateo", "Marcos", "Lucas", "Juan", "Hechos", "Romanos", "1 Corintios", "2 Corintios",
        "Gálatas", "Efesios", "Filipenses", "Colosenses", "1 Tesalonicenses", "2 Tesalonicenses",
        "1 Timoteo", "2 Timoteo", "Tito", "Filemón", "Hebreos", "Santiago", "1 Pedro", "2 Pedro",
        "1 Juan", "2 Juan", "3 Juan", "Judas", "Apocalipsis"
    )

    val CHAPTERS = intArrayOf(
        50, 40, 27, 36, 34, 24, 21, 4, 31, 24, 22, 25, 29, 36, 10, 13, 10, 42, 150, 31, 12, 8, 66, 52, 5, 48,
        12, 14, 3, 9, 1, 4, 7, 3, 3, 3, 2, 14, 4, 28, 16, 24, 21, 28, 16, 16, 13, 6, 6, 4, 4, 5, 3, 6, 4, 3,
        1, 13, 5, 5, 3, 5, 1, 1, 1, 22
    )

    /** Primer libro del Nuevo Testamento (Mateo). */
    const val NT_START = 39

    // ---------- Texto ----------

    private var loaded = false
    private lateinit var vBook: ByteArray
    private lateinit var vChap: ShortArray
    private lateinit var vNum: ShortArray
    private lateinit var vText: Array<String>
    private val chapterFirst = HashMap<Int, Int>()

    /** Carga la Biblia (la primera vez tarda un instante). */
    @Synchronized
    fun load(ctx: Context) {
        if (loaded) return
        val books = ArrayList<Byte>()
        val chaps = ArrayList<Short>()
        val nums = ArrayList<Short>()
        val texts = ArrayList<String>()
        ctx.assets.open("rv1909.tsv.gz").use { raw ->
            BufferedReader(InputStreamReader(GZIPInputStream(raw), Charsets.UTF_8)).useLines { lines ->
                for (line in lines) {
                    val p = line.split('\t', limit = 4)
                    if (p.size < 4) continue
                    val b = p[0].toInt()
                    val c = p[1].toInt()
                    val idx = texts.size
                    chapterFirst.putIfAbsent(b * 1000 + c, idx)
                    books.add(b.toByte())
                    chaps.add(c.toShort())
                    nums.add(p[2].toShort())
                    texts.add(p[3])
                }
            }
        }
        vBook = books.toByteArray()
        vChap = chaps.toShortArray()
        vNum = nums.toShortArray()
        vText = texts.toTypedArray()
        loaded = true
    }

    /** Los versículos de un capítulo: lista de (índice global, número de versículo, texto). */
    fun chapter(ctx: Context, book: Int, chap: Int): List<Triple<Int, Int, String>> {
        load(ctx)
        val first = chapterFirst[book * 1000 + chap] ?: return emptyList()
        val out = ArrayList<Triple<Int, Int, String>>()
        var i = first
        while (i < vText.size && vBook[i].toInt() == book && vChap[i].toInt() == chap) {
            out.add(Triple(i, vNum[i].toInt(), vText[i]))
            i++
        }
        return out
    }

    /** Índice global de un versículo (o -1). */
    fun indexOf(ctx: Context, book: Int, chap: Int, verse: Int): Int =
        chapter(ctx, book, chap).firstOrNull { it.second == verse }?.first ?: -1

    /** Qué versículo es un índice global. */
    fun refAt(ctx: Context, index: Int): Ref {
        load(ctx)
        val i = index.coerceIn(0, vText.size - 1)
        return Ref(vBook[i].toInt(), vChap[i].toInt(), vNum[i].toInt(), vNum[i].toInt())
    }

    fun verseText(ctx: Context, index: Int): String {
        load(ctx)
        return vText.getOrElse(index) { "" }
    }

    /** El texto de un pasaje, con el número de cada versículo. */
    fun passage(ctx: Context, r: Ref): String {
        val verses = chapter(ctx, r.book, r.chap)
        val pick = if (r.v1 == 0) verses else verses.filter { it.second >= r.v1 && it.second <= maxOf(r.v1, r.v2) }
        return pick.joinToString(" ") { "${it.second} ${it.third}" }
    }

    // ---------- Reconocer citas: "Romanos 8:28", "Ro 8.28", "1 Co 13", "Jn 3:16-18" ----------

    private val baseAliases: List<Pair<Int, List<String>>> = listOf(
        0 to listOf("genesis", "gen", "gn", "ge"),
        1 to listOf("exodo", "ex", "exo", "exod"),
        2 to listOf("levitico", "lev", "lv"),
        3 to listOf("numeros", "num", "nm"),
        4 to listOf("deuteronomio", "deut", "dt", "deu"),
        5 to listOf("josue", "jos"),
        6 to listOf("jueces", "jue", "jc"),
        7 to listOf("rut", "rt"),
        16 to listOf("ester", "est"),
        17 to listOf("job"),
        14 to listOf("esdras", "esd"),
        15 to listOf("nehemias", "neh"),
        18 to listOf("salmos", "salmo", "sal", "sl"),
        19 to listOf("proverbios", "prov", "pr", "pro"),
        20 to listOf("eclesiastes", "ecl", "ec"),
        21 to listOf("cantares", "cantar de los cantares", "cant", "cnt", "ct"),
        22 to listOf("isaias", "is", "isa"),
        23 to listOf("jeremias", "jer", "jr"),
        24 to listOf("lamentaciones", "lam", "lm"),
        25 to listOf("ezequiel", "ez", "eze"),
        26 to listOf("daniel", "dn", "dan"),
        27 to listOf("oseas", "os"),
        28 to listOf("joel", "jl"),
        29 to listOf("amos", "am"),
        30 to listOf("abdias", "abd"),
        31 to listOf("jonas", "jon"),
        32 to listOf("miqueas", "miq", "mi"),
        33 to listOf("nahum", "nah"),
        34 to listOf("habacuc", "hab"),
        35 to listOf("sofonias", "sof"),
        36 to listOf("hageo", "hag"),
        37 to listOf("zacarias", "zac"),
        38 to listOf("malaquias", "mal"),
        39 to listOf("mateo", "san mateo", "mt", "mat"),
        40 to listOf("marcos", "san marcos", "mr", "mc", "mar"),
        41 to listOf("lucas", "san lucas", "lc", "luc", "lu"),
        42 to listOf("juan", "san juan", "jn", "jua"),
        43 to listOf("hechos", "hch", "hech", "hec"),
        44 to listOf("romanos", "ro", "rom", "rm"),
        47 to listOf("galatas", "gal", "ga"),
        48 to listOf("efesios", "ef", "efe"),
        49 to listOf("filipenses", "fil", "flp"),
        50 to listOf("colosenses", "col"),
        55 to listOf("tito", "tit"),
        56 to listOf("filemon", "flm", "film"),
        57 to listOf("hebreos", "heb", "he"),
        58 to listOf("santiago", "stg", "sant", "sgo"),
        64 to listOf("judas", "jud"),
        65 to listOf("apocalipsis", "ap", "apoc", "apo")
    )

    /** Libros con número: (número, libro) → nombres. */
    private val numbered: List<Triple<Int, Int, List<String>>> = listOf(
        Triple(1, 8, listOf("samuel", "sam", "sa", "sm")), Triple(2, 9, listOf("samuel", "sam", "sa", "sm")),
        Triple(1, 10, listOf("reyes", "rey", "re", "ry")), Triple(2, 11, listOf("reyes", "rey", "re", "ry")),
        Triple(1, 12, listOf("cronicas", "cron", "cro", "cr")), Triple(2, 13, listOf("cronicas", "cron", "cro", "cr")),
        Triple(1, 45, listOf("corintios", "cor", "co")), Triple(2, 46, listOf("corintios", "cor", "co")),
        Triple(1, 51, listOf("tesalonicenses", "tes", "ts")), Triple(2, 52, listOf("tesalonicenses", "tes", "ts")),
        Triple(1, 53, listOf("timoteo", "tim", "ti")), Triple(2, 54, listOf("timoteo", "tim", "ti")),
        Triple(1, 59, listOf("pedro", "ped", "pe")), Triple(2, 60, listOf("pedro", "ped", "pe")),
        Triple(1, 61, listOf("juan", "jn", "jua")), Triple(2, 62, listOf("juan", "jn", "jua")),
        Triple(3, 63, listOf("juan", "jn", "jua"))
    )

    /** clave "n|nombre" → (libro, ¿es el nombre completo?) */
    private val aliasMap: Map<String, Pair<Int, Boolean>> by lazy {
        val m = HashMap<String, Pair<Int, Boolean>>()
        // "Completo" = nombre entero (no abreviatura): con esos alcanza el capítulo solo ("Salmo 23")
        for ((book, names) in baseAliases) names.forEachIndexed { i, n -> m["0|$n"] = book to (i == 0 || n.length >= 5) }
        for ((num, book, names) in numbered) names.forEachIndexed { i, n -> m["$num|$n"] = book to (i == 0) }
        m
    }

    private val citeRegex = Regex(
        "(?<![\\p{L}\\d])" +
            "((?:[123](?:\\s*(?:a|ra|era|da|o|ª|º)\\.?)?\\s*)|(?:i{1,3}\\s+)|(?:(?:primera|segunda|tercera|primero|segundo|tercero)\\s+(?:de\\s+)?))?" +
            "((?:san\\s+)?[a-z]{2,15}(?:\\s+de\\s+los\\s+cantares)?)\\.?\\s*" +
            "(\\d{1,3})(?!\\d)" +
            "(?:\\s*[:.]\\s*(\\d{1,3})(?!\\d)(?:\\s*[-–]\\s*(\\d{1,3})(?!\\d))?)?"
    )

    private fun ordinal(prefix: String): Int {
        val p = prefix.trim().replace(Regex("\\s+"), " ")
        return when {
            p.isEmpty() -> 0
            p.startsWith("1") || p == "i" || p.startsWith("primer") -> 1
            p.startsWith("2") || p == "ii" || p.startsWith("segund") -> 2
            p.startsWith("3") || p == "iii" || p.startsWith("tercer") -> 3
            else -> 0
        }
    }

    /**
     * Busca citas bíblicas en un texto.
     * strict = true (dentro de libros): el nombre tiene que empezar con mayúscula, y las abreviaturas
     * necesitan versículo ("Ro 8:28"), para no confundir palabras comunes con citas.
     */
    fun findCites(text: String, strict: Boolean = true, limit: Int = 20000): List<Cite> {
        val folded = SearchIndex.fold(text)
        val out = ArrayList<Cite>()
        var from = 0
        while (from < folded.length) {
            val m = citeRegex.find(folded, from) ?: break
            // Si no resulta ser una cita, se sigue buscando desde la letra siguiente (no se saltea nada)
            from = m.range.first + 1
            val prefix = m.groupValues[1]
            val name = m.groupValues[2].replace(Regex("\\s+"), " ")
            val num = ordinal(prefix)
            var hit = aliasMap["$num|$name"]
            var usedPrefix = num != 0
            if (hit == null && num != 0) {
                // El número no era parte del nombre (ej. "capítulo 3 Juan 4:5")
                hit = aliasMap["0|$name"]
                usedPrefix = false
            }
            if (hit == null) continue
            val (book, full) = hit
            val chap = m.groupValues[3].toInt()
            val v1 = m.groupValues[4].toIntOrNull() ?: 0
            val v2 = m.groupValues[5].toIntOrNull() ?: 0
            if (chap < 1 || chap > CHAPTERS[book] || v1 > 176) continue
            if (strict && v1 == 0 && !full) continue
            val nameStart = m.groups[2]!!.range.first
            if (strict && !text[nameStart].isUpperCase() && !(usedPrefix && text[m.range.first].isDigit())) continue
            val start = if (usedPrefix) m.range.first else nameStart
            out.add(Cite(start, m.range.last + 1, Ref(book, chap, v1, if (v2 > v1) v2 else 0)))
            from = m.range.last + 1
            if (out.size >= limit) break
        }
        return out
    }

    /** Entiende lo que escribís en la Guía de pasaje: "romanos 8:28", "jn 3", "1 co 13:4-7". */
    fun parseQuery(q: String): Ref? = findCites(q.trim(), strict = false, limit = 1).firstOrNull()?.ref

    // ---------- Citas de cada libro (se guardan para no buscarlas de nuevo) ----------

    private fun citesFile(ctx: Context, id: String) = File(Storage.docsDir(ctx), "$id.citas.json")

    fun citesFor(ctx: Context, id: String): List<Cite> {
        val f = citesFile(ctx, id)
        if (f.exists()) {
            try {
                val arr = JSONArray(f.readText())
                return (0 until arr.length()).map {
                    val o = arr.getJSONObject(it)
                    Cite(o.getInt("s"), o.getInt("e"), Ref(o.getInt("b"), o.getInt("c"), o.getInt("v"), o.getInt("w")))
                }
            } catch (e: Exception) {
            }
        }
        val list = findCites(Storage.text(ctx, id))
        val arr = JSONArray()
        for (c in list) {
            arr.put(
                JSONObject().put("s", c.start).put("e", c.end).put("b", c.ref.book).put("c", c.ref.chap)
                    .put("v", c.ref.v1).put("w", c.ref.v2)
            )
        }
        try { f.writeText(arr.toString()) } catch (e: Exception) { }
        return list
    }

    /** Olvida las citas guardadas de un libro (después de editar su texto). */
    fun forgetCites(ctx: Context, id: String) {
        citesFile(ctx, id).delete()
    }
}
