package com.victor.leeme

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import org.jsoup.Jsoup

/** Lo que se sacó de un archivo o página: título, texto y autor (si se encontró). */
class Imported(val title: String, val text: String, val author: String = "")

/** Saca el texto de archivos (PDF / TXT) y de páginas web. */
object TextExtractor {

    fun fromUri(ctx: Context, uri: Uri): Imported {
        val name = queryName(ctx, uri) ?: "Documento"
        val type = ctx.contentResolver.getType(uri) ?: ""
        val isPdf = type == "application/pdf" || name.lowercase().endsWith(".pdf")
        val title = name.substringBeforeLast('.').replace('_', ' ').trim().ifBlank { "Documento" }
        if (isPdf) {
            val (raw, author) = readPdf(ctx, uri)
            return Imported(title, clean(raw, joinLines = true), author)
        }
        val raw = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: throw IllegalStateException("No se pudo abrir el archivo")
        return Imported(title, clean(raw, joinLines = false))
    }

    /** Devuelve (texto, autor). El autor sale de los datos del PDF, si los tiene. */
    private fun readPdf(ctx: Context, uri: Uri): Pair<String, String> {
        PDFBoxResourceLoader.init(ctx.applicationContext)
        val input = ctx.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("No se pudo abrir el PDF")
        return input.use { stream ->
            PDDocument.load(stream).use { doc ->
                val stripper = PDFTextStripper()
                stripper.setSortByPosition(true)
                val author = try { doc.documentInformation?.author?.trim() ?: "" } catch (e: Exception) { "" }
                stripper.getText(doc) to cleanAuthor(author)
            }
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
        return Imported(title, clean(text, joinLines = false), if (author.startsWith("http")) "" else author)
    }

    /** Ordena el texto: une renglones cortados (típico de PDF), saca guiones de corte y espacios de más. */
    fun clean(raw: String, joinLines: Boolean): String {
        var t = raw.replace("\r\n", "\n").replace('\r', '\n').replace(' ', ' ')
        if (joinLines) {
            t = t.replace(Regex("(\\p{L})-\\n(\\p{Ll})"), "$1$2")
            val sb = StringBuilder()
            for (line0 in t.split('\n')) {
                val line = line0.trim()
                if (line.isEmpty()) {
                    if (sb.isNotEmpty() && !sb.endsWith("\n\n")) sb.append("\n\n")
                    continue
                }
                if (sb.isNotEmpty() && !sb.endsWith("\n")) {
                    val prev = sb.last()
                    if (prev in ".!?:»\"”") sb.append("\n\n") else sb.append(' ')
                }
                sb.append(line)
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
