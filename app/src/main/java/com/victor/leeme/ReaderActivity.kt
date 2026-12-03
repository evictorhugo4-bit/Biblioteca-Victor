package com.victor.leeme

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.speech.tts.Voice
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.text.Layout
import android.text.Spannable
import android.text.style.LeadingMarginSpan
import android.view.Gravity
import android.util.TypedValue
import android.widget.LinearLayout
import androidx.viewpager2.widget.ViewPager2
import android.view.View
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.material.card.MaterialCardView
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageButton
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.FloatingActionButton
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Pantalla de lectura. La voz la maneja ReaderService (así sigue con la pantalla bloqueada);
 * esta pantalla muestra el texto, resalta la oración y la palabra, y manda los controles.
 */
class ReaderActivity : AppCompatActivity(), ReaderService.Listener {

    private lateinit var docId: String
    private var service: ReaderService? = null
    private var st: TextStructure? = null

    // Estado del resaltado que se ve en pantalla
    private var hlSentence = -1
    private var wordStart = -1
    private var wordEnd = -1
    private var wordPara = -1

    private lateinit var prefs: SharedPreferences
    private var fontSize = 20f
    private var lastUserScroll = 0L
    private var seeking = false
    private var bound = false
    private var bookmark = -1

    // Resaltados y notas del libro, y citas bíblicas encontradas en el texto
    private var docNotes: List<Note> = emptyList()
    private var docCites: List<Cite> = emptyList()
    private var biblePanel: BiblePanel? = null
    private lateinit var biblePane: com.google.android.material.card.MaterialCardView
    private var openedFresh = false

    private lateinit var recycler: RecyclerView
    private lateinit var lm: LinearLayoutManager
    private lateinit var playBtn: FloatingActionButton
    private lateinit var speedBtn: Button
    private lateinit var seek: SeekBar
    private lateinit var progressText: TextView
    private val adapter = ParaAdapter()

    // Modo páginas (como un libro): se pasan de costado
    private var pageMode = true
    private lateinit var pager: ViewPager2
    private var pages: List<Page> = emptyList()
    private val pageAdapter = PageAdapter()
    private var paginateGen = 0
    private var pagerW = 0
    private var pagerH = 0


    private var look = Looks.ALL[0]
    private lateinit var root: View
    private lateinit var topBar: View
    private lateinit var controls: View
    private lateinit var pageCard: MaterialCardView
    private lateinit var bookTitle: TextView
    private lateinit var bookmarkBtn: ImageButton
    private lateinit var backBtn: ImageButton
    private lateinit var moreBtn: ImageButton
    private lateinit var prevBtn: ImageButton
    private lateinit var nextBtn: ImageButton

    private val askNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            val s = (binder as ReaderService.LocalBinder).service
            service = s
            attachToService(s, firstTime = true)
        }

        override fun onServiceDisconnected(name: ComponentName) {
            service = null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_reader)

        val id = intent.getStringExtra("id")
        val doc = id?.let { Storage.get(this, it) }
        if (id == null || doc == null) {
            finish(); return
        }
        docId = id
        title = doc.title
        supportActionBar?.hide()
        Paginator.init(this)

        prefs = getSharedPreferences("settings", MODE_PRIVATE)
        fontSize = prefs.getFloat("font", 20f)
        bookmark = doc.bookmark
        openedFresh = savedInstanceState == null
        look = Looks.ALL[prefs.getInt("look", 0).coerceIn(0, Looks.ALL.size - 1)]

        root = findViewById(R.id.root)
        topBar = findViewById(R.id.topBar)
        controls = findViewById(R.id.controls)
        pageCard = findViewById(R.id.page)
        bookTitle = findViewById(R.id.bookTitle)
        bookTitle.text = doc.title
        backBtn = findViewById(R.id.back)
        backBtn.setOnClickListener { finish() }
        biblePane = findViewById(R.id.biblePane)
        findViewById<ImageButton>(R.id.btnBible).apply {
            setOnClickListener { toggleBible(null) }
            imageTintList = ColorStateList.valueOf(look.muted)
        }
        loadNotesAndCites()
        bookmarkBtn = findViewById(R.id.btnBookmark)
        bookmarkBtn.setOnClickListener { onBookmarkButton() }
        moreBtn = findViewById(R.id.btnMore)
        moreBtn.setOnClickListener { showMenu(it) }

        recycler = findViewById(R.id.recycler)
        lm = LinearLayoutManager(this)
        recycler.layoutManager = lm
        recycler.itemAnimator = null
        recycler.adapter = adapter
        recycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) lastUserScroll = System.currentTimeMillis()
            }
        })

        pageMode = prefs.getBoolean("pageMode", true)
        pager = findViewById(R.id.pager)
        pager.adapter = pageAdapter
        pager.offscreenPageLimit = 1
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageScrollStateChanged(state: Int) {
                if (state == ViewPager2.SCROLL_STATE_DRAGGING) lastUserScroll = System.currentTimeMillis()
            }

            override fun onPageSelected(position: Int) {
                updateUi()
            }
        })
        pager.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (pager.width != pagerW || pager.height != pagerH) {
                pagerW = pager.width
                pagerH = pager.height
                if (pageMode) repaginate()
            }
        }
        showMode()

        playBtn = findViewById(R.id.play)
        playBtn.isEnabled = false
        playBtn.setOnClickListener { onPlayPressed() }
        prevBtn = findViewById(R.id.prev)
        nextBtn = findViewById(R.id.next)
        prevBtn.setOnClickListener {
            service?.jumpSentence(-1); scrollToCurrent()
        }
        nextBtn.setOnClickListener {
            service?.jumpSentence(1); scrollToCurrent()
        }

        speedBtn = findViewById(R.id.speed)
        speedBtn.setOnClickListener { cycleSpeed() }

        progressText = findViewById(R.id.progressText)
        seek = findViewById(R.id.seek)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) {
                val t = st ?: return
                if (fromUser && p in t.sentences.indices) progressText.text = pageLabel(t.sentences[p][0])
            }

            override fun onStartTrackingTouch(sb: SeekBar) { seeking = true }

            override fun onStopTrackingTouch(sb: SeekBar) {
                seeking = false
                val t = st ?: return
                if (sb.progress in t.sentences.indices) {
                    service?.jumpTo(t.sentences[sb.progress][0])
                    scrollToCurrent()
                }
            }
        })

        applyLook()
        askNotificationPermissionOnce()
        bound = bindService(Intent(this, ReaderService::class.java), connection, BIND_AUTO_CREATE)
    }

    /** En Android 13+ hace falta permiso para mostrar los controles en la notificación. */
    private fun askNotificationPermissionOnce() {
        if (Build.VERSION.SDK_INT < 33) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) return
        if (prefs.getBoolean("askedNotif", false)) return
        prefs.edit().putBoolean("askedNotif", true).apply()
        askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun attachToService(s: ReaderService, firstTime: Boolean) {
        if (!s.load(docId)) {
            Toast.makeText(this, "El documento está vacío", Toast.LENGTH_LONG).show()
            finish(); return
        }
        s.listener = this
        // Viene del índice maestro: ir directo al lugar encontrado
        val jump = intent.getIntExtra("pos", -1)
        if (jump >= 0) {
            intent.removeExtra("pos")
            s.jumpTo(jump)
        } else if (openedFresh && bookmark >= 0 && !s.playing) {
            // Si dejaste un marcador, el libro se abre ahí
            s.jumpTo(bookmark)
            Toast.makeText(this, "Abierto en tu marcador 🔖", Toast.LENGTH_SHORT).show()
        }
        openedFresh = false
        val newStructure = s.structure
        if (newStructure !== st || firstTime) {
            st = newStructure
            hlSentence = -1
            wordStart = -1
            wordEnd = -1
            wordPara = -1
            seek.max = max(0, (newStructure?.sentences?.size ?: 1) - 1)
            @Suppress("NotifyDataSetChanged")
            adapter.notifyDataSetChanged()
            val t = newStructure
            if (t != null && s.curSentence in t.sentencePara.indices) {
                lm.scrollToPositionWithOffset(t.sentencePara[s.curSentence], 0)
            }
            pages = emptyList()
            if (pageMode) repaginate()
        }
        playBtn.isEnabled = true
        onStateChanged()
        root.post { ensureVisible(currentAnchor(), force = true) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Si se abre otro documento desde la notificación, se recarga la pantalla.
        val id = intent.getStringExtra("id")
        if (id != null && ::docId.isInitialized && id != docId) {
            setIntent(intent)
            recreate()
            return
        }
        val jump = intent.getIntExtra("pos", -1)
        if (jump >= 0) {
            service?.jumpTo(jump)
            scrollToCurrent()
        }
    }

    override fun onResume() {
        super.onResume()
        // Al volver (por ejemplo después de desbloquear), se sincroniza con lo que se leyó.
        service?.let { attachToService(it, firstTime = false) }
    }

    override fun onStop() {
        super.onStop()
        Backup.auto(this)
    }

    override fun onDestroy() {
        service?.let { if (it.listener === this) it.listener = null }
        if (bound) {
            unbindService(connection)
            bound = false
        }
        super.onDestroy()
    }

    // ---------- Eventos del servicio ----------

    override fun onStateChanged() {
        val s = service ?: return
        val t = st ?: return
        if (s.structure !== t) return
        if (s.curSentence != hlSentence) setSentenceHighlight(s.curSentence)
        if (s.wordStart != wordStart || s.wordEnd != wordEnd) setWord(s.wordStart, s.wordEnd)
        if (s.playing) ensureVisible(currentAnchor(), force = false)
        updateUi()
    }

    override fun onFinished() {
        Toast.makeText(this, "¡Terminaste! 🎉", Toast.LENGTH_SHORT).show()
    }

    override fun onMessage(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }

    private fun currentAnchor(): Int {
        val s = service ?: return 0
        return if (s.wordStart >= 0) s.wordStart else s.position
    }

    private fun scrollToCurrent() {
        root.post { ensureVisible(currentAnchor(), force = true) }
    }

    // ---------- Controles ----------

    /** Posición absoluta del comienzo de la palabra tocada. */
    private fun wordStartAt(paraIdx: Int, offset: Int): Int {
        val t = st ?: return 0
        val p = t.paragraphs[paraIdx]
        var abs = p[0] + offset.coerceIn(0, max(0, p[1] - p[0] - 1))
        while (abs > p[0] && !t.text[abs - 1].isWhitespace()) abs--
        return abs
    }

    private fun onTapped(paraIdx: Int, offset: Int) {
        val s = service ?: return
        val t = st ?: return
        // ¿Tocaste una cita bíblica? → se abre la Biblia a la par en ese pasaje
        val abs = t.paragraphs[paraIdx][0] + offset
        citeAt(abs)?.let {
            toggleBible(it.ref)
            return
        }
        s.jumpTo(wordStartAt(paraIdx, offset))
        if (!s.playing) s.play()
    }

    private fun onLongPressed(paraIdx: Int, offset: Int) {
        val abs = wordStartAt(paraIdx, offset)
        MaterialAlertDialogBuilder(this)
            .setItems(
                arrayOf(
                    if (noteAt(abs) == null) "🖍 Resaltar o anotar esta oración" else "🖍 Ver o cambiar tu resaltado",
                    "🔖 Poner el marcador en esta palabra",
                    "▶ Leer desde acá",
                    "✏️ Corregir este párrafo",
                    "📑 Agregar este renglón al índice del libro"
                )
            ) { _, w ->
                val which = w - 1
                when (which) {
                    -1 -> highlightAt(abs)
                    0 -> setBookmarkAt(abs)
                    1 -> {
                        service?.jumpTo(abs)
                        if (service?.playing == false) service?.play()
                    }
                    2 -> editParagraph(paraIdx)
                    3 -> addAsHeading(paraIdx)
                }
            }
            .show()
    }

    // ---------- Resaltados, notas y citas ----------

    class NoteSpan(c: Int) : BackgroundColorSpan(c)
    class NoteLine : android.text.style.UnderlineSpan()
    class CiteSpan(c: Int) : ForegroundColorSpan(c)
    class CiteLine : android.text.style.UnderlineSpan()

    private fun loadNotesAndCites() {
        val id = docId
        Thread {
            val n = Notes.forDoc(this, id)
            val c = try { Bible.citesFor(this, id) } catch (e: Throwable) { emptyList() }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                docNotes = n
                docCites = c.sortedBy { it.start }
                repaintVisible()
            }
        }.start()
    }

    private fun repaintVisible() {
        if (pageMode) {
            refreshVisiblePages()
        } else {
            for (i in 0 until recycler.childCount) {
                (recycler.getChildViewHolder(recycler.getChildAt(i)) as? ParaHolder)?.let { applySpans(it) }
            }
        }
    }

    private fun noteAt(abs: Int): Note? = docNotes.firstOrNull { abs >= it.start && abs < it.end }

    private fun citeAt(abs: Int): Cite? {
        var lo = 0
        var hi = docCites.size - 1
        while (lo <= hi) {
            val m = (lo + hi) ushr 1
            val c = docCites[m]
            when {
                abs < c.start -> hi = m - 1
                abs >= c.end -> lo = m + 1
                else -> return c
            }
        }
        return null
    }

    /** Resaltar (y anotar) la oración donde está esa palabra. */
    private fun highlightAt(abs: Int) {
        val t = st ?: return
        val existing = noteAt(abs)
        val s = t.sentences[t.sentenceAt(abs)]
        val start = existing?.start ?: s[0]
        val end = existing?.end ?: s[1]
        NoteDialog.show(this, existing, docId, start, end, t.text.substring(start, end.coerceAtMost(t.text.length))) {
            docNotes = Notes.forDoc(this, docId)
            repaintVisible()
        }
    }

    /** Muestra u oculta la Biblia a la par. Con un pasaje, la abre ahí. */
    private fun toggleBible(ref: Ref?) {
        if (biblePane.visibility == View.VISIBLE && ref == null) {
            biblePane.visibility = View.GONE
            return
        }
        val panel = biblePanel ?: BiblePanel(this, look) { biblePane.visibility = View.GONE }.also {
            biblePanel = it
            biblePane.addView(it)
        }
        biblePane.setCardBackgroundColor(look.page)
        biblePane.visibility = View.VISIBLE
        if (ref != null) panel.open(ref)
    }

    // ---------- Editar el libro ----------

    /** Corregir el texto de un párrafo (errores del PDF, palabras cortadas, etc.). */
    private fun editParagraph(paraIdx: Int) {
        val t = st ?: return
        val p = t.paragraphs[paraIdx]
        val original = t.text.substring(p[0], p[1])
        val edit = android.widget.EditText(this).apply {
            setText(original)
            minLines = 4
            maxLines = 14
            gravity = Gravity.TOP or Gravity.START
            typeface = Paginator.typeface(false)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        val pad = (20 * resources.displayMetrics.density).toInt()
        val box = android.widget.FrameLayout(this).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(edit)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Corregir párrafo")
            .setView(box)
            .setPositiveButton("Guardar") { _, _ ->
                val fixed = edit.text.toString().trim().replace(Regex("\\n{2,}"), "\n")
                if (fixed.isEmpty() || fixed == original) return@setPositiveButton
                Storage.replaceRange(this, docId, p[0], p[1], fixed)
                SearchIndex.invalidate(docId)
                bookmark = Storage.get(this, docId)?.bookmark ?: -1
                service?.reload(p[0])
                loadNotesAndCites()
                service?.let { attachToService(it, firstTime = false) }
                Backup.auto(this, force = true)
                Toast.makeText(this, "Párrafo corregido", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    /** Agrega el renglón (o el comienzo del párrafo) como título del índice del libro. */
    private fun addAsHeading(paraIdx: Int) {
        val t = st ?: return
        val p = t.paragraphs[paraIdx]
        var title = t.text.substring(p[0], p[1]).trim().replace(Regex("\\s+"), " ")
        if (title.length > 100) title = title.take(100).substringBeforeLast(' ') + "…"
        Thread {
            val list = Storage.headingsOrScan(this, docId).toMutableList()
            list.removeAll { it.pos == p[0] }
            list.add(Heading(title, p[0]))
            list.sortBy { it.pos }
            Storage.saveHeadings(this, docId, list)
            SearchIndex.invalidate(docId)
            Backup.auto(this, force = true)
            runOnUiThread {
                Toast.makeText(this, "Agregado al índice: «$title»", Toast.LENGTH_SHORT).show()
            }
        }.start()
    }

    /**
     * Leer: si lo que se venía leyendo está en pantalla, sigue desde ahí.
     * Si te moviste a otra parte del libro, empieza desde lo que estás viendo.
     */
    private fun onPlayPressed() {
        val s = service ?: return
        if (s.playing) {
            s.pause(); return
        }
        if (!isOnScreen(currentAnchor())) {
            val visible = firstVisiblePosition()
            if (visible >= 0) s.jumpTo(visible)
        }
        s.play()
    }

    private fun isOnScreen(abs: Int): Boolean {
        if (pageMode) {
            if (pages.isEmpty()) return true
            val pg = pages[pager.currentItem.coerceIn(0, pages.size - 1)]
            return abs >= pg.start && abs <= pg.end
        }
        val t = st ?: return false
        if (t.paragraphs.isEmpty()) return false
        val pIdx = t.paraAt(abs)
        val h = recycler.findViewHolderForAdapterPosition(pIdx) as? ParaHolder ?: return false
        val layout = h.tv.layout ?: return false
        val off = (abs - t.paragraphs[pIdx][0]).coerceIn(0, h.tv.text.length)
        val line = layout.getLineForOffset(off)
        val top = h.itemView.top + h.tv.paddingTop + layout.getLineTop(line)
        val bottom = h.itemView.top + h.tv.paddingTop + layout.getLineBottom(line)
        return bottom > 0 && top < recycler.height
    }

    /** Comienzo del primer renglón que se ve entero arriba de la pantalla. */
    private fun firstVisiblePosition(): Int {
        if (pageMode) {
            if (pages.isEmpty()) return -1
            return pages[pager.currentItem.coerceIn(0, pages.size - 1)].start
        }
        val t = st ?: return -1
        val first = lm.findFirstVisibleItemPosition()
        if (first == RecyclerView.NO_POSITION) return -1
        for (idx in first until min(first + 4, t.paragraphs.size)) {
            val h = recycler.findViewHolderForAdapterPosition(idx) as? ParaHolder ?: continue
            val layout = h.tv.layout ?: continue
            val hidden = -h.itemView.top - h.tv.paddingTop
            var line = if (hidden <= 0) 0 else layout.getLineForVertical(hidden)
            if (hidden > 0 && layout.getLineTop(line) < hidden) line++
            if (line >= layout.lineCount) continue
            return t.paragraphs[idx][0] + layout.getLineStart(line)
        }
        return -1
    }

    // ---------- Marcador ----------

    /** Dónde poner el marcador desde el botón: lo que se está leyendo, o lo que estás viendo. */
    private fun placeForBookmark(): Int {
        val anchor = currentAnchor()
        if (isOnScreen(anchor)) return anchor
        val visible = firstVisiblePosition()
        return if (visible >= 0) visible else anchor
    }

    private fun onBookmarkButton() {
        val here = placeForBookmark()
        if (bookmark < 0) {
            setBookmarkAt(here); return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Marcador")
            .setItems(arrayOf("Mover el marcador acá", "Ir al marcador", "Quitar el marcador")) { _, which ->
                when (which) {
                    0 -> setBookmarkAt(here)
                    1 -> goToBookmark()
                    2 -> removeBookmark()
                }
            }
            .show()
    }

    private fun setBookmarkAt(abs: Int) {
        val t = st ?: return
        val old = bookmark
        bookmark = abs
        Storage.setBookmark(this, docId, abs)
        if (old >= 0) refreshPara(t.paraAt(old))
        refreshPara(t.paraAt(abs))
        updateBookmarkButton()
        Toast.makeText(this, "Marcador puesto 🔖 La próxima vez el libro se abre acá.", Toast.LENGTH_SHORT).show()
    }

    private fun goToBookmark() {
        if (bookmark < 0) {
            Toast.makeText(this, "Este libro no tiene marcador", Toast.LENGTH_SHORT).show(); return
        }
        service?.jumpTo(bookmark)
        scrollToCurrent()
    }

    private fun removeBookmark() {
        val t = st ?: return
        val old = bookmark
        if (old < 0) return
        bookmark = -1
        Storage.setBookmark(this, docId, -1)
        refreshPara(t.paraAt(old))
        updateBookmarkButton()
        Toast.makeText(this, "Marcador quitado", Toast.LENGTH_SHORT).show()
    }

    private fun cycleSpeed() {
        val s = service ?: return
        val i = SPEEDS.indexOfFirst { it >= s.rate - 0.01f }
        s.setRate(SPEEDS[if (i < 0 || i == SPEEDS.size - 1) 0 else i + 1])
    }

    private fun chooseVoice() {
        val s = service ?: return
        val all = s.voices()
        val spanish = all.filter { it.locale.language == "es" }
        val voices = (spanish.ifEmpty { all }).sortedWith(
            compareBy<Voice>({ it.locale.country != "AR" }, { it.isNetworkConnectionRequired }, { it.name })
        )
        if (voices.isEmpty()) {
            Toast.makeText(this, "No hay voces instaladas", Toast.LENGTH_LONG).show()
            return
        }
        val labels = voices.map { v ->
            val net = if (v.isNetworkConnectionRequired) " · online" else ""
            "${v.locale.getDisplayCountry(Locale("es"))} — ${v.name}$net"
        }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle("Elegí una voz")
            .setItems(labels) { _, which -> s.setVoice(voices[which]) }
            .show()
    }

    // ---------- Resaltado y scroll ----------

    private fun setSentenceHighlight(i: Int) {
        val t = st ?: return
        val old = hlSentence
        hlSentence = i
        if (old in t.sentencePara.indices) refreshPara(t.sentencePara[old])
        if (i in t.sentencePara.indices) refreshPara(t.sentencePara[i])
    }

    private fun setWord(a: Int, b: Int) {
        val t = st ?: return
        val oldPara = wordPara
        wordStart = a
        wordEnd = b
        wordPara = if (a >= 0) t.paraAt(a) else -1
        if (oldPara >= 0 && oldPara != wordPara) refreshPara(oldPara)
        if (wordPara >= 0) refreshPara(wordPara)
    }

    private fun refreshPara(idx: Int) {
        if (pageMode) {
            refreshVisiblePages(); return
        }
        val h = recycler.findViewHolderForAdapterPosition(idx) as? ParaHolder ?: return
        applySpans(h)
    }

    private fun refreshVisiblePages() {
        val rv = pager.getChildAt(0) as? RecyclerView ?: return
        val cur = pager.currentItem
        for (i in cur - 1..cur + 1) {
            val h = rv.findViewHolderForAdapterPosition(i) as? PageHolder ?: continue
            for (sv in h.slices) paintHighlights(sv.spannable, sv.slice.start, sv.slice.end, sv.spans)
        }
    }

    private fun ensureVisible(abs: Int, force: Boolean) {
        val t = st ?: return
        if (t.paragraphs.isEmpty()) return
        if (!force && System.currentTimeMillis() - lastUserScroll < 4000) return
        if (pageMode) {
            if (pages.isEmpty()) return
            val target = Paginator.pageAt(pages, abs)
            if (target != pager.currentItem) {
                // Una hoja: se pasa con animación. Un salto grande: directo.
                pager.setCurrentItem(target, kotlin.math.abs(target - pager.currentItem) == 1)
            }
            return
        }
        val pIdx = t.paraAt(abs)
        val h = recycler.findViewHolderForAdapterPosition(pIdx) as? ParaHolder
        val height = recycler.height
        if (h == null || height == 0) {
            lm.scrollToPositionWithOffset(pIdx, height / 4)
            return
        }
        val layout = h.tv.layout ?: return
        val offset = (abs - t.paragraphs[pIdx][0]).coerceIn(0, h.tv.text.length)
        val line = layout.getLineForOffset(offset)
        val top = h.itemView.top + h.tv.paddingTop + layout.getLineTop(line)
        val bottom = h.itemView.top + h.tv.paddingTop + layout.getLineBottom(line)
        if (force || top < height * 0.12 || bottom > height * 0.72) {
            recycler.smoothScrollBy(0, (top - height * 0.3).toInt())
        }
    }

    /** Los resaltados de un pedazo de texto (oración, palabra y marcador). */
    class Spans(
        val sentence: BackgroundColorSpan,
        val wordBg: BackgroundColorSpan,
        val wordFg: ForegroundColorSpan,
        val mark: BackgroundColorSpan
    )

    private fun newSpans() = Spans(
        BackgroundColorSpan(look.sentence), BackgroundColorSpan(look.wordBg),
        ForegroundColorSpan(look.wordFg), BackgroundColorSpan(look.mark)
    )

    private fun applySpans(h: ParaHolder) {
        val t = st ?: return
        val sp = h.spannable ?: return
        if (h.para !in t.paragraphs.indices) return
        val p = t.paragraphs[h.para]
        paintHighlights(sp, p[0], p[1], h.spans)
    }

    /** Pinta los resaltados en un texto que muestra el rango [a0, a1) del libro. */
    private fun paintHighlights(sp: Spannable?, a0: Int, a1: Int, spans: Spans) {
        val t = st ?: return
        if (sp == null) return
        sp.removeSpan(spans.sentence)
        sp.removeSpan(spans.wordBg)
        sp.removeSpan(spans.wordFg)
        sp.removeSpan(spans.mark)
        val n = sp.length
        fun put(span: Any, a: Int, b: Int) {
            val x = (max(a, a0) - a0).coerceIn(0, n)
            val y = (min(b, a1) - a0).coerceIn(0, n)
            if (x < y) sp.setSpan(span, x, y, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        // Resaltados y notas
        for (old in sp.getSpans(0, n, NoteSpan::class.java)) sp.removeSpan(old)
        for (old in sp.getSpans(0, n, NoteLine::class.java)) sp.removeSpan(old)
        for (note in docNotes) {
            if (note.end <= a0 || note.start >= a1) continue
            if (note.color != NoteColors.NONE) put(NoteSpan(NoteColors.PAINT[note.color]), note.start, note.end)
            if (note.text.isNotBlank()) put(NoteLine(), note.start, note.end)
        }
        // Citas bíblicas (se pueden tocar)
        for (old in sp.getSpans(0, n, CiteSpan::class.java)) sp.removeSpan(old)
        for (old in sp.getSpans(0, n, CiteLine::class.java)) sp.removeSpan(old)
        if (docCites.isNotEmpty()) {
            var lo = 0
            var hi = docCites.size
            while (lo < hi) {
                val m = (lo + hi) ushr 1
                if (docCites[m].end <= a0) lo = m + 1 else hi = m
            }
            var i = lo
            while (i < docCites.size && docCites[i].start < a1) {
                val c = docCites[i]
                put(CiteSpan(look.accent), c.start, c.end)
                put(CiteLine(), c.start, c.end)
                i++
            }
        }
        if (bookmark in a0 until a1) {
            var e = bookmark
            while (e < t.text.length && !t.text[e].isWhitespace()) e++
            put(spans.mark, bookmark, e)
        }
        if (hlSentence in t.sentences.indices) {
            val s = t.sentences[hlSentence]
            put(spans.sentence, s[0], s[1])
        }
        if (wordStart >= 0) {
            put(spans.wordBg, wordStart, wordEnd)
            put(spans.wordFg, wordStart, wordEnd)
        }
    }

    // ---------- UI ----------

    private fun pctOf(pos: Int): Int {
        val len = st?.text?.length ?: 1
        return (pos.toLong() * 100 / max(1, len)).toInt().coerceIn(0, 100)
    }

    private fun updateUi() {
        val s = service ?: return
        val t = st ?: return
        playBtn.setImageResource(if (s.playing) R.drawable.ic_pause else R.drawable.ic_play)
        speedBtn.text = formatRate(s.rate)
        if (!seeking) seek.progress = s.curSentence
        val left = (t.text.length - s.position).coerceAtLeast(0)
        val mins = (left / (MainActivity.CHARS_PER_MIN * s.rate)).toInt().coerceAtLeast(1)
        progressText.text = "${pageLabel(s.position)} · ~$mins min"
    }

    /** "Pág. 12 de 340", como en un libro (≈ 1500 letras por página). */
    private fun pageLabel(pos: Int): String {
        if (pageMode && pages.isNotEmpty()) {
            return "Pág. ${Paginator.pageAt(pages, pos) + 1} de ${pages.size}"
        }
        val len = st?.text?.length ?: 0
        val total = max(1, (len + CHARS_PER_PAGE - 1) / CHARS_PER_PAGE)
        val page = (pos / CHARS_PER_PAGE + 1).coerceIn(1, total)
        return "Pág. $page de $total"
    }

    // ---------- Apariencia (papel / blanco / noche) ----------

    private fun applyLook() {
        root.setBackgroundColor(look.bg)
        topBar.setBackgroundColor(look.bg)
        controls.setBackgroundColor(look.bar)
        pageCard.setCardBackgroundColor(look.page)
        bookTitle.setTextColor(look.muted)
        val muted = ColorStateList.valueOf(look.muted)
        backBtn.imageTintList = muted
        moreBtn.imageTintList = muted
        prevBtn.imageTintList = ColorStateList.valueOf(look.text)
        nextBtn.imageTintList = ColorStateList.valueOf(look.text)
        updateBookmarkButton()
        biblePanel?.applyLook(look)
        if (::biblePane.isInitialized) biblePane.setCardBackgroundColor(look.page)
        progressText.setTextColor(look.muted)
        speedBtn.setTextColor(look.accent)
        seek.progressTintList = ColorStateList.valueOf(look.accent)
        seek.thumbTintList = ColorStateList.valueOf(look.accent)
        seek.progressBackgroundTintList = ColorStateList.valueOf(look.muted)
        playBtn.backgroundTintList = ColorStateList.valueOf(look.accent)
        playBtn.imageTintList = ColorStateList.valueOf(look.onAccent)
        window.statusBarColor = look.bg
        window.navigationBarColor = look.bar
        WindowInsetsControllerCompat(window, root).apply {
            isAppearanceLightStatusBars = !look.dark
            isAppearanceLightNavigationBars = !look.dark
        }
        @Suppress("NotifyDataSetChanged")
        adapter.notifyDataSetChanged()
        @Suppress("NotifyDataSetChanged")
        pageAdapter.notifyDataSetChanged()
    }

    private fun updateBookmarkButton() {
        bookmarkBtn.imageTintList = ColorStateList.valueOf(if (bookmark >= 0) look.ribbon else look.muted)
    }

    private fun chooseLook() {
        val names = arrayOf("📜 Papel (como un libro)", "📄 Blanco", "🌙 Noche")
        MaterialAlertDialogBuilder(this)
            .setTitle("Apariencia de la página")
            .setSingleChoiceItems(names, Looks.ALL.indexOf(look)) { d, which ->
                look = Looks.ALL[which]
                prefs.edit().putInt("look", which).apply()
                applyLook()
                d.dismiss()
            }
            .show()
    }

    private fun showMenu(anchor: View) {
        val popup = PopupMenu(this, anchor)
        popup.menuInflater.inflate(R.menu.reader, popup.menu)
        popup.setOnMenuItemClickListener { onOptionsItemSelected(it) }
        popup.show()
    }

    /** Título o subtítulo: renglón corto sin punto final (ej: "Capítulo 3", "La gracia de Dios"). */
    private fun isHeading(t: TextStructure, idx: Int): Boolean = Paginator.isHeading(t, idx)

    // ---------- Índice del libro (sus títulos internos) ----------

    private fun showContents() {
        Thread {
            val heads = try { Storage.headingsOrScan(this, docId) } catch (e: Throwable) { emptyList() }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (heads.isEmpty()) {
                    Toast.makeText(this, "No encontré títulos dentro de este libro", Toast.LENGTH_LONG).show()
                    return@runOnUiThread
                }
                val labels = heads.map { h ->
                    if (pageMode && pages.isNotEmpty()) "${h.title}  ·  pág. ${Paginator.pageAt(pages, h.pos) + 1}"
                    else "${h.title}  ·  ${pctOf(h.pos)}%"
                }.toTypedArray()
                MaterialAlertDialogBuilder(this)
                    .setTitle("Índice de este libro")
                    .setItems(labels) { _, which ->
                        service?.jumpTo(heads[which].pos)
                        scrollToCurrent()
                    }
                    .setNeutralButton("✏️ Editar índice") { _, _ -> editContents(heads) }
                    .setNegativeButton("Cerrar", null)
                    .show()
            }
        }.start()
    }

    /** Editar el índice del libro: cambiar el nombre de un título o quitarlo. */
    private fun editContents(heads: List<Heading>) {
        val labels = heads.map { it.title }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle("Tocá un título para cambiarlo o quitarlo")
            .setItems(labels) { _, which -> editHeading(heads, which) }
            .setNegativeButton("Listo", null)
            .show()
    }

    private fun editHeading(heads: List<Heading>, index: Int) {
        val h = heads[index]
        val edit = android.widget.EditText(this).apply {
            setText(h.title)
            setSelection(h.title.length)
        }
        val pad = (20 * resources.displayMetrics.density).toInt()
        val box = android.widget.FrameLayout(this).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(edit)
        }
        fun save(newList: List<Heading>, msg: String) {
            Storage.saveHeadings(this, docId, newList)
            SearchIndex.invalidate(docId)
            Backup.auto(this, force = true)
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            editContents(newList)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Título del índice")
            .setView(box)
            .setPositiveButton("Guardar") { _, _ ->
                val newTitle = edit.text.toString().trim()
                if (newTitle.isNotEmpty()) {
                    save(heads.mapIndexed { i, x -> if (i == index) Heading(newTitle, x.pos) else x }, "Título cambiado")
                }
            }
            .setNeutralButton("🗑 Quitar del índice") { _, _ ->
                save(heads.filterIndexed { i, _ -> i != index }, "Título quitado del índice")
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // ---------- Modo páginas ----------

    private fun showMode() {
        pager.visibility = if (pageMode) View.VISIBLE else View.GONE
        recycler.visibility = if (pageMode) View.GONE else View.VISIBLE
    }

    private fun toggleMode() {
        val anchor = if (isOnScreen(currentAnchor())) currentAnchor() else firstVisiblePosition()
        pageMode = !pageMode
        prefs.edit().putBoolean("pageMode", pageMode).apply()
        showMode()
        if (pageMode) {
            repaginate(anchor)
        } else {
            val t = st
            if (t != null && anchor >= 0) lm.scrollToPositionWithOffset(t.paraAt(anchor), 0)
            updateUi()
        }
        Toast.makeText(
            this, if (pageMode) "Modo páginas: deslizá de costado para pasar la hoja" else "Modo continuo",
            Toast.LENGTH_SHORT
        ).show()
    }

    /** Vuelve a armar las páginas (al abrir, al cambiar la letra o el tamaño de pantalla). */
    private fun repaginate(keepAt: Int = -1) {
        val t = st ?: return
        val w = pager.width
        val h = pager.height
        if (w == 0 || h == 0) return
        val dm = resources.displayMetrics
        val pad = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 26f, dm).toInt()
        val topPad = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 24f, dm).toInt()
        val footer = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 44f, dm).toInt()
        val width = w - 2 * pad
        val height = ((h - topPad - footer) * 0.96f).toInt()
        val fs = fontSize
        val gen = ++paginateGen
        val anchor = if (keepAt >= 0) keepAt else currentAnchor()
        if (pages.isEmpty()) progressText.text = "Armando páginas…"
        Thread {
            val result = try {
                Paginator.paginate(t, width, height, fs, dm) { gen != paginateGen }
            } catch (e: Throwable) {
                null
            }
            runOnUiThread {
                if (result == null || gen != paginateGen || isDestroyed || st !== t) return@runOnUiThread
                pages = result
                @Suppress("NotifyDataSetChanged")
                pageAdapter.notifyDataSetChanged()
                if (pages.isNotEmpty()) pager.setCurrentItem(Paginator.pageAt(pages, anchor), false)
                updateUi()
            }
        }.start()
    }

    private fun formatRate(r: Float): String {
        val s = if (r == r.toInt().toFloat()) r.toInt().toString() else r.toString()
        return "${s}x"
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            android.R.id.home -> {
                finish(); return true
            }
            R.id.font_smaller -> setFont(fontSize - 2f)
            R.id.font_bigger -> setFont(fontSize + 2f)
            R.id.bookmark -> onBookmarkButton()
            R.id.look -> chooseLook()
            R.id.toc -> showContents()
            R.id.bible -> toggleBible(null)
            R.id.notes -> startActivity(Intent(this, NotesActivity::class.java))
            R.id.info -> BookInfoDialog.show(this, docId) {
                Storage.get(this, docId)?.let { bookTitle.text = it.title }
            }
            R.id.mode -> toggleMode()
            R.id.go_bookmark -> goToBookmark()
            R.id.remove_bookmark -> removeBookmark()
            R.id.voice -> chooseVoice()
            R.id.restart -> {
                service?.jumpTo(0); scrollToCurrent()
            }
            R.id.stop -> service?.close()
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    private fun setFont(size: Float) {
        fontSize = size.coerceIn(14f, 36f)
        prefs.edit().putFloat("font", fontSize).apply()
        @Suppress("NotifyDataSetChanged")
        adapter.notifyDataSetChanged()
        if (pageMode) repaginate() else scrollToCurrent()
    }

    // ---------- Adapter de párrafos ----------

    inner class ParaHolder(val tv: TextView) : RecyclerView.ViewHolder(tv) {
        var para = -1
        var spannable: Spannable? = null
        var spans = newSpans()
        private var downX = 0f
        private var downY = 0f

        init {
            tv.setOnTouchListener { _, e ->
                if (e.action == MotionEvent.ACTION_DOWN) {
                    downX = e.x
                    downY = e.y
                }
                false
            }
            tv.setOnClickListener {
                val off = tv.getOffsetForPosition(downX, downY)
                if (off >= 0 && para >= 0) onTapped(para, off)
            }
            tv.setOnLongClickListener {
                val off = tv.getOffsetForPosition(downX, downY)
                if (off >= 0 && para >= 0) onLongPressed(para, off)
                true
            }
        }
    }

    inner class ParaAdapter : RecyclerView.Adapter<ParaHolder>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ParaHolder {
            val tv = LayoutInflater.from(parent.context).inflate(R.layout.item_para, parent, false) as TextView
            return ParaHolder(tv)
        }

        override fun getItemCount() = st?.paragraphs?.size ?: 0

        override fun onBindViewHolder(h: ParaHolder, position: Int) {
            val t = st ?: return
            val p = t.paragraphs[position]
            h.para = position
            val tv = h.tv
            val density = tv.resources.displayMetrics.density
            val heading = isHeading(t, position)
            tv.textSize = if (heading) fontSize * 1.15f else fontSize
            tv.setTextColor(look.text)
            tv.typeface = Paginator.typeface(heading)
            tv.gravity = if (heading) Gravity.CENTER_HORIZONTAL else Gravity.START
            tv.justificationMode = if (heading) Layout.JUSTIFICATION_MODE_NONE else Layout.JUSTIFICATION_MODE_INTER_WORD
            tv.setPadding(
                tv.paddingLeft,
                ((if (heading) 22 else 2) * density).toInt(),
                tv.paddingRight,
                ((if (heading) 10 else 2) * density).toInt()
            )
            // Colores del resaltado según la apariencia elegida
            h.spans = newSpans()
            tv.setText(t.text.substring(p[0], p[1]), TextView.BufferType.SPANNABLE)
            val sp = tv.text as? Spannable
            h.spannable = sp
            // Sangría de primera línea, como en los libros (no después de un título)
            if (sp != null && !heading && position > 0 && !isHeading(t, position - 1)) {
                sp.setSpan(
                    LeadingMarginSpan.Standard((fontSize * 1.6f * density).toInt(), 0),
                    0, sp.length, Spannable.SPAN_INCLUSIVE_INCLUSIVE
                )
            }
            applySpans(h)
        }
    }

    // ---------- Adapter de páginas ----------

    class SliceView(val tv: TextView, val slice: Slice, val spannable: Spannable?, val spans: Spans)

    inner class PageHolder(v: View) : RecyclerView.ViewHolder(v) {
        val container: LinearLayout = v.findViewById(R.id.slices)
        val number: TextView = v.findViewById(R.id.pageNumber)
        val slices = ArrayList<SliceView>()
    }

    inner class PageAdapter : RecyclerView.Adapter<PageHolder>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageHolder =
            PageHolder(LayoutInflater.from(parent.context).inflate(R.layout.item_page, parent, false))

        override fun getItemCount() = pages.size

        override fun onBindViewHolder(h: PageHolder, position: Int) {
            val t = st ?: return
            val page = pages.getOrNull(position) ?: return
            val dm = resources.displayMetrics
            h.itemView.setBackgroundColor(look.page)
            h.number.text = "— ${position + 1} —"
            h.number.setTextColor(look.muted)
            h.container.removeAllViews()
            h.slices.clear()
            for (slice in page.slices) {
                val p = t.paragraphs[slice.para]
                val tv = TextView(h.itemView.context)
                tv.layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                )
                tv.setTextSize(
                    TypedValue.COMPLEX_UNIT_SP,
                    if (slice.heading) fontSize * Paginator.HEADING_SCALE else fontSize
                )
                tv.typeface = Paginator.typeface(slice.heading)
                tv.setTextColor(look.text)
                tv.setLineSpacing(0f, Paginator.LINE_SPACING)
                tv.breakStrategy = Layout.BREAK_STRATEGY_SIMPLE
                tv.hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NONE
                tv.justificationMode =
                    if (slice.heading) Layout.JUSTIFICATION_MODE_NONE else Layout.JUSTIFICATION_MODE_INTER_WORD
                tv.gravity = if (slice.heading) Gravity.CENTER_HORIZONTAL else Gravity.START
                tv.textLocale = Locale("es")
                tv.setPadding(
                    0,
                    if (slice.start == p[0]) Paginator.padTop(slice.heading, dm) else 0,
                    0,
                    if (slice.end == p[1]) Paginator.padBottom(slice.heading, dm) else 0
                )
                tv.setText(t.text.substring(slice.start, slice.end), TextView.BufferType.SPANNABLE)
                val sp = tv.text as? Spannable
                if (sp != null && slice.indent) {
                    sp.setSpan(
                        LeadingMarginSpan.Standard(Paginator.indentPx(fontSize, dm), 0),
                        0, sp.length, Spannable.SPAN_INCLUSIVE_INCLUSIVE
                    )
                }
                val sv = SliceView(tv, slice, sp, newSpans())
                wireTouches(tv) { off -> slice.start - p[0] + off to slice.para }
                h.container.addView(tv)
                h.slices.add(sv)
                paintHighlights(sp, slice.start, slice.end, sv.spans)
            }
        }
    }

    /** Tocar una palabra = leer desde ahí; mantener apretado = marcador o leer desde acá. */
    private fun wireTouches(tv: TextView, map: (Int) -> Pair<Int, Int>) {
        var downX = 0f
        var downY = 0f
        tv.setOnTouchListener { _, e ->
            if (e.action == MotionEvent.ACTION_DOWN) {
                downX = e.x
                downY = e.y
            }
            false
        }
        tv.setOnClickListener {
            val off = tv.getOffsetForPosition(downX, downY)
            if (off >= 0) {
                val (o, para) = map(off)
                onTapped(para, o)
            }
        }
        tv.setOnLongClickListener {
            val off = tv.getOffsetForPosition(downX, downY)
            if (off >= 0) {
                val (o, para) = map(off)
                onLongPressed(para, o)
            }
            true
        }
    }

    companion object {
        private val SPEEDS = floatArrayOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f)
        private const val CHARS_PER_PAGE = 1500
    }
}
