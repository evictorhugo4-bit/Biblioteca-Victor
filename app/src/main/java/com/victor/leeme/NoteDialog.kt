package com.victor.leeme

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Ventana para resaltar con un color y escribir una nota (en un libro o en la Biblia). */
object NoteDialog {

    fun show(
        activity: AppCompatActivity,
        existing: Note?,
        docId: String,
        start: Int,
        end: Int,
        quote: String,
        onDone: () -> Unit
    ) {
        val ctx = activity
        val d = ctx.resources.displayMetrics.density
        var color = existing?.color ?: 0

        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * d).toInt(), (8 * d).toInt(), (20 * d).toInt(), 0)
        }
        box.addView(TextView(ctx).apply {
            text = "«" + quote.trim().take(280) + if (quote.length > 280) "…»" else "»"
            setTypeface(Paginator.typeface(false), Typeface.ITALIC)
            maxLines = 5
            textSize = 14f
            setPadding(0, 0, 0, (12 * d).toInt())
        })

        // Colores
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, (12 * d).toInt())
        }
        val dots = ArrayList<TextView>()
        fun paintDots() {
            dots.forEachIndexed { i, v ->
                v.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(NoteColors.SOLID[i])
                    if (i == color) setStroke((3 * d).toInt(), 0xFF3A2E24.toInt())
                }
                v.text = if (i == NoteColors.NONE) "∅" else if (i == color) "✓" else ""
            }
        }
        for (i in NoteColors.SOLID.indices) {
            val v = TextView(ctx).apply {
                gravity = Gravity.CENTER
                textSize = 14f
                setTextColor(0xFF3A2E24.toInt())
                contentDescription = NoteColors.NAMES[i]
                layoutParams = LinearLayout.LayoutParams((34 * d).toInt(), (34 * d).toInt()).apply {
                    marginEnd = (10 * d).toInt()
                }
                setOnClickListener {
                    color = i
                    paintDots()
                }
            }
            dots.add(v)
            row.addView(v)
        }
        paintDots()
        box.addView(row)

        val edit = EditText(ctx).apply {
            hint = "Escribí tu nota (opcional)"
            setText(existing?.text ?: "")
            minLines = 3
            maxLines = 10
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        box.addView(edit)

        val builder = MaterialAlertDialogBuilder(ctx)
            .setTitle(if (existing == null) "Resaltar y anotar" else "Tu resaltado")
            .setView(android.widget.ScrollView(ctx).apply { addView(box) })
            .setPositiveButton("Guardar") { _, _ ->
                val txt = edit.text.toString().trim()
                if (existing == null) {
                    Notes.add(ctx, docId, start, end, color, txt, quote)
                } else {
                    existing.color = color
                    existing.text = txt
                    Notes.update(ctx, existing)
                }
                Backup.auto(ctx, force = true)
                onDone()
            }
            .setNegativeButton("Cancelar", null)
        if (existing != null) {
            builder.setNeutralButton("🗑 Quitar") { _, _ ->
                Notes.delete(ctx, existing.id)
                onDone()
            }
        }
        builder.show()
    }
}
