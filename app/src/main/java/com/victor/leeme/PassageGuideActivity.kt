package com.victor.leeme

import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowInsetsControllerCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

/**
 * Guía de pasaje (como en Logos): escribís un pasaje ("Romanos 8:28") y te muestra
 * el texto bíblico, todos los lugares de tus libros que lo citan y tus notas sobre ese pasaje.
 */
class PassageGuideActivity : AppCompatActivity() {

    private sealed class Row {
        class Header(val text: String) : Row()
        class Passage(val ref: Ref, val text: String) : Row()
        class Mention(val docId: String, val title: String, val pos: Int, val snippet: CharSequence, val cite: String) : Row()
        class MyNote(val note: Note, val label: String) : Row()
        class Info(val text: String) : Row()
    }

    private lateinit var look: Look
    private lateinit var input: EditText
    private lateinit var status: TextView
    private val rows = ArrayList<Row>()
    private val adapter = Adapter()
    private var gen = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()
        Paginator.init(this)
        look = Looks.current(this)
        val d = resources.displayMetrics.density

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(look.bg) }
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(ImageButton(this).apply {
            setImageResource(R.drawable.ic_back)
            setBackgroundResource(android.R.color.transparent)
            imageTintList = android.content.res.ColorStateList.valueOf(look.muted)
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams((48 * d).toInt(), (48 * d).toInt()))
        top.addView(TextView(this).apply {
            text = "Guía de pasaje"
            setTypeface(Paginator.typeface(false), Typeface.ITALIC)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTextColor(look.text)
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(View(this), LinearLayout.LayoutParams((48 * d).toInt(), 1))
        root.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (52 * d).toInt()))

        input = EditText(this).apply {
            hint = "Pasaje (ej: Romanos 8:28, Jn 3:16, Salmo 23)"
            typeface = Paginator.typeface(false)
            setTextColor(look.text)
            setHintTextColor(look.muted)
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            background = GradientDrawable().apply {
                setColor(look.page); cornerRadius = 24 * d; setStroke((1 * d).toInt(), look.muted and 0x66FFFFFF)
            }
            setPadding((16 * d).toInt(), (12 * d).toInt(), (16 * d).toInt(), (12 * d).toInt())
            setOnEditorActionListener { _, id, _ ->
                if (id == EditorInfo.IME_ACTION_SEARCH) { doSearch(); true } else false
            }
        }
        root.addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins((12 * d).toInt(), (4 * d).toInt(), (12 * d).toInt(), (4 * d).toInt())
        })
        status = TextView(this).apply {
            setTypeface(Paginator.typeface(false), Typeface.ITALIC)
            setTextColor(look.muted)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding((20 * d).toInt(), (8 * d).toInt(), (20 * d).toInt(), (8 * d).toInt())
            text = "Escribí un pasaje y tocá buscar en el teclado. Busca en la Biblia, en todos tus libros y en tus notas."
        }
        root.addView(status)

        val card = com.google.android.material.card.MaterialCardView(this).apply {
            setCardBackgroundColor(look.page); radius = 3 * d; cardElevation = 4 * d; strokeWidth = 0
        }
        card.addView(RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@PassageGuideActivity)
            adapter = this@PassageGuideActivity.adapter
            clipToPadding = false
            setPadding(0, (6 * d).toInt(), 0, (24 * d).toInt())
        })
        root.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
            setMargins((10 * d).toInt(), 0, (10 * d).toInt(), (10 * d).toInt())
        })
        setContentView(root)
        window.statusBarColor = look.bg
        window.navigationBarColor = look.bg
        WindowInsetsControllerCompat(window, root).isAppearanceLightStatusBars = !look.dark

        intent.getStringExtra("q")?.let {
            input.setText(it)
            doSearch()
        }
    }

    private fun doSearch() {
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(input.windowToken, 0)
        val q = input.text.toString().trim()
        val ref = Bible.parseQuery(q)
        if (ref == null) {
            status.text = "No entendí ese pasaje. Probá así: «Romanos 8:28», «Jn 3:16», «1 Co 13», «Salmo 23»."
            return
        }
        val g = ++gen
        status.text = "Buscando ${ref.label()} en tu biblioteca… (la primera vez tarda un poco más)"
        Thread {
            val out = ArrayList<Row>()
            out.add(Row.Header("📖 ${ref.label()} · ${Bible.VERSION}"))
            out.add(Row.Passage(ref, Bible.passage(this, ref)))

            // Dónde lo citan tus libros
            val mentions = ArrayList<Row.Mention>()
            for (doc in Storage.list(this)) {
                if (g != gen) return@Thread
                val cites = try { Bible.citesFor(this, doc.id) } catch (e: Throwable) { emptyList() }
                val hits = cites.filter { it.ref.overlaps(ref) }
                if (hits.isEmpty()) continue
                val text = Storage.text(this, doc.id)
                val who = if (doc.author.isNotBlank()) " (${doc.author.split(' ').last()})" else ""
                for (c in hits.take(40)) {
                    mentions.add(Row.Mention(doc.id, doc.title + who, c.start, snippet(text, c), c.ref.label()))
                }
            }
            out.add(Row.Header("📚 En tus libros  ·  ${mentions.size}"))
            if (mentions.isEmpty()) out.add(Row.Info("Ninguno de tus libros cita este pasaje todavía."))
            out.addAll(mentions)

            // Tus notas sobre ese pasaje en la Biblia
            val notes = Notes.forDoc(this, Notes.BIBLE).filter { Bible.refAt(this, it.start).overlaps(ref) }
            if (notes.isNotEmpty()) {
                out.add(Row.Header("✎ Tus notas  ·  ${notes.size}"))
                notes.forEach { out.add(Row.MyNote(it, Bible.refAt(this, it.start).label())) }
            }
            runOnUiThread {
                if (g != gen || isDestroyed) return@runOnUiThread
                rows.clear()
                rows.addAll(out)
                @Suppress("NotifyDataSetChanged")
                adapter.notifyDataSetChanged()
                status.text = "${ref.label()}: ${mentions.size} ${if (mentions.size == 1) "mención" else "menciones"} en tus libros"
            }
        }.start()
    }

    /** Pedacito del libro alrededor de la cita, con la cita marcada. */
    private fun snippet(text: String, c: Cite): CharSequence {
        var a = (c.start - 140).coerceAtLeast(0)
        var b = (c.end + 160).coerceAtMost(text.length)
        val sp = text.lastIndexOf(' ', c.start - 120).takeIf { it in a until c.start }
        if (sp != null) a = sp + 1
        val ep = text.indexOf(' ', c.end + 140).takeIf { it in c.end until b }
        if (ep != null) b = ep
        val sb = SpannableStringBuilder()
        if (a > 0) sb.append("…")
        val off = sb.length - a
        sb.append(text.substring(a, b).replace('\n', ' '))
        if (b < text.length) sb.append("…")
        sb.setSpan(BackgroundColorSpan(look.wordBg), c.start + off, c.end + off, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(StyleSpan(Typeface.BOLD), c.start + off, c.end + off, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return sb
    }

    private inner class Holder(val tv: TextView) : RecyclerView.ViewHolder(tv)

    private inner class Adapter : RecyclerView.Adapter<Holder>() {
        override fun getItemCount() = rows.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val tv = TextView(parent.context)
            tv.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            return Holder(tv)
        }

        override fun onBindViewHolder(h: Holder, position: Int) {
            val d = resources.displayMetrics.density
            val tv = h.tv
            tv.setOnClickListener(null)
            tv.background = null
            (tv.layoutParams as? ViewGroup.MarginLayoutParams)?.setMargins(0, 0, 0, 0)
            tv.setPadding((20 * d).toInt(), (8 * d).toInt(), (20 * d).toInt(), (8 * d).toInt())
            tv.setLineSpacing(0f, 1.3f)
            when (val r = rows[position]) {
                is Row.Header -> {
                    tv.text = r.text
                    tv.setTypeface(Paginator.typeface(true), Typeface.BOLD)
                    tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                    tv.setTextColor(look.accent)
                    tv.setPadding((20 * d).toInt(), (16 * d).toInt(), (20 * d).toInt(), (4 * d).toInt())
                }
                is Row.Passage -> {
                    tv.text = r.text
                    tv.typeface = Paginator.typeface(false)
                    tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
                    tv.setTextColor(look.text)
                    tv.setOnClickListener {
                        startActivity(
                            Intent(this@PassageGuideActivity, BibleActivity::class.java)
                                .putExtra("book", r.ref.book).putExtra("chap", r.ref.chap)
                                .putExtra("verse", r.ref.v1).putExtra("verse2", r.ref.v2)
                        )
                    }
                }
                is Row.Mention -> {
                    val sb = SpannableStringBuilder(r.snippet).append("\n")
                    val s = sb.length
                    sb.append("${r.title} · ${r.cite} · tocá para abrir acá")
                    sb.setSpan(StyleSpan(Typeface.ITALIC), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.setSpan(android.text.style.ForegroundColorSpan(look.muted), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.setSpan(android.text.style.RelativeSizeSpan(0.85f), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    tv.text = sb
                    tv.typeface = Paginator.typeface(false)
                    tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                    tv.setTextColor(look.text)
                    tv.background = GradientDrawable().apply { setColor(look.bar); cornerRadius = 6 * d }
                    (tv.layoutParams as? ViewGroup.MarginLayoutParams)?.setMargins((10 * d).toInt(), (4 * d).toInt(), (10 * d).toInt(), (4 * d).toInt())
                    tv.setOnClickListener {
                        startActivity(
                            Intent(this@PassageGuideActivity, ReaderActivity::class.java)
                                .putExtra("id", r.docId).putExtra("pos", r.pos)
                        )
                    }
                }
                is Row.MyNote -> {
                    tv.text = "«${r.note.quote.take(200)}»\n${r.note.text}\n${r.label}"
                    tv.typeface = Paginator.typeface(false)
                    tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                    tv.setTextColor(look.text)
                    tv.setOnClickListener {
                        NoteDialog.show(this@PassageGuideActivity, r.note, r.note.docId, r.note.start, r.note.end, r.note.quote) { doSearch() }
                    }
                }
                is Row.Info -> {
                    tv.text = r.text
                    tv.setTypeface(Paginator.typeface(false), Typeface.ITALIC)
                    tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    tv.setTextColor(look.muted)
                }
            }
        }
    }
}
