package com.victor.leeme

import android.content.Intent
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
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

/** Índice maestro: busca un tema en todos los libros y abre el libro justo en ese lugar. */
class SearchActivity : AppCompatActivity() {

    private sealed class Row {
        class Header(val group: SearchIndex.Group) : Row()
        class Item(val group: SearchIndex.Group, val hit: SearchIndex.Hit) : Row()
    }

    private lateinit var input: EditText
    private lateinit var status: TextView
    private lateinit var list: RecyclerView
    private val rows = ArrayList<Row>()
    private val adapter = ResultsAdapter()

    private var entries: List<SearchIndex.Entry>? = null
    private var generation = 0
    private val handler = Handler(Looper.getMainLooper())
    private val searchLater = Runnable { runSearch() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_search)
        title = "Índice maestro"
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        input = findViewById(R.id.query)
        status = findViewById(R.id.status)
        list = findViewById(R.id.results)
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
        input.requestFocus()
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)

        status.text = "Preparando el índice…"
        Thread {
            val e = SearchIndex.entries(applicationContext)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                entries = e
                status.text = if (e.isEmpty()) {
                    "Todavía no hay libros en la biblioteca."
                } else {
                    "${e.size} ${if (e.size == 1) "libro" else "libros"} en el índice. Escribí un tema para buscar."
                }
                if (input.text.isNotBlank()) runSearch()
            }
        }.start()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    override fun onDestroy() {
        handler.removeCallbacks(searchLater)
        super.onDestroy()
    }

    private fun runSearch() {
        val es = entries ?: return
        val q = input.text.toString().trim()
        val gen = ++generation
        if (q.length < 2) {
            rows.clear()
            @Suppress("NotifyDataSetChanged")
            adapter.notifyDataSetChanged()
            status.text = "${es.size} ${if (es.size == 1) "libro" else "libros"} en el índice. Escribí un tema para buscar."
            return
        }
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
                for (g in groups) {
                    rows.add(Row.Header(g))
                    for (h in g.hits) rows.add(Row.Item(g, h))
                }
                @Suppress("NotifyDataSetChanged")
                adapter.notifyDataSetChanged()
                list.scrollToPosition(0)
                val total = groups.sumOf { it.count }
                status.text = when {
                    groups.isEmpty() -> "No encontré «$q» en ningún libro."
                    else -> "$total ${if (total == 1) "resultado" else "resultados"} en ${groups.size} " +
                        (if (groups.size == 1) "libro" else "libros")
                }
            }
        }.start()
    }

    private fun open(id: String, pos: Int) {
        val i = Intent(this, ReaderActivity::class.java).putExtra("id", id)
        if (pos >= 0) i.putExtra("pos", pos)
        startActivity(i)
    }

    private fun hideKeyboard() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(input.windowToken, 0)
    }

    // ---------- Lista de resultados ----------

    private class HeaderHolder(v: View) : RecyclerView.ViewHolder(v) {
        val title: TextView = v.findViewById(R.id.title)
        val count: TextView = v.findViewById(R.id.count)
    }

    private class ItemHolder(v: View) : RecyclerView.ViewHolder(v) {
        val snippet: TextView = v.findViewById(R.id.snippet)
        val where: TextView = v.findViewById(R.id.where)
    }

    private inner class ResultsAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemViewType(position: Int) = if (rows[position] is Row.Header) 0 else 1

        override fun getItemCount() = rows.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inf = LayoutInflater.from(parent.context)
            return if (viewType == 0) {
                HeaderHolder(inf.inflate(R.layout.item_search_header, parent, false))
            } else {
                ItemHolder(inf.inflate(R.layout.item_search_hit, parent, false))
            }
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val row = rows[position]) {
                is Row.Header -> {
                    val h = holder as HeaderHolder
                    h.title.text = row.group.title
                    val shown = row.group.hits.size
                    val c = row.group.count
                    h.count.text = if (c > shown) "$c coincidencias (se muestran $shown)"
                    else "$c ${if (c == 1) "coincidencia" else "coincidencias"}"
                    h.itemView.setOnClickListener { open(row.group.id, -1) }
                }
                is Row.Item -> {
                    val h = holder as ItemHolder
                    h.snippet.text = row.hit.snippet
                    h.where.text = "${row.hit.percent}% del libro · tocá para abrir acá"
                    h.itemView.setOnClickListener { open(row.group.id, row.hit.pos) }
                }
            }
        }
    }
}
