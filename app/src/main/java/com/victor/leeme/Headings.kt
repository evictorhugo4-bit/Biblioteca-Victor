package com.victor.leeme

import org.json.JSONArray
import org.json.JSONObject

/** Un título interno de un libro (capítulo, sección) y dónde empieza en el texto. */
class Heading(val title: String, val pos: Int)

/**
 * Escanea un libro y saca sus títulos internos.
 * 1) Si el PDF trae índice propio (marcadores), usa esos títulos y los ubica en el texto.
 * 2) Si no, busca renglones que parecen títulos: cortos, sin punto final, que empiezan con mayúscula.
 */
object Headings {

    private val chapterWord = Regex(
        "^(cap[ií]tulo|cap\\.|parte|lecci[oó]n|secci[oó]n|tema|unidad|libro)\\s+[\\wivxlcIVXLC.]+\\.?$",
        RegexOption.IGNORE_CASE
    )
    private val onlyNumber = Regex("^[\\divxlcdmIVXLCDM.\\-–— ]+$")

    /**
     * Orden de preferencia:
     * 1) el índice que trae el PDF (marcadores),
     * 2) la página "Índice" / "Contenido" impresa en el libro,
     * 3) renglones con forma de título.
     */
    fun extract(text: String, outline: List<String>, bookTitle: String): List<Heading> {
        val fromOutline = fromOutline(text, outline)
        if (fromOutline.size >= 3) return fromOutline
        val fromToc = fromOutline(text, parseToc(text))
        if (fromToc.size >= 3) return fromToc
        val guessed = guess(text, bookTitle)
        return listOf(guessed, fromToc, fromOutline).maxByOrNull { it.size } ?: emptyList()
    }

    // ---------- Página de índice impresa ----------

    private val tocHeader = Regex(
        "^(indice|indice general|indice de contenidos?|contenidos?|tabla de contenidos?|sumario)\\s*[:.]?$"
    )
    private val tocLine = Regex("^(.*?\\p{L}.*?)(?:\\s*[.·…_\\-]{2,}\\s*|\\s+)(\\d{1,4})$")
    private val tocLeader = Regex("(\\p{L}[^\\n]{1,120}?)\\s*[.·…_]{3,}\\s*(\\d{1,4})")

    /**
     * Lee la página de "Índice" o "Contenido" del libro y separa cada título.
     * Ej: "La gracia y la ley ........ 41" → "La gracia y la ley".
     */
    fun parseToc(text: String): List<String> {
        val lines = text.split('\n')
        var best: List<String> = emptyList()
        for (i in lines.indices) {
            val head = SearchIndex.fold(lines[i].trim())
            val alone = head.length <= 30 && tocHeader.matches(head)
            // Índice pegado en un solo párrafo: "ÍNDICE Introducción ..... 7 La gracia ..... 15"
            val glued = !alone && tocStart.containsMatchIn(head) && head.contains("...")
            if (!alone && !glued) continue
            // Renglón por renglón: "Título .... 15"
            val found = ArrayList<String>()
            var misses = 0
            var j = i + 1
            while (j < lines.size && j < i + 800 && found.size < 600) {
                val line = lines[j].trim()
                j++
                if (line.isEmpty()) continue
                val m = tocLine.matchEntire(line)
                val title = m?.groupValues?.get(1)?.let { cleanTitle(it) }
                if (title != null) {
                    found.add(title)
                    misses = 0
                } else if (found.size >= 3 && ++misses > 12) {
                    break
                } else if (found.isEmpty() && j > i + 40) {
                    break
                }
            }
            // Si los renglones quedaron pegados, se separa por los puntitos "......"
            if (found.size < 3) {
                val start = lines.take(if (glued) i else i + 1).sumOf { it.length + 1 }
                val window = text.substring(start.coerceAtMost(text.length), (start + 8000).coerceAtMost(text.length))
                found.clear()
                for (m in tocLeader.findAll(window)) {
                    cleanTitle(m.groupValues[1])?.let { found.add(it) }
                    if (found.size >= 600) break
                }
            }
            if (found.size > best.size) best = found.toList()
        }
        return best.distinct()
    }

    private val tocStart = Regex("^(indice general|indice|contenidos?|sumario|tabla de contenidos?)\\b")

    private fun cleanTitle(raw: String): String? {
        var t = raw.trim().trimEnd('.', '·', '…', '_', '-', ' ', ',').replace(Regex("\\s+"), " ")
        // Saca la palabra "Índice" si quedó pegada al primer título
        val firstWord = t.substringBefore(' ')
        if (firstWord.length > 3 && firstWord == firstWord.uppercase()) {
            tocStart.find(SearchIndex.fold(t))?.let { m ->
                if (m.range.last + 1 < t.length) t = t.substring(m.range.last + 1).trim()
            }
        }
        if (t.length < 2 || t.length > 120) return null
        if (t.count { it.isLetter() } < 2) return null
        if (tocHeader.matches(SearchIndex.fold(t))) return null
        return t
    }

    /** Ubica en el texto cada título del índice del PDF, en orden. */
    private fun fromOutline(text: String, outline: List<String>): List<Heading> {
        if (outline.isEmpty()) return emptyList()
        val folded = SearchIndex.fold(text)
        val out = ArrayList<Heading>()
        // Los títulos aparecen primero en la página de índice; el capítulo de verdad está después.
        // Si casi todos aparecen amontonados en un mismo lugar, ese lugar es el índice y se saltea.
        val firsts = outline.map { SearchIndex.fold(it.trim().trimEnd('.', ':')) }
            .filter { it.length >= 3 }.map { folded.indexOf(it) }.filter { it >= 0 }.sorted()
        var skipTo = 0
        if (firsts.size >= 3) {
            val gaps = firsts.zipWithNext { a, b -> b - a }.sorted()
            val medianGap = gaps[gaps.size / 2]
            if (medianGap < 250) skipTo = firsts.last() + 1
        }
        var from = skipTo
        for (raw in outline) {
            val title = raw.trim().trimEnd('.', ':')
            if (title.length < 3 || title.length > 150 || onlyNumber.matches(title)) continue
            val key = SearchIndex.fold(title)
            var at = folded.indexOf(key, from)
            if (at < 0 && skipTo > 0) at = folded.indexOf(key, skipTo)
            if (at < 0) at = folded.indexOf(key)
            if (at < 0) {
                // A veces el título del índice no aparece igual en el texto: se prueba con el comienzo
                val shortKey = key.take(25)
                if (shortKey.length >= 8) {
                    at = folded.indexOf(shortKey, from)
                    if (at < 0) at = folded.indexOf(shortKey)
                }
            }
            if (at >= 0) {
                out.add(Heading(title, at))
                if (at >= from) from = at + key.length
            }
        }
        return out.sortedBy { it.pos }.distinctBy { it.pos }
    }

    /** Busca renglones con forma de título. */
    private fun guess(text: String, bookTitle: String): List<Heading> {
        class Cand(val title: String, val pos: Int, val key: String)
        val cands = ArrayList<Cand>()
        var i = 0
        val n = text.length
        while (i < n) {
            var j = text.indexOf('\n', i)
            if (j < 0) j = n
            val line = text.substring(i, j).trim()
            if (line.isNotEmpty()) {
                val start = i + text.substring(i, j).indexOf(line.first())
                if (looksLikeHeading(line)) cands.add(Cand(line, start, SearchIndex.fold(line)))
            }
            i = j + 1
        }
        // Lo que se repite en muchas páginas es el encabezado de página (ej. el nombre del libro): se descarta
        val counts = cands.groupingBy { it.key }.eachCount()
        val titleKey = SearchIndex.fold(bookTitle.trim())
        val clean = cands.filter { (counts[it.key] ?: 0) <= 2 && it.key != titleKey }

        // "Capítulo 3" + "La gracia y la ley" en el renglón siguiente → "Capítulo 3: La gracia y la ley"
        val out = ArrayList<Heading>()
        var k = 0
        while (k < clean.size) {
            val c = clean[k]
            val next = clean.getOrNull(k + 1)
            if (chapterWord.matches(c.title) && next != null && next.pos - (c.pos + c.title.length) < 6 &&
                !chapterWord.matches(next.title)
            ) {
                out.add(Heading(c.title.trimEnd('.', ':') + ": " + next.title, c.pos))
                k += 2
            } else {
                out.add(Heading(c.title, c.pos))
                k++
            }
            if (out.size >= 3000) break
        }
        return out
    }

    private fun looksLikeHeading(line: String): Boolean {
        if (line.length < 3 || line.length > 90) return false
        val last = line.last()
        if (last in ".,;…" && !chapterWord.matches(line)) return false
        if (onlyNumber.matches(line)) return false
        val first = line.first()
        if (!(first.isUpperCase() || first.isDigit() || first == '¿' || first == '¡' || first == '"' || first == '«')) {
            return false
        }
        val letters = line.count { it.isLetter() }
        if (letters < 3 || letters < line.length * 0.6) return false
        val words = line.split(' ').count { it.isNotBlank() }
        if (words > 12) return false
        // Un renglón con mayúscula al principio y algún punto en el medio suele ser una oración, no un título
        if (line.dropLast(1).contains(". ") && !chapterWord.containsMatchIn(line)) return false
        return true
    }

    // ---------- Guardar / leer ----------

    fun toJson(list: List<Heading>): String {
        val arr = JSONArray()
        for (h in list) arr.put(JSONObject().put("t", h.title).put("p", h.pos))
        return arr.toString()
    }

    fun fromJson(json: String): List<Heading> = try {
        val arr = JSONArray(json)
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Heading(o.getString("t"), o.getInt("p"))
        }
    } catch (e: Exception) {
        emptyList()
    }

    // ---------- Palabras clave para el índice maestro ----------

    private val stop = setOf(
        "el", "la", "los", "las", "lo", "un", "una", "unos", "unas", "de", "del", "al", "a", "y", "e", "o", "u",
        "en", "con", "por", "para", "sin", "sobre", "entre", "hacia", "desde", "hasta", "segun", "tras", "ante",
        "bajo", "contra", "que", "como", "cual", "cuales", "quien", "quienes", "cuando", "donde", "porque",
        "su", "sus", "mi", "mis", "tu", "tus", "nuestro", "nuestra", "nuestros", "nuestras", "se", "le", "les",
        "nos", "me", "te", "es", "son", "fue", "ser", "era", "esta", "estan", "hay", "ha", "han", "he",
        "este", "estos", "estas", "ese", "esa", "esos", "esas", "aquel", "aquella", "otro", "otra", "otros",
        "otras", "mas", "pero", "ni", "no", "si", "ya", "muy", "todo", "toda", "todos", "todas", "cada",
        "parte", "capitulo", "cap", "seccion", "leccion", "tema", "unidad", "libro", "introduccion", "prologo",
        "prefacio", "indice", "contenido", "conclusion", "conclusiones", "apendice", "anexo", "bibliografia",
        "notas", "nota", "pagina", "primera", "primero", "primer", "segunda", "segundo", "tercera", "tercero",
        "cuarta", "cuarto", "quinta", "quinto", "sexta", "sexto", "vol", "volumen", "uno", "dos", "tres",
        "cuatro", "cinco", "seis", "siete", "ocho", "nueve", "diez", "the", "of", "and", "to", "in", "a"
    )

    private val roman = Regex("^m{0,3}(cm|cd|d?c{0,3})(xc|xl|l?x{0,3})(ix|iv|v?i{0,3})$")

    /** Palabras importantes de un título, ya pasadas a minúscula y sin tildes. */
    fun keywords(title: String): List<String> =
        SearchIndex.fold(title).split(Regex("[^\\p{L}]+"))
            .filter { it.length >= 2 && it !in stop && !roman.matches(it) }
            .distinct()
}
