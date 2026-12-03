package com.victor.leeme

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.text.style.SuperscriptSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * La Biblia (RV1909) en pantalla: elegís libro y capítulo, tocás un versículo para
 * resaltarlo, anotarlo, copiarlo o abrir la Guía de pasaje.
 * Se usa sola (pantalla Biblia) o a la par de un libro (pantalla dividida).
 */
class BiblePanel(
    private val activity: AppCompatActivity,
    private var look: Look,
    private val onClose: (() -> Unit)? = null
) : LinearLayout(activity) {

    var book = 42
        private set
    var chap = 3
        private set
    private var focus: Ref? = null
    private var verses: List<Triple<Int, Int, String>> = emptyList()
    private var notes: Map<Int, Note> = emptyMap()
    private var fontSp = 18f

    private val header = LinearLayout(activity)
    private val title = TextView(activity)
    private val prev = ImageButton(activity)
    private val next = ImageButton(activity)
    private val close = ImageButton(activity)
    private val list = RecyclerView(activity)
    private val lm = LinearLayoutManager(activity)
    private val adapter = VerseAdapter()
    private val prefs = activity.getSharedPreferences("settings", Context.MODE_PRIVATE)

    init {
        orientation = VERTICAL
        val d = resources.displayMetrics.density
        book = prefs.getInt("bibleBook", 42).coerceIn(0, 65)
        chap = prefs.getInt("bibleChap", 3).coerceIn(1, Bible.CHAPTERS[book])
        fontSp = prefs.getFloat("font", 20f) - 1f

        header.orientation = HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        header.setPadding((4 * d).toInt(), 0, (4 * d).toInt(), 0)
        fun iconButton(b: ImageButton, icon: Int, desc: String) {
            b.setImageResource(icon)
            b.contentDescription = desc
            b.setBackgroundResource(android.R.color.transparent)
            b.layoutParams = LayoutParams((44 * d).toInt(), (44 * d).toInt())
        }
        iconButton(prev, R.drawable.ic_prev, "Capítulo anterior")
        iconButton(next, R.drawable.ic_next, "Capítulo siguiente")
        iconButton(close, R.drawable.ic_close, "Cerrar la Biblia")
        title.layoutParams = LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        title.gravity = Gravity.CENTER
        title.typeface = Paginator.typeface(true)
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        title.setPadding(0, (10 * d).toInt(), 0, (10 * d).toInt())
        title.setOnClickListener { chooseBook() }
        prev.setOnClickListener { step(-1) }
        next.setOnClickListener { step(1) }
        close.setOnClickListener { onClose?.invoke() }
        header.addView(prev)
        header.addView(title)
        header.addView(next)
        if (onClose != null) header.addView(close)
        addView(header, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        list.layoutManager = lm
        list.adapter = adapter
        list.clipToPadding = false
        list.setPadding(0, (4 * d).toInt(), 0, (24 * d).toInt())
        addView(list, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        applyLook(look)
        load()
    }

    fun applyLook(l: Look) {
        look = l
        setBackgroundColor(look.page)
        header.setBackgroundColor(look.bar)
        title.setTextColor(look.text)
        val tint = ColorStateList.valueOf(look.muted)
        prev.imageTintList = tint
        next.imageTintList = tint
        close.imageTintList = tint
        @Suppress("NotifyDataSetChanged")
        adapter.notifyDataSetChanged()
    }

    /** Abre un pasaje y lo marca (por ejemplo, al tocar una cita en un libro). */
    fun open(ref: Ref) {
        book = ref.book
        chap = ref.chap
        focus = if (ref.v1 > 0) ref else null
        load()
    }

    fun refresh() = load()

    private fun step(delta: Int) {
        var b = book
        var c = chap + delta
        if (c < 1) {
            b = (b - 1).coerceAtLeast(0); c = if (b == book) 1 else Bible.CHAPTERS[b]
        } else if (c > Bible.CHAPTERS[b]) {
            b = (b + 1).coerceAtMost(65); c = if (b == book) Bible.CHAPTERS[b] else 1
        }
        book = b
        chap = c
        focus = null
        load()
    }

    private fun load() {
        title.text = "${Bible.NAMES[book]} $chap  ▾"
        prefs.edit().putInt("bibleBook", book).putInt("bibleChap", chap).apply()
        val b = book
        val c = chap
        Thread {
            val vs = Bible.chapter(activity, b, c)
            val idx = vs.map { it.first }.toSet()
            val ns = Notes.forDoc(activity, Notes.BIBLE).filter { it.start in idx }.associateBy { it.start }
            post {
                if (b != book || c != chap) return@post
                verses = vs
                notes = ns
                @Suppress("NotifyDataSetChanged")
                adapter.notifyDataSetChanged()
                val f = focus
                val target = if (f != null) vs.indexOfFirst { it.second == f.v1 } else 0
                lm.scrollToPositionWithOffset(target.coerceAtLeast(0), 0)
            }
        }.start()
    }

    // ---------- Elegir libro y capítulo ----------

    private fun chooseBook() {
        val names = Array(66) { i -> (if (i == 0) "— Antiguo Testamento —\n" else if (i == Bible.NT_START) "— Nuevo Testamento —\n" else "") + Bible.NAMES[i] }
        MaterialAlertDialogBuilder(activity)
            .setTitle("Libro")
            .setItems(names) { _, which -> chooseChapter(which) }
            .show()
    }

    private fun chooseChapter(b: Int) {
        val n = Bible.CHAPTERS[b]
        if (n == 1) {
            book = b; chap = 1; focus = null; load(); return
        }
        val items = Array(n) { "Capítulo ${it + 1}" }
        MaterialAlertDialogBuilder(activity)
            .setTitle(Bible.NAMES[b])
            .setItems(items) { _, which ->
                book = b; chap = which + 1; focus = null; load()
            }
            .show()
    }

    // ---------- Tocar un versículo ----------

    private fun onVerse(index: Int, num: Int, text: String, offset: Int) {
        val ref = Ref(book, chap, num, num)
        val existing = notes[index]
        // La palabra tocada (si tiene número Strong): "gracia" → χάρις
        val word = if (offset >= 0) WordStudy.spanAt(activity, index, offset) else null
        val wordText = word?.let { text.substring(it.start.coerceIn(0, text.length), it.end.coerceIn(0, text.length)) }
        val options = arrayListOf(
            if (existing == null) "🖍 Resaltar o anotar" else "🖍 Ver o cambiar tu resaltado",
            "📋 Copiar el versículo",
            "🔎 Guía de pasaje: qué dicen tus libros",
            "🔤 Estudio de las palabras de este versículo"
        )
        if (word != null) {
            val lemma = WordStudy.lex(activity, word.codes.first())?.lemma ?: ""
            options.add(0, "🔤 «$wordText» → $lemma: estudio de palabra")
        }
        val shift = if (word != null) 1 else 0
        MaterialAlertDialogBuilder(activity)
            .setTitle(ref.label())
            .setItems(options.toTypedArray()) { _, w ->
                if (word != null && w == 0) {
                    openWordStudy(word.codes.first(), wordText ?: "")
                    return@setItems
                }
                when (w - shift) {
                    0 -> NoteDialog.show(activity, existing, Notes.BIBLE, index, index, "${ref.label()} — $text") { load() }
                    1 -> {
                        val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText(ref.label(), "$text (${ref.label()}, ${Bible.VERSION})"))
                        Toast.makeText(activity, "Copiado", Toast.LENGTH_SHORT).show()
                    }
                    2 -> activity.startActivity(
                        Intent(activity, PassageGuideActivity::class.java).putExtra("q", ref.label())
                    )
                    3 -> chooseWord(index, text)
                }
            }
            .show()
    }

    /** Lista las palabras del versículo con su original hebreo o griego. */
    private fun chooseWord(index: Int, text: String) {
        val spans = WordStudy.spans(activity, index)
        if (spans.isEmpty()) {
            Toast.makeText(activity, "Este versículo no tiene palabras etiquetadas", Toast.LENGTH_SHORT).show(); return
        }
        val labels = spans.map { sp ->
            val w = text.substring(sp.start.coerceIn(0, text.length), sp.end.coerceIn(0, text.length))
            val e = WordStudy.lex(activity, sp.codes.first())
            "$w  →  ${e?.lemma ?: ""} ${e?.translit ?: ""} (${sp.codes.first()})"
        }.toTypedArray()
        MaterialAlertDialogBuilder(activity)
            .setTitle("Palabras del versículo")
            .setItems(labels) { _, w ->
                val sp = spans[w]
                openWordStudy(sp.codes.first(), text.substring(sp.start.coerceIn(0, text.length), sp.end.coerceIn(0, text.length)))
            }
            .show()
    }

    private fun openWordStudy(code: String, word: String) {
        activity.startActivity(Intent(activity, WordStudyActivity::class.java).putExtra("code", code).putExtra("word", word))
    }

    // ---------- Lista de versículos ----------

    private inner class VerseHolder(val tv: TextView) : RecyclerView.ViewHolder(tv) {
        var downX = 0f
        var downY = 0f
        var textStart = 0

        init {
            tv.setOnTouchListener { _, e ->
                if (e.action == android.view.MotionEvent.ACTION_DOWN) {
                    downX = e.x; downY = e.y
                }
                false
            }
        }
    }

    private inner class VerseAdapter : RecyclerView.Adapter<VerseHolder>() {
        override fun getItemCount() = verses.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VerseHolder {
            val d = parent.resources.displayMetrics.density
            val tv = TextView(parent.context).apply {
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                )
                setPadding((22 * d).toInt(), (3 * d).toInt(), (22 * d).toInt(), (3 * d).toInt())
                setLineSpacing(0f, 1.4f)
            }
            return VerseHolder(tv)
        }

        override fun onBindViewHolder(h: VerseHolder, position: Int) {
            val (index, num, text) = verses[position]
            val tv = h.tv
            tv.typeface = Paginator.typeface(false)
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSp)
            tv.setTextColor(look.text)
            val sb = SpannableStringBuilder()
            sb.append("$num")
            sb.setSpan(SuperscriptSpan(), 0, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(RelativeSizeSpan(0.65f), 0, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(ForegroundColorSpan(look.accent), 0, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(StyleSpan(Typeface.BOLD), 0, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.append(" ")
            val ts = sb.length
            sb.append(text)
            val f = focus
            if (f != null && num >= f.v1 && num <= maxOf(f.v1, f.v2)) {
                sb.setSpan(BackgroundColorSpan(look.sentence), ts, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            val n = notes[index]
            if (n != null) {
                if (n.color != NoteColors.NONE) {
                    sb.setSpan(BackgroundColorSpan(NoteColors.PAINT[n.color]), ts, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                if (n.text.isNotBlank()) {
                    val ms = sb.length
                    sb.append("  ✎")
                    sb.setSpan(ForegroundColorSpan(look.accent), ms, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
            tv.text = sb
            h.textStart = ts
            tv.setOnClickListener {
                val off = tv.getOffsetForPosition(h.downX, h.downY) - h.textStart
                // Cargar el índice de palabras puede tardar la primera vez: se hace fuera de la pantalla
                Thread {
                    WordStudy.spans(activity, index)
                    post { onVerse(index, num, text, if (off in text.indices) off else -1) }
                }.start()
            }
        }
    }
}
