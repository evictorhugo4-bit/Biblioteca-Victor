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

    fun extract(text: String, outline: List<String>, bookTitle: String): List<Heading> {
        val fromOutline = fromOutline(text, outline)
        if (fromOutline.size >= 3) return fromOutline
        val guessed = guess(text, bookTitle)
        return if (guessed.size >= fromOutline.size) guessed else fromOutline
    }

    /** Ubica en el texto cada título del índice del PDF, en orden. */
    private fun fromOutline(text: String, outline: List<String>): List<Heading> {
        if (outline.isEmpty()) return emptyList()
        val folded = SearchIndex.fold(text)
        val out = ArrayList<Heading>()
        var from = 0
        for (raw in outline) {
            val title = raw.trim().trimEnd('.', ':')
            if (title.length < 3 || title.length > 150 || onlyNumber.matches(title)) continue
            val key = SearchIndex.fold(title)
            var at = folded.indexOf(key, from)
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
