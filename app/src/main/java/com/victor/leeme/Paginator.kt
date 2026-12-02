package com.victor.leeme

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.DisplayMetrics
import android.util.TypedValue
import androidx.core.content.res.ResourcesCompat
import java.util.Locale

/** Un pedazo de párrafo que entra en una página. */
class Slice(val para: Int, val start: Int, val end: Int, val indent: Boolean, val heading: Boolean)

/** Una página del libro: uno o más pedazos de párrafo. */
class Page(val slices: List<Slice>) {
    val start: Int get() = slices.first().start
    val end: Int get() = slices.last().end
}

/**
 * Arma las páginas como un libro: mide renglón por renglón con la misma letra,
 * interlineado y márgenes que se usan para dibujar, y corta cuando la hoja se llena.
 */
object Paginator {

    const val LINE_SPACING = 1.5f
    const val HEADING_SCALE = 1.15f

    /** Título o subtítulo: renglón corto sin punto final (ej: "Capítulo 3", "La gracia de Dios"). */
    fun isHeading(t: TextStructure, idx: Int): Boolean {
        val p = t.paragraphs[idx]
        val len = p[1] - p[0]
        if (len > 80) return false
        val last = t.text[p[1] - 1]
        if (last in ".,;:…!?»\"”)") return false
        var words = 1
        for (i in p[0] until p[1]) if (t.text[i] == ' ') words++
        return words <= 10
    }

    fun hasIndent(t: TextStructure, idx: Int): Boolean =
        !isHeading(t, idx) && idx > 0 && !isHeading(t, idx - 1)

    fun indentPx(fontSp: Float, dm: DisplayMetrics): Int =
        (fontSp * 1.6f * dm.density).toInt()

    fun padTop(heading: Boolean, dm: DisplayMetrics): Int = ((if (heading) 22 else 2) * dm.density).toInt()

    fun padBottom(heading: Boolean, dm: DisplayMetrics): Int = ((if (heading) 10 else 2) * dm.density).toInt()

    fun textPx(fontSp: Float, heading: Boolean, dm: DisplayMetrics): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, if (heading) fontSp * HEADING_SCALE else fontSp, dm)

    private var regular: Typeface = Typeface.SERIF
    private var bold: Typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)

    /** Carga la letra de libro (Gelasio, parecida a Georgia). Llamar al abrir la pantalla. */
    fun init(ctx: Context) {
        val family = try { ResourcesCompat.getFont(ctx, R.font.libro) } catch (e: Exception) { null }
        if (family != null) {
            regular = Typeface.create(family, Typeface.NORMAL)
            bold = Typeface.create(family, Typeface.BOLD)
        }
    }

    fun typeface(heading: Boolean): Typeface = if (heading) bold else regular

    private fun paint(fontSp: Float, heading: Boolean, dm: DisplayMetrics) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = textPx(fontSp, heading, dm)
        typeface = typeface(heading)
        textLocale = Locale("es")
    }

    /**
     * Devuelve las páginas, o null si se canceló (por ejemplo, cambiaron la letra mientras se armaba).
     * Llamar fuera del hilo principal.
     */
    fun paginate(
        t: TextStructure,
        widthPx: Int,
        heightPx: Int,
        fontSp: Float,
        dm: DisplayMetrics,
        cancelled: () -> Boolean
    ): List<Page>? {
        if (widthPx <= 0 || heightPx <= 0) return emptyList()
        val normalPaint = paint(fontSp, false, dm)
        val headingPaint = paint(fontSp, true, dm)
        val pages = ArrayList<Page>()
        var cur = ArrayList<Slice>()
        var used = 0

        for (idx in t.paragraphs.indices) {
            if (idx % 40 == 0 && cancelled()) return null
            val p = t.paragraphs[idx]
            val heading = isHeading(t, idx)
            val indent = hasIndent(t, idx)
            val top = padTop(heading, dm)
            val bottom = padBottom(heading, dm)
            val text = t.text.substring(p[0], p[1])
            val layout = buildLayout(text, if (heading) headingPaint else normalPaint, widthPx, heading,
                if (indent) indentPx(fontSp, dm) else 0)

            var line = 0
            var sliceStartLine = 0
            var sliceHeight = top
            while (line < layout.lineCount) {
                val lh = layout.getLineBottom(line) - layout.getLineTop(line)
                val isLast = line == layout.lineCount - 1
                val need = sliceHeight + lh + (if (isLast) bottom else 0)
                val pageHasSomething = cur.isNotEmpty() || line > sliceStartLine
                if (used + need > heightPx && pageHasSomething) {
                    if (line > sliceStartLine) {
                        cur.add(
                            Slice(idx, p[0] + layout.getLineStart(sliceStartLine), p[0] + layout.getLineStart(line),
                                indent && sliceStartLine == 0, heading)
                        )
                    }
                    pages.add(Page(cur))
                    cur = ArrayList()
                    used = 0
                    sliceStartLine = line
                    sliceHeight = 0 // la continuación de un párrafo no lleva margen arriba
                    continue
                }
                sliceHeight += lh
                line++
            }
            cur.add(
                Slice(idx, p[0] + layout.getLineStart(sliceStartLine), p[1], indent && sliceStartLine == 0, heading)
            )
            used += sliceHeight + bottom
        }
        if (cur.isNotEmpty()) pages.add(Page(cur))
        return pages
    }

    private fun buildLayout(text: String, paint: TextPaint, width: Int, heading: Boolean, indent: Int): StaticLayout {
        val b = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(if (heading) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, LINE_SPACING)
            .setIncludePad(true)
            .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
            .setJustificationMode(if (heading) Layout.JUSTIFICATION_MODE_NONE else Layout.JUSTIFICATION_MODE_INTER_WORD)
        if (indent > 0) b.setIndents(intArrayOf(indent, 0), null)
        if (Build.VERSION.SDK_INT >= 28) b.setUseLineSpacingFromFallbacks(true)
        return b.build()
    }

    /** Página que contiene una posición del texto. */
    fun pageAt(pages: List<Page>, pos: Int): Int {
        var lo = 0
        var hi = pages.size - 1
        var ans = 0
        while (lo <= hi) {
            val m = (lo + hi) ushr 1
            if (pages[m].start <= pos) {
                ans = m; lo = m + 1
            } else {
                hi = m - 1
            }
        }
        return ans
    }
}
