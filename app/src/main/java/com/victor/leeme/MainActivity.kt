package com.victor.leeme

import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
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

    /** Libro al que se le está eligiendo portada. */
    private var coverFor: String? = null

    private val pickCover =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            val id = coverFor ?: return@registerForActivityResult
            coverFor = null
            if (uri == null) return@registerForActivityResult
            Thread {
                val bmp = Covers.fromImage(this, uri)
                runOnUiThread {
                    if (bmp == null) {
                        toast("No pude abrir esa imagen")
                    } else {
                        Covers.save(this, id, bmp)
                        refresh()
                        Backup.auto(this, force = true)
                    }
                }
            }.start()
        }

    /** Elegir dónde guardar la copia (por ejemplo, una carpeta de Google Drive). */
    private val createBackup =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri: Uri? ->
            if (uri == null) return@registerForActivityResult
            try {
                contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            } catch (e: Exception) {
                // Algunos lugares no dejan recordar el permiso: la copia se hace igual, pero no se actualiza sola
            }
            Backup.setTarget(this, uri)
            backupNow(uri)
        }

    private val restoreBackup =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            if (uri == null) return@registerForActivityResult
            val dlg = MaterialAlertDialogBuilder(this).setMessage("Restaurando…").setCancelable(false).show()
            Thread {
                val result = try { Result.success(Backup.restore(this, uri)) } catch (e: Throwable) { Result.failure(e) }
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    dlg.dismiss()
                    refresh()
                    result.onSuccess {
                        toast(if (it == 0) "Tu biblioteca ya estaba al día con esa copia." else "Listo: se recuperaron $it libros.")
                    }
                    result.onFailure { toast("No pude restaurar: ${it.message}") }
                }
            }.start()
        }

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
        setupBottomNav()
        Plans.schedule(this)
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

    private fun importUri(uri: Uri) = runImport {
        TextExtractor.fromUri(this, uri).also { imp ->
            val type = contentResolver.getType(uri) ?: ""
            // Portada: la primera página del PDF
            if (!type.startsWith("text/")) {
                imp.cover = Covers.renderPdf(this, uri)
            }
        }
    }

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
                result.onSuccess { (imp, heads) -> saveAndOpen(imp.title, imp.text, imp.author, heads, imp.cover) }
                result.onFailure { toast("No pude cargarlo: ${it.message ?: it.javaClass.simpleName}") }
            }
        }.start()
    }

    private fun saveAndOpen(
        title: String,
        text: String,
        author: String = "",
        headings: List<Heading>? = null,
        cover: android.graphics.Bitmap? = null
    ) {
        if (text.isBlank()) {
            toast("No encontré texto para leer")
            return
        }
        val cleanTitle = title.trim().ifBlank { "Sin título" }
        val doc = Storage.add(this, cleanTitle, text, author)
        val heads = headings ?: Headings.extract(text, emptyList(), cleanTitle)
        Storage.saveHeadings(this, doc.id, heads)
        if (cover != null) Covers.save(this, doc.id, cover)
        Backup.auto(this, force = true)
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
                arrayOf(
                    "✏️ Datos del libro (título, autor, temas)",
                    "🖼 Elegir portada",
                    "🚫 Quitar portada",
                    "🔍 Volver a escanear sus títulos",
                    "🗑 Borrar"
                )
            ) { _, which ->
                when (which) {
                    0 -> BookInfoDialog.show(this, doc.id) {
                        refresh()
                        Backup.auto(this, force = true)
                    }
                    1 -> {
                        coverFor = doc.id
                        pickCover.launch(arrayOf("image/*"))
                    }
                    2 -> {
                        Covers.remove(this, doc.id)
                        refresh()
                    }
                    3 -> rescan(doc)
                    4 -> confirmDelete(doc)
                }
            }
            .show()
    }

    // ---------- Menú de abajo (como en Logos) ----------

    private fun setupBottomNav() {
        val nav = findViewById<com.google.android.material.bottomnavigation.BottomNavigationView>(R.id.bottomNav)
        nav.selectedItemId = R.id.nav_library
        nav.setOnItemSelectedListener { item ->
            val target = when (item.itemId) {
                R.id.nav_bible -> BibleActivity::class.java
                R.id.nav_guide -> PassageGuideActivity::class.java
                R.id.nav_notes -> NotesActivity::class.java
                R.id.nav_plans -> PlansActivity::class.java
                else -> null
            }
            if (target != null) startActivity(Intent(this, target))
            target == null
        }
    }

    // ---------- Copia de seguridad en Google Drive ----------

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.backup -> {
                showBackup(); true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    override fun onStop() {
        super.onStop()
        Backup.auto(this)
    }

    private fun showBackup() {
        val target = Backup.target(this)
        val last = Backup.lastBackup(this)
        val err = Backup.lastError(this)
        val msg = StringBuilder()
        if (target == null) {
            msg.append("Guardá toda tu biblioteca (libros, portadas, índices, autores, marcadores y dónde quedaste) en Google Drive.\n\n")
            msg.append("Tocá «Guardar en Drive». En la pantalla que se abre, elegí Drive en el menú ☰ de la izquierda, ")
            msg.append("elegí una carpeta y tocá Guardar.\n\nDespués la copia se actualiza sola.")
        } else {
            msg.append("✅ Copia automática activada en Drive.\n\n")
            msg.append(
                if (last > 0) "Última copia: " + java.text.DateFormat.getDateTimeInstance(
                    java.text.DateFormat.SHORT, java.text.DateFormat.SHORT
                ).format(java.util.Date(last)) else "Todavía no se hizo ninguna copia."
            )
            if (err != null) msg.append("\n\n⚠️ La última copia falló: $err\nTocá «Elegir otro lugar» para volver a elegir el archivo.")
        }
        val b = MaterialAlertDialogBuilder(this)
            .setTitle("Copia de seguridad")
            .setMessage(msg.toString())
            .setNeutralButton("Restaurar desde Drive") { _, _ -> confirmRestore() }
        if (target == null) {
            b.setPositiveButton("Guardar en Drive") { _, _ -> createBackup.launch("BibliotecaVictor-copia.zip") }
        } else {
            b.setPositiveButton("Guardar ahora") { _, _ -> backupNow(target) }
            b.setNegativeButton("Elegir otro lugar") { _, _ -> createBackup.launch("BibliotecaVictor-copia.zip") }
        }
        b.show()
    }

    private fun backupNow(uri: Uri) {
        val dlg = MaterialAlertDialogBuilder(this).setMessage("Guardando la copia…").setCancelable(false).show()
        Thread {
            val result = try { Result.success(Backup.write(this, uri)) } catch (e: Throwable) { Result.failure(e) }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                dlg.dismiss()
                result.onSuccess { toast("Copia guardada: $it libros. Se va a actualizar sola.") }
                result.onFailure { toast("No pude guardar la copia: ${it.message}") }
            }
        }.start()
    }

    private fun confirmRestore() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Restaurar desde Drive")
            .setMessage("Elegí el archivo «BibliotecaVictor-copia.zip» en Drive. No se borra nada: se agregan los libros que faltan y se actualizan los que en la copia estén más nuevos.")
            .setPositiveButton("Elegir archivo") { _, _ ->
                restoreBackup.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
            }
            .setNegativeButton("Cancelar", null)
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
                Covers.forget(doc.id)
                refresh()
                Backup.auto(this, force = true)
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
        val cover: android.widget.ImageView = v.findViewById(R.id.cover)
        val initials: TextView = v.findViewById(R.id.initials)
    }

    inner class DocAdapter : RecyclerView.Adapter<DocHolder>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DocHolder =
            DocHolder(LayoutInflater.from(parent.context).inflate(R.layout.item_doc, parent, false))

        override fun getItemCount() = docs.size

        override fun onBindViewHolder(h: DocHolder, position: Int) {
            val d = docs[position]
            h.title.text = d.title
            val bmp = Covers.load(this@MainActivity, d.id)
            if (bmp != null) {
                h.cover.setImageBitmap(bmp)
                h.initials.visibility = View.GONE
            } else {
                // Sin portada: tapa de color con las iniciales del título
                h.cover.setImageDrawable(null)
                h.cover.setBackgroundColor(COVER_COLORS[Math.floorMod(d.id.hashCode(), COVER_COLORS.size)])
                h.initials.visibility = View.VISIBLE
                h.initials.text = d.title.split(' ').filter { it.firstOrNull()?.isLetter() == true }
                    .take(2).joinToString("") { it.first().uppercase() }
            }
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
        private val COVER_COLORS = intArrayOf(
            0xFF8B5A2B.toInt(), 0xFF5D4037.toInt(), 0xFF2E5E4E.toInt(), 0xFF3E4A6B.toInt(),
            0xFF7A2E2E.toInt(), 0xFF5B4A7A.toInt(), 0xFF6B6A2E.toInt()
        )
    }
}
