package com.victor.leeme

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.card.MaterialCardView
import java.text.Collator
import java.util.Locale

/**
 * Índice maestro: todos los libros ordenados por título, por autor o por tema.
 * Al escribir, busca en títulos, autores y temas, y también dentro del texto de todos los libros.
 */
class SearchActivity : AppCompatActivity() {

    private sealed class Row {
        class Header(val group: SearchIndex.Group) : Row()
        class Item(val group: SearchIndex.Group, val hit: SearchIndex.Hit) : Row()
        /** kind: 0 = letra grande, 1 = grupo (autor o tema), 2 = sección */
        class Label(val text: String, val kind: Int, val count: Int = 0, val empty: Boolean = false) : Row()
        class Book(val entry: SearchIndex.Entry, val showAuthor: Boolean, val showTopics: Boolean) : Row()
    }

    private lateinit var look: Look
    private lateinit var input: EditText
    private lateinit var status: TextView
    private lateinit var list: RecyclerView
    private lateinit var tabs: List<TextView>
    private val rows = ArrayList<Row>()
    private val adapter = ResultsAdapter()

    private var entries: List<SearchIndex.Entry>? = null
    private var generation = 0
    private var sortMode = 0 // 0 título, 1 autor, 2 tema
    private val handler = Handler(Looper.getMainLooper())
    private val searchLater = Runnable { runSearch() }
    private val libro: Typeface? by lazy {
        try { ResourcesCompat.getFont(this, R.font.libro) } catch (e: Exception) { Typeface.SERIF }
    }
    private val collator: Collator = Collator.getInstance(Locale("es")).apply { strength = Collator.PRIMARY }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_search)
        supportActionBar?.hide()
        look = Looks.current(this)
        sortMode = getSharedPreferences("settings", MODE_PRIVATE).getInt("indexMode", 0).coerceIn(0, 2)

        input = findViewById(R.id.query)
        status = findViewById(R.id.status)
        list = findViewById(R.id.results)
        tabs = listOf(findViewById(R.id.tabTitle), findViewById(R.id.tabAuthor), findViewById(R.id.tabTopic))
        tabs.forEachIndexed { i, tab -> tab.setOnClickListener { setSortMode(i) } }

        findViewById<ImageButton>(R.id.back).setOnClickListener { finish() }
        findViewById<ImageButton>(R.id.clear).setOnClickListener { input.setText("") }

        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) hideKeyboard()
            }
        })

        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                handler.removeCallbacks(searchLater)
                handler.postDelayed(searchLater, 350)
            }
        })
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                handler.removeCallbacks(searchLater)
                runSearch()
                hideKeyboard()
                true
            } else {
                false
            }
        }
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN)

        applyLook()
        status.text = "Preparando el índice…"
        loadEntries()
    }

    override fun onResume() {
        super.onResume()
        // Por si cambiaste autor o temas de algún libro
        if (entries != null) loadEntries()
    }

    private fun loadEntries() {
        Thread {
            val e = SearchIndex.entries(applicationContext)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                entries = e
                if (input.text.toString().trim().length >= 2) runSearch() else showIndex()
            }
        }.start()
    }

    override fun onDestroy() {
        handler.removeCallbacks(searchLater)
        super.onDestroy()
    }

    // ---------- Apariencia papel ----------

    private fun applyLook() {
        val d = resources.displayMetrics.density
        findViewById<View>(R.id.root).setBackgroundColor(look.bg)
        findViewById<TextView>(R.id.screenTitle).setTextColor(look.text)
        findViewById<ImageButton>(R.id.back).imageTintList = ColorStateList.valueOf(look.muted)
        findViewById<ImageButton>(R.id.clear).imageTintList = ColorStateList.valueOf(look.muted)
        findViewById<ImageView>(R.id.searchIcon).imageTintList = ColorStateList.valueOf(look.muted)
        findViewById<View>(R.id.searchBox).background = GradientDrawable().apply {
            setColor(look.page)
            cornerRadius = 24 * d
            setStroke((1 * d).toInt(), look.muted and 0x66FFFFFF)
        }
        input.setTextColor(look.text)
        input.setHintTextColor(look.muted)
        status.setTextColor(look.muted)
        findViewById<MaterialCardView>(R.id.page).setCardBackgroundColor(look.page)
        window.statusBarColor = look.bg
        window.navigationBarColor = look.bg
        WindowInsetsControllerCompat(window, findViewById(R.id.root)).apply {
            isAppearanceLightStatusBars = !look.dark
            isAppearanceLightNavigationBars = !look.dark
        }
        paintTabs()
    }

    private fun paintTabs() {
        val d = resources.displayMetrics.density
        tabs.forEachIndexed { i, tab ->
            val selected = i == sortMode
            tab.background = GradientDrawable().apply {
                cornerRadius = 16 * d
                if (selected) setColor(look.accent) else {
                    setColor(0)
                    setStroke((1 * d).toInt(), look.muted and 0x66FFFFFF)
                }
            }
            tab.setTextColor(if (selected) look.onAccent else look.muted)
        }
    }

    private fun setSortMode(mode: Int) {
        sortMode = mode
        getSharedPreferences("settings", MODE_PRIVATE).edit().putInt("indexMode", mode).apply()
        paintTabs()
        if (input.text.toString().trim().length >= 2) runSearch() else showIndex()
    }

    // ---------- Índice ----------

    private fun topicLabel(t: String) = t.trim().replaceFirstChar { it.titlecase(Locale("es")) }

    /** Arma la lista agrupada según el orden elegido (título, autor o tema). */
    private fun buildIndex(es: List<SearchIndex.Entry>): List<Row> {
        val out = ArrayList<Row>()
        val byTitle = es.sortedWith { a, b -> collator.compare(a.title, b.title) }
        when (sortMode) {
            0 -> {
                var letter = ""
                for (e in byTitle) {
                    val first = SearchIndex.fold(e.title.trim().take(1)).uppercase()
                    val l = if (first.isNotEmpty() && first[0].isLetter()) first else "#"
                    if (l != letter) {
                        letter = l
                        out.add(Row.Label(l, 0))
                    }
                    out.add(Row.Book(e, showAuthor = true, showTopics = true))
                }
            }
            1 -> {
                val groups = byTitle.groupBy { SearchIndex.fold(it.author.trim()) }
                val keys = groups.keys.filter { it.isNotEmpty() }.sortedWith { a, b ->
                    collator.compare(groups.getValue(a).first().author, groups.getValue(b).first().author)
                }
                for (k in keys) {
                    val books = groups.getValue(k)
                    out.add(Row.Label(books.first().author.trim(), 1, books.size))
                    books.forEach { out.add(Row.Book(it, showAuthor = false, showTopics = true)) }
                }
                groups[""]?.let { books ->
                    out.add(Row.Label("Sin autor", 1, books.size, empty = true))
                    books.forEach { out.add(Row.Book(it, showAuthor = false, showTopics = true)) }
                }
            }
            else -> {
                val map = LinkedHashMap<String, MutableList<SearchIndex.Entry>>()
                val names = HashMap<String, String>()
                val none = ArrayList<SearchIndex.Entry>()
                for (e in byTitle) {
                    if (e.topics.isEmpty()) none.add(e)
                    for (t in e.topics) {
                        val key = SearchIndex.fold(t.trim())
                        names.putIfAbsent(key, topicLabel(t))
                        map.getOrPut(key) { ArrayList() }.add(e)
                    }
                }
                for (k in map.keys.sortedWith { a, b -> collator.compare(names[a], names[b]) }) {
                    val books = map.getValue(k)
                    out.add(Row.Label(names.getValue(k), 1, books.size))
                    books.forEach { out.add(Row.Book(it, showAuthor = true, showTopics = false)) }
                }
                if (none.isNotEmpty()) {
                    out.add(Row.Label("Sin tema", 1, none.size, empty = true))
                    none.forEach { out.add(Row.Book(it, showAuthor = true, showTopics = false)) }
                }
            }
        }
        return out
    }

    private fun showIndex() {
        val es = entries ?: return
        ++generation
        rows.clear()
        rows.addAll(buildIndex(es))
        @Suppress("NotifyDataSetChanged")
        adapter.notifyDataSetChanged()
        list.scrollToPosition(0)
        status.text = when {
            es.isEmpty() -> "Todavía no hay libros en la biblioteca."
            sortMode == 1 && es.all { it.author.isBlank() } ->
                "Todavía no cargaste autores. Mantené apretado un libro → Datos del libro."
            sortMode == 2 && es.all { it.topics.isEmpty() } ->
                "Todavía no cargaste temas. Mantené apretado un libro → Datos del libro."
            else -> "${es.size} ${if (es.size == 1) "libro" else "libros"} · tocá uno para abrirlo, " +
                "mantenelo apretado para cambiar autor o temas"
        }
    }

    /** Libros cuyo título, autor o tema contiene todas las palabras buscadas. */
    private fun matchBooks(es: List<SearchIndex.Entry>, q: String): List<SearchIndex.Entry> {
        val ws = SearchIndex.fold(q).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        if (ws.isEmpty()) return emptyList()
        return es.filter { e ->
            val hay = SearchIndex.fold(e.title + " " + e.author + " " + e.topics.joinToString(" "))
            ws.all { hay.contains(it) }
        }
    }

    private fun runSearch() {
        val es = entries ?: return
        val q = input.text.toString().trim()
        val gen = ++generation
        if (q.length < 2) {
            showIndex()
            return
        }
        val bookHits = matchBooks(es, q)
        status.text = "Buscando…"
        Thread {
            val groups = try {
                SearchIndex.search(applicationContext, es, q)
            } catch (e: Throwable) {
                emptyList()
            }
            runOnUiThread {
                if (gen != generation || isDestroyed) return@runOnUiThread
                rows.clear()
                if (bookHits.isNotEmpty()) {
                    rows.add(Row.Label("Libros que coinciden (título, autor o tema)", 2))
                    rows.addAll(buildIndex(bookHits))
                }
                if (groups.isNotEmpty()) rows.add(Row.Label("Dentro de los libros", 2))
                for (g in groups) {
                    rows.add(Row.Header(g))
                    for (h in g.hits) rows.add(Row.Item(g, h))
                }
                @Suppress("NotifyDataSetChanged")
                adapter.notifyDataSetChanged()
                list.scrollToPosition(0)
                val total = groups.sumOf { it.count }
                status.text = when {
                    groups.isEmpty() && bookHits.isEmpty() -> "No encontré «$q» en ningún libro."
                    groups.isEmpty() -> "«$q»: ${bookHits.size} ${if (bookHits.size == 1) "libro" else "libros"}"
                    else -> "${bookHits.size} ${if (bookHits.size == 1) "libro" else "libros"} por título, autor o tema · " +
                        "$total ${if (total == 1) "resultado" else "resultados"} en el texto"
                }
            }
        }.start()
    }

    private fun open(id: String, pos: Int) {
        val i = Intent(this, ReaderActivity::class.java).putExtra("id", id)
        if (pos >= 0) i.putExtra("pos", pos)
        startActivity(i)
    }

    private fun editBook(id: String) {
        BookInfoDialog.show(this, id) { loadEntries() }
    }

    private fun hideKeyboard() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(input.windowToken, 0)
    }

    private fun readingTime(chars: Int): String {
        val mins = (chars / MainActivity.CHARS_PER_MIN).coerceAtLeast(1)
        return if (mins >= 60) "~${mins / 60} h ${mins % 60} min" else "~$mins min"
    }

    // ---------- Lista ----------

    private class HeaderHolder(v: View) : RecyclerView.ViewHolder(v) {
        val title: TextView = v.findViewById(R.id.title)
        val count: TextView = v.findViewById(R.id.count)
    }

    private class LabelHolder(v: View) : RecyclerView.ViewHolder(v) {
        val text: TextView = v.findViewById(R.id.label)
    }

    private class BookHolder(v: View) : RecyclerView.ViewHolder(v) {
        val icon: ImageView = v.findViewById(R.id.icon)
        val title: TextView = v.findViewById(R.id.title)
        val info: TextView = v.findViewById(R.id.info)
    }

    private class ItemHolder(v: View) : RecyclerView.ViewHolder(v) {
        val card: MaterialCardView = v as MaterialCardView
        val snippet: TextView = v.findViewById(R.id.snippet)
        val where: TextView = v.findViewById(R.id.where)
    }

    private inner class ResultsAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemViewType(position: Int) = when (val r = rows[position]) {
            is Row.Header -> 0
            is Row.Item -> 1
            is Row.Label -> 2 + r.kind
            is Row.Book -> 5
        }

        override fun getItemCount() = rows.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inf = LayoutInflater.from(parent.context)
            return when (viewType) {
                0 -> HeaderHolder(inf.inflate(R.layout.item_search_header, parent, false))
                1 -> ItemHolder(inf.inflate(R.layout.item_search_hit, parent, false))
                2 -> LabelHolder(inf.inflate(R.layout.item_index_letter, parent, false))
                3 -> LabelHolder(inf.inflate(R.layout.item_index_group, parent, false))
                4 -> LabelHolder(inf.inflate(R.layout.item_index_section, parent, false))
                else -> BookHolder(inf.inflate(R.layout.item_index_book, parent, false))
            }
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val row = rows[position]) {
                is Row.Label -> {
                    val tv = (holder as LabelHolder).text
                    if (row.kind == 1) {
                        val n = "${row.count} ${if (row.count == 1) "libro" else "libros"}"
                        tv.text = "${row.text}  ·  $n"
                        tv.setTextColor(if (row.empty) look.muted else look.accent)
                        tv.setTypeface(libro, if (row.empty) Typeface.ITALIC else Typeface.BOLD)
                    } else {
                        tv.text = row.text
                        tv.setTextColor(if (row.kind == 0) look.accent else look.muted)
                    }
                }
                is Row.Book -> {
                    val h = holder as BookHolder
                    val e = row.entry
                    h.title.text = e.title
                    h.title.setTextColor(look.text)
                    h.icon.imageTintList = ColorStateList.valueOf(look.accent)
                    val parts = ArrayList<String>()
                    if (row.showAuthor && e.author.isNotBlank()) parts.add(e.author)
                    if (row.showTopics && e.topics.isNotEmpty()) parts.add(e.topics.joinToString(", ") { topicLabel(it) })
                    parts.add(readingTime(e.length))
                    h.info.text = parts.joinToString(" · ")
                    h.info.setTextColor(look.muted)
                    h.itemView.setOnClickListener { open(e.id, -1) }
                    h.itemView.setOnLongClickListener { editBook(e.id); true }
                }
                is Row.Header -> {
                    val h = holder as HeaderHolder
                    h.title.text = row.group.title
                    h.title.setTextColor(look.accent)
                    val shown = row.group.hits.size
                    val c = row.group.count
                    h.count.text = if (c > shown) "$c coincidencias (se muestran $shown)"
                    else "$c ${if (c == 1) "coincidencia" else "coincidencias"}"
                    h.count.setTextColor(look.muted)
                    h.itemView.setOnClickListener { open(row.group.id, -1) }
                }
                is Row.Item -> {
                    val h = holder as ItemHolder
                    h.card.setCardBackgroundColor(look.bar)
                    h.snippet.text = row.hit.snippet
                    h.snippet.setTextColor(look.text)
                    h.where.text = "${row.hit.percent}% del libro · tocá para abrir acá"
                    h.where.setTextColor(look.muted)
                    h.itemView.setOnClickListener { open(row.group.id, row.hit.pos) }
                }
            }
        }
    }
}
