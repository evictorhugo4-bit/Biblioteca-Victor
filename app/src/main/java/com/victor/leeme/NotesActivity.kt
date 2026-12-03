package com.victor.leeme

import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowInsetsControllerCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.text.DateFormat
import java.util.Date

/** Mis notas: todos los resaltados y notas de la Biblia y de tus libros, juntos. */
class NotesActivity : AppCompatActivity() {

    private sealed class Row {
        class Header(val text: String) : Row()
        class Item(val note: Note, val where: String, val docTitle: String) : Row()
    }

    private lateinit var look: Look
    private val rows = ArrayList<Row>()
    private val adapter = Adapter()
    private lateinit var status: TextView
    private lateinit var search: EditText
    private var byDate = false
    private val tabs = ArrayList<TextView>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()
        Paginator.init(this)
        look = Looks.current(this)
        val d = resources.displayMetrics.density

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(look.bg)
        }
        // Encabezado
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(ImageButton(this).apply {
            setImageResource(R.drawable.ic_back)
            setBackgroundResource(android.R.color.transparent)
            imageTintList = android.content.res.ColorStateList.valueOf(look.muted)
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams((48 * d).toInt(), (48 * d).toInt()))
        top.addView(TextView(this).apply {
            text = "Mis notas y resaltados"
            setTypeface(Paginator.typeface(false), Typeface.ITALIC)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTextColor(look.text)
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(View(this), LinearLayout.LayoutParams((48 * d).toInt(), 1))
        root.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (52 * d).toInt()))

        // Buscador
        search = EditText(this).apply {
            hint = "Buscar en tus notas…"
            typeface = Paginator.typeface(false)
            setTextColor(look.text)
            setHintTextColor(look.muted)
            setSingleLine()
            background = GradientDrawable().apply {
                setColor(look.page); cornerRadius = 24 * d; setStroke((1 * d).toInt(), look.muted and 0x66FFFFFF)
            }
            setPadding((16 * d).toInt(), (10 * d).toInt(), (16 * d).toInt(), (10 * d).toInt())
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) = rebuild()
            })
        }
        root.addView(search, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins((12 * d).toInt(), (4 * d).toInt(), (12 * d).toInt(), (6 * d).toInt())
        })

        // Pestañas: por libro / por fecha
        val tabRow = LinearLayout(this).apply { gravity = Gravity.CENTER }
        for ((i, label) in listOf("Por libro", "Por fecha").withIndex()) {
            val tv = TextView(this).apply {
                text = label
                typeface = Paginator.typeface(false)
                setPadding((18 * d).toInt(), (6 * d).toInt(), (18 * d).toInt(), (6 * d).toInt())
                setOnClickListener { byDate = i == 1; paintTabs(); rebuild() }
            }
            tabs.add(tv)
            tabRow.addView(tv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins((4 * d).toInt(), 0, (4 * d).toInt(), 0)
            })
        }
        root.addView(tabRow)
        paintTabs()

        status = TextView(this).apply {
            setTypeface(Paginator.typeface(false), Typeface.ITALIC)
            setTextColor(look.muted)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding((20 * d).toInt(), (8 * d).toInt(), (20 * d).toInt(), (8 * d).toInt())
        }
        root.addView(status)

        val card = com.google.android.material.card.MaterialCardView(this).apply {
            setCardBackgroundColor(look.page); radius = 3 * d; cardElevation = 4 * d; strokeWidth = 0
        }
        val list = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@NotesActivity)
            adapter = this@NotesActivity.adapter
            clipToPadding = false
            setPadding(0, (6 * d).toInt(), 0, (24 * d).toInt())
        }
        card.addView(list)
        root.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
            setMargins((10 * d).toInt(), 0, (10 * d).toInt(), (10 * d).toInt())
        })
        setContentView(root)
        window.statusBarColor = look.bg
        window.navigationBarColor = look.bg
        WindowInsetsControllerCompat(window, root).isAppearanceLightStatusBars = !look.dark
    }

    override fun onResume() {
        super.onResume()
        rebuild()
    }

    private fun paintTabs() {
        val d = resources.displayMetrics.density
        tabs.forEachIndexed { i, tv ->
            val sel = (i == 1) == byDate
            tv.background = GradientDrawable().apply {
                cornerRadius = 16 * d
                if (sel) setColor(look.accent) else { setColor(0); setStroke((1 * d).toInt(), look.muted and 0x66FFFFFF) }
            }
            tv.setTextColor(if (sel) look.onAccent else look.muted)
        }
    }

    private fun rebuild() {
        val q = SearchIndex.fold(search.text.toString().trim())
        Thread {
            val docs = Storage.list(this).associateBy { it.id }
            val all = Notes.all(this).filter { n ->
                n.docId == Notes.BIBLE || docs.containsKey(n.docId)
            }.filter { n ->
                q.isEmpty() || SearchIndex.fold(n.text + " " + n.quote).contains(q)
            }
            val items = all.map { n ->
                if (n.docId == Notes.BIBLE) {
                    val r = Bible.refAt(this, n.start)
                    Row.Item(n, r.label(), "Biblia (${Bible.VERSION})")
                } else {
                    val doc = docs.getValue(n.docId)
                    val who = if (doc.author.isNotBlank()) " (${doc.author.split(' ').last()})" else ""
                    Row.Item(n, doc.title + who, doc.title)
                }
            }
            val out = ArrayList<Row>()
            if (byDate) {
                val fmt = DateFormat.getDateInstance(DateFormat.LONG)
                var last = ""
                for (it in items.sortedByDescending { it.note.updated }) {
                    val day = fmt.format(Date(it.note.updated))
                    if (day != last) { out.add(Row.Header(day)); last = day }
                    out.add(it)
                }
            } else {
                for ((title, group) in items.groupBy { it.docTitle }.toSortedMap()) {
                    out.add(Row.Header("$title  ·  ${group.size}"))
                    out.addAll(group.sortedBy { it.note.start })
                }
            }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                rows.clear()
                rows.addAll(out)
                @Suppress("NotifyDataSetChanged")
                adapter.notifyDataSetChanged()
                status.text = if (items.isEmpty()) {
                    if (q.isEmpty()) "Todavía no resaltaste nada. Mientras leés, mantené apretada una frase → Resaltar o anotar. En la Biblia, tocá un versículo."
                    else "No encontré notas con «${search.text}»."
                } else "${items.size} ${if (items.size == 1) "resaltado" else "resaltados"} · tocá uno para ir ahí, mantenelo apretado para cambiarlo"
            }
        }.start()
    }

    private fun open(n: Note) {
        if (n.docId == Notes.BIBLE) {
            val r = Bible.refAt(this, n.start)
            startActivity(
                Intent(this, BibleActivity::class.java)
                    .putExtra("book", r.book).putExtra("chap", r.chap).putExtra("verse", r.v1)
            )
        } else {
            startActivity(Intent(this, ReaderActivity::class.java).putExtra("id", n.docId).putExtra("pos", n.start))
        }
    }

    private inner class Holder(v: View) : RecyclerView.ViewHolder(v)

    private inner class Adapter : RecyclerView.Adapter<Holder>() {
        override fun getItemCount() = rows.size
        override fun getItemViewType(position: Int) = if (rows[position] is Row.Header) 0 else 1

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val d = parent.resources.displayMetrics.density
            val v: View = if (viewType == 0) {
                TextView(parent.context).apply {
                    setPadding((20 * d).toInt(), (16 * d).toInt(), (20 * d).toInt(), (4 * d).toInt())
                }
            } else {
                LinearLayout(parent.context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding((16 * d).toInt(), (8 * d).toInt(), (20 * d).toInt(), (8 * d).toInt())
                    addView(View(parent.context), LinearLayout.LayoutParams((5 * d).toInt(), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                        marginEnd = (12 * d).toInt()
                    })
                    addView(LinearLayout(parent.context).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(TextView(parent.context))
                        addView(TextView(parent.context))
                        addView(TextView(parent.context))
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                }
            }
            v.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            return Holder(v)
        }

        override fun onBindViewHolder(h: Holder, position: Int) {
            when (val r = rows[position]) {
                is Row.Header -> (h.itemView as TextView).apply {
                    text = r.text
                    setTypeface(Paginator.typeface(true), Typeface.BOLD)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                    setTextColor(look.accent)
                }
                is Row.Item -> {
                    val row = h.itemView as LinearLayout
                    row.getChildAt(0).setBackgroundColor(NoteColors.SOLID[r.note.color.coerceIn(0, NoteColors.SOLID.size - 1)])
                    val col = row.getChildAt(1) as LinearLayout
                    (col.getChildAt(0) as TextView).apply {
                        text = "«${r.note.quote.take(220)}${if (r.note.quote.length > 220) "…" else ""}»"
                        setTypeface(Paginator.typeface(false), Typeface.ITALIC)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                        setTextColor(look.text)
                    }
                    (col.getChildAt(1) as TextView).apply {
                        text = r.note.text
                        visibility = if (r.note.text.isBlank()) View.GONE else View.VISIBLE
                        typeface = Paginator.typeface(false)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                        setTextColor(look.text)
                        setPadding(0, 4, 0, 0)
                    }
                    (col.getChildAt(2) as TextView).apply {
                        text = r.where
                        setTypeface(Paginator.typeface(false), Typeface.ITALIC)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                        setTextColor(look.muted)
                    }
                    row.setOnClickListener { open(r.note) }
                    row.setOnLongClickListener {
                        NoteDialog.show(this@NotesActivity, r.note, r.note.docId, r.note.start, r.note.end, r.note.quote) { rebuild() }
                        true
                    }
                }
            }
        }
    }
}
