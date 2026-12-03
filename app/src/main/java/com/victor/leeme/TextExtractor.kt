package com.victor.leeme

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.text.PDFTextStripper
import org.jsoup.Jsoup

/** Lo que se sacó de un archivo o página: título, texto y autor (si se encontró). */
class Imported(
    val title: String,
    val text: String,
    val author: String = "",
    /** Títulos del índice interno del PDF (marcadores), si los tiene. */
    val outline: List<String> = emptyList()
) {
    /** Portada (primera página del PDF), si se pudo dibujar. */
    var cover: android.graphics.Bitmap? = null
}

/** Saca el texto de archivos (PDF / TXT) y de páginas web. */
object TextExtractor {

    fun fromUri(ctx: Context, uri: Uri): Imported {
        val name = queryName(ctx, uri) ?: "Documento"
        val type = ctx.contentResolver.getType(uri) ?: ""
        val isPdf = type == "application/pdf" || name.lowercase().endsWith(".pdf")
        val title = name.substringBeforeLast('.').replace('_', ' ').trim().ifBlank { "Documento" }
        if (isPdf) {
            val pdf = readPdf(ctx, uri)
            return Imported(title, clean(pdf.text, joinLines = true), pdf.author, pdf.outline)
        }
        val raw = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: throw IllegalStateException("No se pudo abrir el archivo")
        return Imported(title, clean(raw, joinLines = false))
    }

    private class PdfData(val text: String, val author: String, val outline: List<String>)

    /** Texto, autor (de los datos del PDF) e índice interno (marcadores del PDF), si los tiene. */
    private fun readPdf(ctx: Context, uri: Uri): PdfData {
        PDFBoxResourceLoader.init(ctx.applicationContext)
        val input = ctx.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("No se pudo abrir el PDF")
        return input.use { stream ->
            PDDocument.load(stream).use { doc ->
                val stripper = PDFTextStripper()
                stripper.setSortByPosition(true)
                val author = try { doc.documentInformation?.author?.trim() ?: "" } catch (e: Exception) { "" }
                val outline = ArrayList<String>()
                try {
                    doc.documentCatalog?.documentOutline?.let { collectOutline(it.firstChild, 0, outline) }
                } catch (e: Exception) {
                }
                val raw = stripper.getText(doc)
                // Sin marcadores: se lee la página "Índice"/"Contenido" del libro (con los renglones intactos)
                if (outline.size < 3) {
                    val toc = try { Headings.parseToc(raw.replace("\r\n", "\n").replace('\r', '\n')) } catch (e: Exception) { emptyList() }
                    if (toc.size > outline.size) {
                        outline.clear()
                        outline.addAll(toc)
                    }
                }
                PdfData(raw, cleanAuthor(author), outline)
            }
        }
    }

    /** Recorre los marcadores del PDF (capítulos, secciones, subsecciones). */
    private fun collectOutline(first: PDOutlineItem?, depth: Int, out: MutableList<String>) {
        var item = first
        var guard = 0
        while (item != null && guard++ < 5000 && out.size < 3000) {
            val t = item.title?.replace(Regex("\\s+"), " ")?.trim()
            if (!t.isNullOrEmpty()) out.add(t)
            if (depth < 3) collectOutline(item.firstChild, depth + 1, out)
            item = item.nextSibling
        }
    }

    /** Descarta "autores" que en realidad son nombres de programas o usuarios de PC. */
    private fun cleanAuthor(a: String): String {
        val low = a.lowercase()
        val junk = listOf("microsoft", "adobe", "user", "usuario", "admin", "owner", "pc", "word", "acrobat", "writer")
        if (a.length < 3 || a.length > 80 || junk.any { low == it || low.startsWith("$it ") }) return ""
        return a
    }

    fun fromUrl(url: String): Imported {
        val doc = Jsoup.connect(url)
            .userAgent("Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36")
            .timeout(20000)
            .followRedirects(true)
            .get()
        doc.select("script,style,noscript,nav,footer,header,aside,form,figure,iframe,button").remove()
        val root = doc.selectFirst("article") ?: doc.selectFirst("main") ?: doc.body()
        val tags = setOf("h1", "h2", "h3", "h4", "p", "li")
        val parts = root.select("h1,h2,h3,h4,p,li")
            .filter { el -> el.parents().none { it.normalName() in tags } }
            .map { it.text().trim() }
            .filter { it.length > 1 }
        val text = if (parts.isNotEmpty()) parts.joinToString("\n\n") else root.text()
        val title = doc.title().ifBlank { url }
        val author = (doc.selectFirst("meta[name=author]")?.attr("content")
            ?: doc.selectFirst("meta[property=article:author]")?.attr("content") ?: "").trim()
        val heads = root.select("h1,h2,h3,h4").map { it.text().trim() }.filter { it.length in 3..120 }
        return Imported(title, clean(text, joinLines = false), if (author.startsWith("http")) "" else author, heads)
    }

    /** Ordena el texto: une renglones cortados (típico de PDF), saca guiones de corte y espacios de más. */
    fun clean(raw: String, joinLines: Boolean): String {
        var t = raw.replace("\r\n", "\n").replace('\r', '\n').replace(' ', ' ')
        if (joinLines) {
            t = t.replace(Regex("(\\p{L})-\\n(\\p{Ll})"), "$1$2")
            val sb = StringBuilder()
            val lines = t.split('\n')
            // Largo típico de un renglón: un renglón bastante más corto termina un párrafo o es un título
            val lens = lines.map { it.trim().length }.filter { it > 0 }.sorted()
            val typical = if (lens.isEmpty()) 0 else lens[(lens.size * 3) / 4]
            var prevLen = 0
            for (line0 in lines) {
                val line = line0.trim()
                if (line.isEmpty()) {
                    if (sb.isNotEmpty() && !sb.endsWith("\n\n")) sb.append("\n\n")
                    prevLen = 0
                    continue
                }
                if (sb.isNotEmpty() && !sb.endsWith("\n")) {
                    val prev = sb.last()
                    val prevShort = typical > 20 && prevLen < typical * 0.65 && prev != '-' && prev != ','
                    if (prev in ".!?:»\"”" || prevShort) sb.append("\n\n") else sb.append(' ')
                }
                sb.append(line)
                prevLen = line.length
            }
            t = sb.toString()
        }
        t = t.replace(Regex("[ \\t]+"), " ")
            .replace(Regex(" *\\n *"), "\n")
            .replace(Regex("\\n{3,}"), "\n\n")
        return t.trim()
    }

    private fun queryName(ctx: Context, uri: Uri): String? = try {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    } catch (e: Exception) {
        null
    }
}
