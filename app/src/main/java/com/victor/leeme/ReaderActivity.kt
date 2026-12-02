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
import android.text.Spannable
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

    private lateinit var recycler: RecyclerView
    private lateinit var lm: LinearLayoutManager
    private lateinit var playBtn: FloatingActionButton
    private lateinit var speedBtn: Button
    private lateinit var seek: SeekBar
    private lateinit var progressText: TextView
    private val adapter = ParaAdapter()

    private var colorSentence = 0
    private var colorWordBg = 0
    private var colorWordFg = 0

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
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        prefs = getSharedPreferences("settings", MODE_PRIVATE)
        fontSize = prefs.getFloat("font", 20f)
        colorSentence = ContextCompat.getColor(this, R.color.hl_sentence)
        colorWordBg = ContextCompat.getColor(this, R.color.hl_word_bg)
        colorWordFg = ContextCompat.getColor(this, R.color.hl_word_fg)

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

        playBtn = findViewById(R.id.play)
        playBtn.isEnabled = false
        playBtn.setOnClickListener { service?.toggle() }
        findViewById<ImageButton>(R.id.prev).setOnClickListener {
            service?.jumpSentence(-1); scrollToCurrent()
        }
        findViewById<ImageButton>(R.id.next).setOnClickListener {
            service?.jumpSentence(1); scrollToCurrent()
        }

        speedBtn = findViewById(R.id.speed)
        speedBtn.setOnClickListener { cycleSpeed() }

        progressText = findViewById(R.id.progressText)
        seek = findViewById(R.id.seek)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) {
                val t = st ?: return
                if (fromUser && p in t.sentences.indices) progressText.text = "${pctOf(t.sentences[p][0])}%"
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
        }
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
        }
        playBtn.isEnabled = true
        onStateChanged()
        recycler.post { ensureVisible(currentAnchor(), force = true) }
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
        recycler.post { ensureVisible(currentAnchor(), force = true) }
    }

    // ---------- Controles ----------

    private fun onTapped(paraIdx: Int, offset: Int) {
        val s = service ?: return
        val t = st ?: return
        val p = t.paragraphs[paraIdx]
        var abs = p[0] + offset.coerceIn(0, max(0, p[1] - p[0] - 1))
        while (abs > p[0] && !t.text[abs - 1].isWhitespace()) abs--
        s.jumpTo(abs)
        if (!s.playing) s.play()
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
        val h = recycler.findViewHolderForAdapterPosition(idx) as? ParaHolder ?: return
        applySpans(h)
    }

    private fun ensureVisible(abs: Int, force: Boolean) {
        val t = st ?: return
        if (t.paragraphs.isEmpty()) return
        if (!force && System.currentTimeMillis() - lastUserScroll < 4000) return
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

    private fun applySpans(h: ParaHolder) {
        val t = st ?: return
        val sp = h.spannable ?: return
        if (h.para !in t.paragraphs.indices) return
        val p = t.paragraphs[h.para]
        sp.removeSpan(h.sentenceSpan)
        sp.removeSpan(h.wordBg)
        sp.removeSpan(h.wordFg)
        if (hlSentence in t.sentences.indices) {
            val s = t.sentences[hlSentence]
            val a = max(s[0], p[0])
            val b = min(s[1], p[1])
            if (a < b) sp.setSpan(h.sentenceSpan, a - p[0], b - p[0], Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        if (wordStart >= 0) {
            val a = max(wordStart, p[0])
            val b = min(wordEnd, p[1])
            if (a < b) {
                sp.setSpan(h.wordBg, a - p[0], b - p[0], Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                sp.setSpan(h.wordFg, a - p[0], b - p[0], Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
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
        progressText.text = "${pctOf(s.position)}% · ~$mins min"
    }

    private fun formatRate(r: Float): String {
        val s = if (r == r.toInt().toFloat()) r.toInt().toString() else r.toString()
        return "${s}x"
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.reader, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            android.R.id.home -> {
                finish(); return true
            }
            R.id.font_smaller -> setFont(fontSize - 2f)
            R.id.font_bigger -> setFont(fontSize + 2f)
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
        scrollToCurrent()
    }

    // ---------- Adapter de párrafos ----------

    inner class ParaHolder(val tv: TextView) : RecyclerView.ViewHolder(tv) {
        var para = -1
        var spannable: Spannable? = null
        val sentenceSpan = BackgroundColorSpan(colorSentence)
        val wordBg = BackgroundColorSpan(colorWordBg)
        val wordFg = ForegroundColorSpan(colorWordFg)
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
            h.tv.textSize = fontSize
            h.tv.setText(t.text.substring(p[0], p[1]), TextView.BufferType.SPANNABLE)
            h.spannable = h.tv.text as? Spannable
            applySpans(h)
        }
    }

    companion object {
        private val SPEEDS = floatArrayOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f)
    }
}
