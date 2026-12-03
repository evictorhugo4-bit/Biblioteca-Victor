package com.victor.leeme

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.media.app.NotificationCompat.MediaStyle
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Motor de lectura. Vive en un servicio en primer plano para que siga leyendo
 * con la pantalla bloqueada o con la app minimizada. Muestra controles en la
 * notificación, en la pantalla de bloqueo y responde a los botones de los auriculares.
 */
class ReaderService : Service(), TextToSpeech.OnInitListener {

    interface Listener {
        fun onStateChanged()
        fun onFinished()
        fun onMessage(msg: String)
    }

    inner class LocalBinder : Binder() {
        val service: ReaderService get() = this@ReaderService
    }

    private val binder = LocalBinder()

    var docId: String? = null
        private set
    var docTitle = ""
        private set
    var structure: TextStructure? = null
        private set
    var curSentence = 0
        private set
    var position = 0
        private set
    var wordStart = -1
        private set
    var wordEnd = -1
        private set
    var playing = false
        private set
    var rate = 1f
        private set
    var listener: Listener? = null

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var ttsFailed = false
    private var pendingPlay = false
    private var utterBase = 0
    private var currentUtterId: String? = null
    private var utterSeq = 0
    private var resumeOnFocusGain = false
    private var isForeground = false
    private var noisyRegistered = false

    private lateinit var prefs: SharedPreferences
    private lateinit var session: MediaSessionCompat
    private lateinit var audioManager: AudioManager
    private var focusRequest: AudioFocusRequest? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val main = Handler(Looper.getMainLooper())

    private val speechAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    /** Si se desconectan los auriculares, pausa (como cualquier reproductor). */
    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) pause()
        }
    }

    /** Llamadas, otra app con audio, etc. */
    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                resumeOnFocusGain = false
                pause()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                if (playing) {
                    resumeOnFocusGain = true
                    pause(keepFocus = true)
                }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (resumeOnFocusGain) {
                    resumeOnFocusGain = false
                    play()
                }
            }
        }
    }

    // ---------- Ciclo de vida ----------

    override fun onCreate() {
        super.onCreate()
        prefs = getSharedPreferences("settings", MODE_PRIVATE)
        rate = prefs.getFloat("rate", 1f)
        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        createChannel()
        session = MediaSessionCompat(this, "BibliotecaVictor").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() { play() }
                override fun onPause() { pause() }
                override fun onSkipToNext() { jumpSentence(1) }
                override fun onSkipToPrevious() { jumpSentence(-1) }
                override fun onStop() { close() }
            })
            isActive = true
        }
        updateSessionState()
        tts = TextToSpeech(this, this)
    }

    override fun onBind(intent: Intent): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground()
        when (intent?.action) {
            ACTION_TOGGLE -> if (playing) pause() else play()
            ACTION_NEXT -> jumpSentence(1)
            ACTION_PREV -> jumpSentence(-1)
            ACTION_CLOSE -> {
                close(); return START_NOT_STICKY
            }
        }
        if (docId == null) close()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        pause()
        currentUtterId = null
        tts?.stop()
        tts?.shutdown()
        tts = null
        session.isActive = false
        session.release()
        releaseWake()
        super.onDestroy()
    }

    // ---------- Documento ----------

    /** Carga un documento. Si es el mismo que ya está cargado, no hace nada. */
    fun load(id: String): Boolean {
        if (id == docId && structure != null) return true
        if (playing) pause()
        val doc = Storage.get(this, id) ?: return false
        val st = TextStructure(Storage.text(this, id))
        if (st.sentences.isEmpty()) return false
        docId = id
        docTitle = doc.title
        structure = st
        position = if (doc.position >= st.text.length) 0 else doc.position.coerceAtLeast(0)
        curSentence = st.sentenceAt(position)
        wordStart = -1
        wordEnd = -1
        session.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, docTitle)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, "Biblioteca Victor")
                .build()
        )
        notifyChanged()
        return true
    }

    /** Vuelve a leer el libro del disco (después de editar su texto), quedando en [keepAt]. */
    fun reload(keepAt: Int) {
        val id = docId ?: return
        if (playing) pause()
        val doc = Storage.get(this, id) ?: return
        val st = TextStructure(Storage.text(this, id))
        if (st.sentences.isEmpty()) return
        structure = st
        docTitle = doc.title
        position = keepAt.coerceIn(0, max(0, st.text.length - 1))
        curSentence = st.sentenceAt(position)
        wordStart = -1
        wordEnd = -1
        persist()
        notifyChanged()
    }

    // ---------- Voz ----------

    override fun onInit(status: Int) {
        val t = tts
        if (status != TextToSpeech.SUCCESS || t == null) {
            ttsFailed = true
            listener?.onMessage("No se pudo iniciar la voz. Instalá o activá \"Servicios de voz de Google\".")
            return
        }
        t.setAudioAttributes(speechAttributes)
        val savedVoice = prefs.getString("voice", null)
        val voice: Voice? = savedVoice?.let { name ->
            try { t.voices?.firstOrNull { it.name == name } } catch (e: Exception) { null }
        }
        if (voice != null) {
            t.setVoice(voice)
        } else if (t.setLanguage(Locale("es", "AR")) < 0) {
            if (t.setLanguage(Locale("es", "US")) < 0 && t.setLanguage(Locale("es", "ES")) < 0) {
                t.setLanguage(Locale("es"))
            }
        }
        t.setSpeechRate(rate)
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) {}

            override fun onDone(utteranceId: String) {
                main.post { onUtteranceDone(utteranceId) }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String) {
                main.post { onUtteranceDone(utteranceId) }
            }

            override fun onError(utteranceId: String, errorCode: Int) {
                main.post { onUtteranceDone(utteranceId) }
            }

            override fun onRangeStart(utteranceId: String, start: Int, end: Int, frame: Int) {
                main.post { onWord(utteranceId, start, end) }
            }
        })
        ttsReady = true
        listener?.onStateChanged()
        if (pendingPlay) {
            pendingPlay = false
            play()
        }
    }

    fun play() {
        if (structure == null) return
        if (ttsFailed) {
            listener?.onMessage("La voz del teléfono no está disponible.")
            return
        }
        if (!ttsReady) {
            pendingPlay = true
            return
        }
        if (!requestFocus()) {
            listener?.onMessage("Otra app está usando el audio.")
            return
        }
        playing = true
        acquireWake()
        registerNoisy()
        if (!isForeground) {
            try {
                ContextCompat.startForegroundService(this, Intent(this, ReaderService::class.java))
            } catch (e: Exception) {
                // Android no deja arrancar desde segundo plano en algunos casos; se sigue igual.
            }
        }
        speakFrom(position)
    }

    fun pause(keepFocus: Boolean = false) {
        pendingPlay = false
        if (!playing) return
        playing = false
        currentUtterId = null
        tts?.stop()
        persist()
        releaseWake()
        unregisterNoisy()
        if (!keepFocus) abandonFocus()
        notifyChanged()
    }

    fun toggle() {
        if (playing) pause() else play()
    }

    /** Empieza a hablar desde una posición del texto (puede ser a mitad de oración). */
    private fun speakFrom(absPos: Int) {
        val t = tts ?: return
        val st = structure ?: return
        var pos = absPos
        while (curSentence < st.sentences.size && pos >= st.sentences[curSentence][1]) {
            curSentence++
            if (curSentence < st.sentences.size) pos = st.sentences[curSentence][0]
        }
        if (curSentence >= st.sentences.size) {
            onFinished(); return
        }
        val s = st.sentences[curSentence]
        if (pos < s[0]) pos = s[0]

        utterBase = pos
        position = pos
        wordStart = -1
        wordEnd = -1
        val id = "u${++utterSeq}"
        currentUtterId = id
        persist()
        notifyChanged()
        t.speak(st.text.substring(pos, s[1]), TextToSpeech.QUEUE_FLUSH, null, id)
    }

    private fun onUtteranceDone(id: String) {
        val st = structure ?: return
        if (id != currentUtterId || !playing) return
        curSentence++
        if (curSentence >= st.sentences.size) onFinished() else speakFrom(st.sentences[curSentence][0])
    }

    private fun onWord(id: String, start: Int, end: Int) {
        val st = structure ?: return
        if (id != currentUtterId || curSentence !in st.sentences.indices) return
        val a = utterBase + start
        val b = min(utterBase + end, st.sentences[curSentence][1])
        if (a >= b) return
        position = a
        wordStart = a
        wordEnd = b
        listener?.onStateChanged()
    }

    private fun onFinished() {
        val id = docId ?: return
        val st = structure ?: return
        playing = false
        currentUtterId = null
        Storage.savePosition(this, id, st.text.length)
        curSentence = 0
        position = 0
        wordStart = -1
        wordEnd = -1
        releaseWake()
        unregisterNoisy()
        abandonFocus()
        notifyChanged()
        listener?.onFinished()
    }

    fun jumpSentence(delta: Int) {
        val st = structure ?: return
        var target = curSentence + delta
        // "Anterior" a mitad de una oración vuelve al principio de esa misma oración
        if (delta < 0 && curSentence in st.sentences.indices && position > st.sentences[curSentence][0] + 3) {
            target = curSentence
        }
        target = target.coerceIn(0, st.sentences.size - 1)
        jumpTo(st.sentences[target][0])
    }

    fun jumpTo(abs: Int) {
        val st = structure ?: return
        curSentence = st.sentenceAt(abs)
        position = max(abs, st.sentences[curSentence][0])
        wordStart = -1
        wordEnd = -1
        if (playing) {
            speakFrom(position)
        } else {
            persist()
            notifyChanged()
        }
    }

    fun setRate(r: Float) {
        rate = r
        prefs.edit().putFloat("rate", rate).apply()
        tts?.setSpeechRate(rate)
        if (playing) speakFrom(position) else notifyChanged()
    }

    fun voices(): List<Voice> =
        try { tts?.voices?.toList() ?: emptyList() } catch (e: Exception) { emptyList() }

    fun setVoice(v: Voice) {
        tts?.setVoice(v)
        prefs.edit().putString("voice", v.name).apply()
        if (playing) speakFrom(position)
    }

    /** Cierra el reproductor y saca la notificación. */
    fun close() {
        pause()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        isForeground = false
        stopSelf()
    }

    private fun persist() {
        val id = docId ?: return
        Storage.savePosition(this, id, position)
    }

    private fun notifyChanged() {
        updateSessionState()
        if (isForeground) {
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIF_ID, buildNotification())
        }
        listener?.onStateChanged()
    }

    // ---------- Audio, energía ----------

    private fun requestFocus(): Boolean {
        val req = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(speechAttributes)
            .setOnAudioFocusChangeListener(focusListener, main)
            .build()
            .also { focusRequest = it }
        return audioManager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abandonFocus() {
        focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
    }

    private fun acquireWake() {
        val wl = wakeLock ?: (getSystemService(POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BibliotecaVictor:lectura")
            .apply { setReferenceCounted(false) }
            .also { wakeLock = it }
        wl.acquire(4 * 60 * 60 * 1000L)
    }

    private fun releaseWake() {
        wakeLock?.let { if (it.isHeld) it.release() }
    }

    private fun registerNoisy() {
        if (noisyRegistered) return
        ContextCompat.registerReceiver(
            this, noisyReceiver,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        noisyRegistered = true
    }

    private fun unregisterNoisy() {
        if (!noisyRegistered) return
        try { unregisterReceiver(noisyReceiver) } catch (e: Exception) { }
        noisyRegistered = false
    }

    // ---------- Notificación y pantalla de bloqueo ----------

    private fun goForeground() {
        ServiceCompat.startForeground(
            this, NOTIF_ID, buildNotification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        )
        isForeground = true
    }

    private fun updateSessionState() {
        val state = if (playing) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or
                        PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or
                        PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                        PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackStateCompat.ACTION_STOP
                )
                .setState(state, PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, if (playing) rate else 0f)
                .build()
        )
    }

    private fun createChannel() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL) == null) {
            val ch = NotificationChannel(CHANNEL, "Lectura en voz alta", NotificationManager.IMPORTANCE_LOW)
            ch.setShowBadge(false)
            nm.createNotificationChannel(ch)
        }
    }

    private fun actionIntent(action: String): PendingIntent =
        PendingIntent.getForegroundService(
            this, action.hashCode(),
            Intent(this, ReaderService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, ReaderActivity::class.java)
            .putExtra("id", docId)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val open = PendingIntent.getActivity(
            this, 1, openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val snippet = structure?.sentenceText(curSentence) ?: ""
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_leeme)
            .setContentTitle(docTitle.ifBlank { "Biblioteca Victor" })
            .setContentText(snippet)
            .setContentIntent(open)
            .setDeleteIntent(actionIntent(ACTION_CLOSE))
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setOngoing(playing)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .addAction(R.drawable.ic_prev, "Anterior", actionIntent(ACTION_PREV))
            .addAction(
                if (playing) R.drawable.ic_pause else R.drawable.ic_play,
                if (playing) "Pausa" else "Leer",
                actionIntent(ACTION_TOGGLE)
            )
            .addAction(R.drawable.ic_next, "Siguiente", actionIntent(ACTION_NEXT))
            .setStyle(
                MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .build()
    }

    companion object {
        private const val CHANNEL = "lectura"
        private const val NOTIF_ID = 42
        private const val ACTION_TOGGLE = "com.victor.leeme.TOGGLE"
        private const val ACTION_NEXT = "com.victor.leeme.NEXT"
        private const val ACTION_PREV = "com.victor.leeme.PREV"
        private const val ACTION_CLOSE = "com.victor.leeme.CLOSE"
    }
}
