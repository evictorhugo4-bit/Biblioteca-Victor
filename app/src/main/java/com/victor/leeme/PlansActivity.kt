package com.victor.leeme

import android.Manifest
import android.app.TimePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Planes de lectura: qué leer hoy, cuánto llevás, y un aviso diario. */
class PlansActivity : AppCompatActivity() {

    private lateinit var look: Look
    private lateinit var listBox: LinearLayout
    private lateinit var reminderBtn: TextView

    private val askNotif = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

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
            text = "Planes de lectura"
            setTypeface(Paginator.typeface(false), Typeface.ITALIC)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTextColor(look.text)
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(View(this), LinearLayout.LayoutParams((48 * d).toInt(), 1))
        root.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (52 * d).toInt()))

        val buttons = LinearLayout(this).apply { gravity = Gravity.CENTER }
        buttons.addView(pill("＋ Nuevo plan", true) { newPlan() })
        reminderBtn = pill("⏰ Recordatorio", false) { chooseReminder() }
        buttons.addView(reminderBtn)
        root.addView(buttons, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(0, (4 * d).toInt(), 0, (8 * d).toInt())
        })

        listBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), (24 * d).toInt())
        }
        root.addView(ScrollView(this).apply { addView(listBox) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        window.statusBarColor = look.bg
        window.navigationBarColor = look.bg
        WindowInsetsControllerCompat(window, root).isAppearanceLightStatusBars = !look.dark
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun pill(label: String, filled: Boolean, onClick: () -> Unit): TextView {
        val d = resources.displayMetrics.density
        return TextView(this).apply {
            text = label
            typeface = Paginator.typeface(false)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setPadding((18 * d).toInt(), (8 * d).toInt(), (18 * d).toInt(), (8 * d).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 20 * d
                if (filled) setColor(look.accent) else { setColor(0); setStroke((1 * d).toInt(), look.accent) }
            }
            setTextColor(if (filled) look.onAccent else look.accent)
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins((6 * d).toInt(), 0, (6 * d).toInt(), 0)
            }
        }
    }

    private fun render() {
        val d = resources.displayMetrics.density
        val rt = Plans.reminderTime(this)
        reminderBtn.text = if (rt == null) "⏰ Recordatorio" else "⏰ %02d:%02d".format(rt.first, rt.second)
        listBox.removeAllViews()
        val plans = Plans.all(this)
        if (plans.isEmpty()) {
            listBox.addView(TextView(this).apply {
                text = "Todavía no tenés planes.\n\nTocá «＋ Nuevo plan» para leer la Biblia en un año, el Nuevo Testamento, " +
                    "Salmos y Proverbios, o uno de tus libros de a poco, todos los días."
                setTypeface(Paginator.typeface(false), Typeface.ITALIC)
                setTextColor(look.muted)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setPadding((16 * d).toInt(), (24 * d).toInt(), (16 * d).toInt(), 0)
            })
            return
        }
        for (p in plans) listBox.addView(planCard(p))
    }

    private fun planCard(p: Plan): View {
        val d = resources.displayMetrics.density
        val day = Plans.today(p)
        val pct = p.done.size * 100 / p.days.coerceAtLeast(1)
        val behind = Plans.behind(p)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((18 * d).toInt(), (16 * d).toInt(), (18 * d).toInt(), (14 * d).toInt())
            background = GradientDrawable().apply { setColor(look.page); cornerRadius = 4 * d }
            elevation = 3 * d
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(0, (6 * d).toInt(), 0, (8 * d).toInt())
            }
            setOnLongClickListener { confirmDelete(p); true }
        }
        card.addView(TextView(this).apply {
            text = p.title
            setTypeface(Paginator.typeface(true), Typeface.BOLD)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setTextColor(look.text)
        })
        card.addView(TextView(this).apply {
            text = "Día ${day + 1} de ${p.days} · $pct% completado" + if (behind > 0) " · ⚠ $behind sin leer" else ""
            setTypeface(Paginator.typeface(false), Typeface.ITALIC)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(if (behind > 0) look.ribbon else look.muted)
            setPadding(0, (2 * d).toInt(), 0, (8 * d).toInt())
        })
        // Barra de avance
        val bar = LinearLayout(this).apply {
            background = GradientDrawable().apply { setColor(look.muted and 0x33FFFFFF); cornerRadius = 3 * d }
        }
        bar.addView(View(this).apply {
            background = GradientDrawable().apply { setColor(look.accent); cornerRadius = 3 * d }
        }, LinearLayout.LayoutParams(0, (6 * d).toInt(), pct.coerceAtLeast(1).toFloat()))
        bar.addView(View(this), LinearLayout.LayoutParams(0, (6 * d).toInt(), (100 - pct).coerceAtLeast(0).toFloat()))
        card.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (6 * d).toInt()))

        card.addView(TextView(this).apply {
            text = "Hoy:"
            typeface = Paginator.typeface(true)
            setTextColor(look.accent)
            setPadding(0, (12 * d).toInt(), 0, (2 * d).toInt())
        })
        for (item in Plans.itemsFor(this, p, day)) card.addView(itemRow(item))

        val isDone = day in p.done
        card.addView(pill(if (isDone) "✓ Leído hoy" else "Marcar como leído", isDone) {
            Plans.setDone(this, p.id, day, !isDone)
            Backup.auto(this, force = true)
            render()
        }.apply {
            (layoutParams as LinearLayout.LayoutParams).setMargins(0, (10 * d).toInt(), 0, 0)
        })
        card.addView(TextView(this).apply {
            text = "Ver todos los días ›"
            setTextColor(look.muted)
            typeface = Paginator.typeface(false)
            setPadding(0, (10 * d).toInt(), 0, 0)
            setOnClickListener { showDays(p) }
        })
        return card
    }

    private fun itemRow(item: PlanItem): View {
        val d = resources.displayMetrics.density
        return TextView(this).apply {
            text = "▸ ${item.label}"
            typeface = Paginator.typeface(false)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(look.text)
            setPadding(0, (6 * d).toInt(), 0, (6 * d).toInt())
            setOnClickListener { openItem(item) }
        }
    }

    private fun openItem(item: PlanItem) {
        val r = item.ref
        if (r != null) {
            startActivity(Intent(this, BibleActivity::class.java).putExtra("book", r.book).putExtra("chap", r.chap))
        } else if (item.docId.isNotEmpty() && item.pos >= 0) {
            startActivity(Intent(this, ReaderActivity::class.java).putExtra("id", item.docId).putExtra("pos", item.pos))
        }
    }

    private fun showDays(p: Plan) {
        val labels = Array(p.days) { day ->
            val mark = if (day in p.done) "✓" else "○"
            "$mark  Día ${day + 1}: " + Plans.itemsFor(this, p, day).joinToString(", ") { it.label }
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(p.title)
            .setItems(labels) { _, day ->
                val items = Plans.itemsFor(this, p, day)
                val done = day in p.done
                MaterialAlertDialogBuilder(this)
                    .setTitle("Día ${day + 1}")
                    .setItems((items.map { "▸ " + it.label } + listOf(if (done) "↺ Marcar como no leído" else "✓ Marcar como leído")).toTypedArray()) { _, w ->
                        if (w < items.size) openItem(items[w]) else {
                            Plans.setDone(this, p.id, day, !done); render()
                        }
                    }
                    .show()
            }
            .setNegativeButton("Cerrar", null)
            .show()
    }

    private fun confirmDelete(p: Plan) {
        MaterialAlertDialogBuilder(this)
            .setTitle("¿Borrar este plan?")
            .setMessage(p.title)
            .setPositiveButton("Borrar") { _, _ -> Plans.delete(this, p.id); render() }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun newPlan() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Nuevo plan de lectura")
            .setItems(Plans.KINDS) { _, which ->
                when (which) {
                    0 -> created(Plans.create(this, "biblia", "La Biblia en un año", 365))
                    1 -> created(Plans.create(this, "nt", "El Nuevo Testamento en 90 días", 90))
                    2 -> created(Plans.create(this, "salmos", "Salmos y Proverbios en un mes", 31))
                    3 -> chooseBook()
                }
            }
            .show()
    }

    private fun chooseBook() {
        val docs = Storage.list(this)
        if (docs.isEmpty()) {
            Toast.makeText(this, "Primero agregá un libro a la biblioteca", Toast.LENGTH_LONG).show(); return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("¿Qué libro?")
            .setItems(docs.map { it.title }.toTypedArray()) { _, w ->
                val doc = docs[w]
                // Sugerencia: unos 20 minutos por día
                val suggested = (doc.length / (MainActivity.CHARS_PER_MIN * 20)).coerceIn(3, 365)
                val edit = EditText(this).apply {
                    inputType = InputType.TYPE_CLASS_NUMBER
                    setText(suggested.toString())
                }
                val pad = (20 * resources.displayMetrics.density).toInt()
                MaterialAlertDialogBuilder(this)
                    .setTitle("¿En cuántos días?")
                    .setMessage("Con $suggested días son unos 20 minutos por día.")
                    .setView(LinearLayout(this).apply { setPadding(pad, 0, pad, 0); addView(edit) })
                    .setPositiveButton("Crear") { _, _ ->
                        val n = edit.text.toString().toIntOrNull()?.coerceIn(1, 1000) ?: suggested
                        created(Plans.create(this, "libro", "${doc.title} en $n días", n, doc.id))
                    }
                    .setNegativeButton("Cancelar", null)
                    .show()
            }
            .show()
    }

    private fun created(p: Plan) {
        Backup.auto(this, force = true)
        render()
        if (Plans.reminderTime(this) == null) {
            MaterialAlertDialogBuilder(this)
                .setTitle("¿Te aviso todos los días?")
                .setMessage("Puedo mandarte un aviso con la lectura del día.")
                .setPositiveButton("Sí, elegir hora") { _, _ -> chooseReminder() }
                .setNegativeButton("No, gracias", null)
                .show()
        }
    }

    private fun chooseReminder() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            askNotif.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        val (h, m) = Plans.reminderTime(this) ?: (8 to 0)
        TimePickerDialog(this, { _, hh, mm ->
            Plans.setReminder(this, hh, mm)
            Toast.makeText(this, "Listo: te aviso todos los días a las %02d:%02d".format(hh, mm), Toast.LENGTH_LONG).show()
            render()
        }, h, m, true).show()
    }
}
