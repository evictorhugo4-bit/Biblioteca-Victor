package com.victor.leeme

import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowInsetsControllerCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions

/**
 * Estudio de palabra: la palabra original (hebreo o griego), su significado,
 * cómo la traduce la Reina-Valera 1909 y todos los versículos donde aparece.
 */
class WordStudyActivity : AppCompatActivity() {

    private sealed class Row {
        class Head(val e: LexEntry, val shown: String) : Row()
        class Title(val text: String) : Row()
        class Body(val text: CharSequence, val action: (() -> Unit)? = null) : Row()
        class Verse(val index: Int, val text: CharSequence, val label: String) : Row()
    }

    private lateinit var look: Look
    private lateinit var code: String
    private val rows = ArrayList<Row>()
    private val adapter = Adapter()
    private var translator: Translator? = null
    private var spanishDef: String? = null
    private var translating = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()
        Paginator.init(this)
        look = Looks.current(this)
        code = intent.getStringExtra("code") ?: run { finish(); return }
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
            text = "Estudio de palabra"
            setTypeface(Paginator.typeface(false), Typeface.ITALIC)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTextColor(look.text)
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(View(this), LinearLayout.LayoutParams((48 * d).toInt(), 1))
        root.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (52 * d).toInt()))

        val card = com.google.android.material.card.MaterialCardView(this).apply {
            setCardBackgroundColor(look.page); radius = 3 * d; cardElevation = 4 * d; strokeWidth = 0
        }
        card.addView(RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@WordStudyActivity)
            adapter = this@WordStudyActivity.adapter
            clipToPadding = false
            setPadding(0, (8 * d).toInt(), 0, (24 * d).toInt())
        })
        root.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
            setMargins((10 * d).toInt(), 0, (10 * d).toInt(), (10 * d).toInt())
        })
        setContentView(root)
        window.statusBarColor = look.bg
        window.navigationBarColor = look.bg
        WindowInsetsControllerCompat(window, root).isAppearanceLightStatusBars = !look.dark

        spanishDef = WordStudy.cachedSpanish(this, code)
        rows.add(Row.Body("Cargando…"))
        build()
    }

    override fun onDestroy() {
        translator?.close()
        super.onDestroy()
    }

    private fun build() {
        val shown = intent.getStringExtra("word") ?: ""
        Thread {
            val e = WordStudy.lex(this, code)
            val occ = WordStudy.occurrences(this, code)
            val rend = WordStudy.renderings(this, code)
            val out = ArrayList<Row>()
            if (e == null) {
                out.add(Row.Body("No encontré la palabra $code en el diccionario."))
            } else {
                out.add(Row.Head(e, shown))

                out.add(Row.Title("Cómo se traduce en la Reina-Valera 1909"))
                val sb = SpannableStringBuilder()
                for ((w, n) in rend.take(25)) {
                    if (sb.isNotEmpty()) sb.append("  ·  ")
                    val s = sb.length
                    sb.append(w)
                    sb.setSpan(StyleSpan(Typeface.BOLD), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.append(" ($n)")
                }
                out.add(Row.Body(if (sb.isEmpty()) "—" else sb))
                rend.firstOrNull()?.let { (w, _) ->
                    out.add(Row.Body("🔎 Buscar «$w» en todos mis libros", action = {
                        startActivity(Intent(this, SearchActivity::class.java).putExtra("q", w))
                    }))
                }

                out.add(Row.Title("Significado (diccionario Strong)"))
                out.add(Row.Body(spanishDef ?: e.definition.ifBlank { "—" }))
                if (spanishDef == null && e.definition.isNotBlank()) {
                    out.add(Row.Body("🌐 Traducir al español", action = { translate(e) }))
                }
                if (e.kjv.isNotBlank()) out.add(Row.Body("Usos en la versión inglesa KJV: ${e.kjv}"))
                if (e.derivation.isNotBlank()) out.add(Row.Body("Origen: ${e.derivation}"))

                // Dónde aparece
                val byBook = occ.groupBy { Bible.refAt(this, it).book }.toSortedMap()
                out.add(Row.Title("Aparece en ${occ.size} ${if (occ.size == 1) "versículo" else "versículos"}"))
                out.add(Row.Body(byBook.entries.joinToString("  ·  ") { "${Bible.NAMES[it.key]} ${it.value.size}" }))
                for (v in occ.take(400)) {
                    val r = Bible.refAt(this, v)
                    val text = Bible.verseText(this, v)
                    val vs = SpannableStringBuilder(text)
                    for (sp in WordStudy.spans(this, v)) if (code in sp.codes) {
                        vs.setSpan(BackgroundColorSpan(look.wordBg), sp.start, sp.end.coerceAtMost(text.length), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        vs.setSpan(StyleSpan(Typeface.BOLD), sp.start, sp.end.coerceAtMost(text.length), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    out.add(Row.Verse(v, vs, r.label()))
                }
                if (occ.size > 400) out.add(Row.Body("(se muestran los primeros 400)"))
                out.add(Row.Body("Diccionario: James Strong (dominio público), versión de Open Scriptures (CC-BY-SA)."))
            }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                rows.clear()
                rows.addAll(out)
                @Suppress("NotifyDataSetChanged")
                adapter.notifyDataSetChanged()
            }
        }.start()
    }

    /** Traduce la definición al español en el celular (la primera vez baja el traductor, ~30 MB). */
    private fun translate(e: LexEntry) {
        if (translating) return
        translating = true
        val t = translator ?: Translation.getClient(
            TranslatorOptions.Builder()
                .setSourceLanguage(TranslateLanguage.ENGLISH)
                .setTargetLanguage(TranslateLanguage.SPANISH)
                .build()
        ).also { translator = it }
        android.widget.Toast.makeText(this, "Traduciendo… (la primera vez baja el traductor, necesita internet)", android.widget.Toast.LENGTH_LONG).show()
        t.downloadModelIfNeeded(DownloadConditions.Builder().build())
            .addOnSuccessListener {
                t.translate(e.definition)
                    .addOnSuccessListener { es ->
                        translating = false
                        spanishDef = es
                        WordStudy.saveSpanish(this, e.code, es)
                        build()
                    }
                    .addOnFailureListener { fail() }
            }
            .addOnFailureListener { fail() }
    }

    private fun fail() {
        translating = false
        android.widget.Toast.makeText(this, "No se pudo traducir ahora. Probá con internet.", android.widget.Toast.LENGTH_LONG).show()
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
            tv.gravity = Gravity.START
            tv.setPadding((20 * d).toInt(), (6 * d).toInt(), (20 * d).toInt(), (6 * d).toInt())
            tv.setLineSpacing(0f, 1.3f)
            tv.typeface = Paginator.typeface(false)
            tv.setTextColor(look.text)
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            when (val r = rows[position]) {
                is Row.Head -> {
                    val sb = SpannableStringBuilder()
                    sb.append(r.e.lemma)
                    sb.setSpan(RelativeSizeSpan(2.2f), 0, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.setSpan(ForegroundColorSpan(look.accent), 0, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.append("\n")
                    val s = sb.length
                    sb.append(r.e.translit)
                    if (r.e.pron.isNotBlank()) sb.append("  ·  se pronuncia «${r.e.pron}»")
                    sb.setSpan(StyleSpan(Typeface.ITALIC), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.append("\n${r.e.language} · Strong ${r.e.code}")
                    if (r.shown.isNotBlank()) sb.append(" · en tu versículo: «${r.shown}»")
                    tv.text = sb
                    tv.gravity = Gravity.CENTER_HORIZONTAL
                    tv.setPadding((20 * d).toInt(), (16 * d).toInt(), (20 * d).toInt(), (10 * d).toInt())
                }
                is Row.Title -> {
                    tv.text = r.text
                    tv.setTypeface(Paginator.typeface(true), Typeface.BOLD)
                    tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                    tv.setTextColor(look.accent)
                    tv.setPadding((20 * d).toInt(), (18 * d).toInt(), (20 * d).toInt(), (4 * d).toInt())
                }
                is Row.Body -> {
                    tv.text = r.text
                    val act = r.action
                    if (act != null) {
                        tv.setTextColor(look.accent)
                        tv.background = GradientDrawable().apply {
                            setColor(look.bar); cornerRadius = 18 * d
                        }
                        tv.setOnClickListener { act() }
                    }
                }
                is Row.Verse -> {
                    val sb = SpannableStringBuilder(r.label).append("  ")
                    sb.setSpan(StyleSpan(Typeface.BOLD), 0, r.label.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.setSpan(ForegroundColorSpan(look.accent), 0, r.label.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.append(r.text)
                    tv.text = sb
                    tv.setOnClickListener {
                        val ref = Bible.refAt(this@WordStudyActivity, r.index)
                        startActivity(
                            Intent(this@WordStudyActivity, BibleActivity::class.java)
                                .putExtra("book", ref.book).putExtra("chap", ref.chap).putExtra("verse", ref.v1)
                        )
                    }
                }
            }
        }
    }
}
