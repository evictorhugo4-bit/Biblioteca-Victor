package com.victor.leeme

import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton
import com.google.android.material.progressindicator.LinearProgressIndicator

class MainActivity : AppCompatActivity() {

    private lateinit var list: RecyclerView
    private lateinit var empty: TextView
    private val docs = mutableListOf<Doc>()
    private val adapter = DocAdapter()

    private val openFile =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            if (uri != null) importUri(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        list = findViewById(R.id.list)
        empty = findViewById(R.id.empty)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter
        findViewById<ExtendedFloatingActionButton>(R.id.fab).setOnClickListener { showAddMenu() }
        findViewById<View>(R.id.searchCard).setOnClickListener {
            startActivity(Intent(this, SearchActivity::class.java))
        }
        if (savedInstanceState == null) handleShare(intent)
    }

    override fun onResume() {
        super.onResume()
        refresh()
        pendingInfoFor?.let { id ->
            pendingInfoFor = null
            if (Storage.get(this, id)?.author.isNullOrBlank()) {
                MaterialAlertDialogBuilder(this)
                    .setTitle("¿Quién es el autor?")
                    .setMessage("Si cargás el autor, en el Índice maestro va a aparecer al lado de cada título de este libro, por ejemplo: «La gracia y la ley (Zaldívar)».")
                    .setPositiveButton("Cargar ahora") { _, _ -> BookInfoDialog.show(this, id) { refresh() } }
                    .setNegativeButton("Más tarde", null)
                    .show()
            }
        }
    }

    private fun refresh() {
        docs.clear()
        docs.addAll(Storage.list(this))
        @Suppress("NotifyDataSetChanged")
        adapter.notifyDataSetChanged()
        empty.visibility = if (docs.isEmpty()) View.VISIBLE else View.GONE
    }

    // ---------- Agregar contenido ----------

    private fun showAddMenu() {
        val options = arrayOf("Pegar texto", "Abrir archivo (PDF o TXT)", "Leer desde un link")
        MaterialAlertDialogBuilder(this)
            .setTitle("Agregar a la biblioteca")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> pasteText()
                    1 -> openFile.launch(arrayOf("application/pdf", "text/plain"))
                    2 -> askUrl()
                }
            }
            .show()
    }

    private fun clipboardText(): String {
        val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        return try {
            cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString() ?: ""
        } catch (e: Exception) {
            ""
        }
    }

    private fun inputView(hint: String, multiLine: Boolean, initial: String): Pair<View, EditText> {
        val edit = EditText(this).apply {
            this.hint = hint
            setText(initial)
            if (multiLine) {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                minLines = 6
                maxLines = 12
                gravity = Gravity.TOP or Gravity.START
            } else {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
                isSingleLine = true
            }
        }
        val pad = (20 * resources.displayMetrics.density).toInt()
        val box = FrameLayout(this).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(edit)
        }
        return box to edit
    }

    private fun pasteText() {
        val (view, edit) = inputView("Pegá acá el texto", true, clipboardText())
        MaterialAlertDialogBuilder(this)
            .setTitle("Pegar texto")
            .setView(view)
            .setPositiveButton("Leer") { _, _ ->
                val s = edit.text.toString()
                saveAndOpen(titleFrom(s), TextExtractor.clean(s, joinLines = false))
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun askUrl() {
        val clip = clipboardText().trim()
        val initial = URL_RE.find(clip)?.value ?: ""
        val (view, edit) = inputView("https://…", false, initial)
        MaterialAlertDialogBuilder(this)
            .setTitle("Leer desde un link")
            .setView(view)
            .setPositiveButton("Cargar") { _, _ ->
                var url = edit.text.toString().trim()
                if (url.isNotEmpty() && !url.startsWith("http")) url = "https://$url"
                if (url.isNotEmpty()) importUrl(url)
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun handleShare(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val type = intent.type ?: ""
        if (type.startsWith("text/")) {
            val s = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
            val url = URL_RE.find(s)?.value
            if (url != null && s.trim().length < url.length + 120) {
                importUrl(url)
            } else {
                val title = intent.getStringExtra(Intent.EXTRA_SUBJECT) ?: titleFrom(s)
                saveAndOpen(title, TextExtractor.clean(s, joinLines = false))
            }
        } else {
            @Suppress("DEPRECATION")
            val uri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM) ?: return
            importUri(uri)
        }
    }

    private fun importUri(uri: Uri) = runImport { TextExtractor.fromUri(this, uri) }

    private fun importUrl(url: String) = runImport { TextExtractor.fromUrl(url) }

    private fun runImport(work: () -> Imported) {
        val dlg = MaterialAlertDialogBuilder(this)
            .setMessage("Cargando…")
            .setCancelable(false)
            .show()
        Thread {
            val result = try {
                val imp = work()
                // Escanea el libro y saca sus títulos internos (capítulos, secciones)
                val heads = try { Headings.extract(imp.text, imp.outline, imp.title) } catch (e: Throwable) { emptyList() }
                Result.success(imp to heads)
            } catch (e: Throwable) {
                Result.failure(e)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                dlg.dismiss()
                result.onSuccess { (imp, heads) -> saveAndOpen(imp.title, imp.text, imp.author, heads) }
                result.onFailure { toast("No pude cargarlo: ${it.message ?: it.javaClass.simpleName}") }
            }
        }.start()
    }

    private fun saveAndOpen(title: String, text: String, author: String = "", headings: List<Heading>? = null) {
        if (text.isBlank()) {
            toast("No encontré texto para leer")
            return
        }
        val cleanTitle = title.trim().ifBlank { "Sin título" }
        val doc = Storage.add(this, cleanTitle, text, author)
        val heads = headings ?: Headings.extract(text, emptyList(), cleanTitle)
        Storage.saveHeadings(this, doc.id, heads)
        if (heads.isNotEmpty()) {
            toast("Encontré ${heads.size} ${if (heads.size == 1) "título" else "títulos"} dentro del libro. Ya están en el Índice maestro.")
        }
        open(doc.id)
        // Si el libro no tiene autor, se ofrece cargarlo para que aparezca al lado de sus títulos
        if (doc.author.isBlank()) pendingInfoFor = doc.id
    }

    /** Libro recién agregado sin autor: al volver a la biblioteca se ofrece completar sus datos. */
    private var pendingInfoFor: String? = null

    private fun open(id: String) {
        startActivity(Intent(this, ReaderActivity::class.java).putExtra("id", id))
    }

    private fun bookOptions(doc: Doc) {
        MaterialAlertDialogBuilder(this)
            .setTitle(doc.title)
            .setItems(
                arrayOf("✏️ Datos del libro (título, autor, temas)", "🔍 Volver a escanear sus títulos", "🗑 Borrar")
            ) { _, which ->
                when (which) {
                    0 -> BookInfoDialog.show(this, doc.id) { refresh() }
                    1 -> rescan(doc)
                    2 -> confirmDelete(doc)
                }
            }
            .show()
    }

    private fun rescan(doc: Doc) {
        Thread {
            val heads = try {
                Headings.extract(Storage.text(this, doc.id), emptyList(), doc.title)
            } catch (e: Throwable) {
                emptyList()
            }
            Storage.saveHeadings(this, doc.id, heads)
            SearchIndex.invalidate(doc.id)
            runOnUiThread { toast("Encontré ${heads.size} títulos en «${doc.title}».") }
        }.start()
    }

    private fun confirmDelete(doc: Doc) {
        MaterialAlertDialogBuilder(this)
            .setTitle("¿Borrar este documento?")
            .setMessage(doc.title)
            .setPositiveButton("Borrar") { _, _ ->
                Storage.delete(this, doc.id)
                refresh()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

    private fun titleFrom(s: String): String {
        val first = s.trim().lineSequence().firstOrNull()?.trim() ?: ""
        return if (first.length > 60) first.take(57) + "…" else first
    }

    // ---------- Lista ----------

    inner class DocHolder(v: View) : RecyclerView.ViewHolder(v) {
        val title: TextView = v.findViewById(R.id.title)
        val subtitle: TextView = v.findViewById(R.id.subtitle)
        val progress: LinearProgressIndicator = v.findViewById(R.id.progress)
    }

    inner class DocAdapter : RecyclerView.Adapter<DocHolder>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DocHolder =
            DocHolder(LayoutInflater.from(parent.context).inflate(R.layout.item_doc, parent, false))

        override fun getItemCount() = docs.size

        override fun onBindViewHolder(h: DocHolder, position: Int) {
            val d = docs[position]
            h.title.text = d.title
            val len = d.length.coerceAtLeast(1)
            val pct = (d.position.toLong() * 100 / len).toInt().coerceIn(0, 100)
            val minsLeft = ((d.length - d.position).coerceAtLeast(0) / CHARS_PER_MIN).coerceAtLeast(1)
            val status = when {
                d.position >= d.length -> "Terminado ✓"
                d.position == 0 -> "Sin empezar · ~$minsLeft min"
                else -> "$pct% leído · quedan ~$minsLeft min"
            }
            val byLine = listOf(d.author, d.topicList().joinToString(", ")).filter { it.isNotBlank() }
                .joinToString(" · ")
            val statusLine = if (d.bookmark >= 0) {
                "$status · 🔖 marcador en ${(d.bookmark.toLong() * 100 / len).toInt().coerceIn(0, 100)}%"
            } else {
                status
            }
            h.subtitle.text = if (byLine.isNotEmpty()) "$byLine\n$statusLine" else statusLine
            h.progress.max = 100
            h.progress.setProgressCompat(pct, false)
            h.itemView.setOnClickListener { open(d.id) }
            h.itemView.setOnLongClickListener { bookOptions(d); true }
        }
    }

    companion object {
        val URL_RE = Regex("https?://\\S+")
        const val CHARS_PER_MIN = 850
    }
}
