package com.victor.leeme

import android.text.InputType
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

/** Ventana para cargar título, autor y temas de un libro (para clasificar el índice maestro). */
object BookInfoDialog {

    fun show(activity: AppCompatActivity, id: String, onSaved: () -> Unit) {
        val doc = Storage.get(activity, id) ?: return
        val ctx = activity
        val density = ctx.resources.displayMetrics.density
        val pad = (20 * density).toInt()
        val gap = (12 * density).toInt()

        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
        }

        fun layout(hint: String): TextInputLayout =
            TextInputLayout(ctx, null, com.google.android.material.R.attr.textInputOutlinedStyle).apply {
                this.hint = hint
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = gap }
            }

        // Título
        val titleLayout = layout("Título")
        val titleField = TextInputEditText(titleLayout.context).apply {
            setText(doc.title)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        titleLayout.addView(titleField)
        box.addView(titleLayout)

        // Autor (sugiere los autores que ya cargaste)
        val authorLayout = layout("Autor")
        val authorField = MaterialAutoCompleteTextView(authorLayout.context).apply {
            setText(doc.author)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            threshold = 1
            setAdapter(ArrayAdapter(ctx, android.R.layout.simple_dropdown_item_1line, Storage.allAuthors(ctx)))
        }
        authorLayout.addView(authorField)
        box.addView(authorLayout)

        // Temas
        val topicsLayout = layout("Temas (separados por coma)")
        topicsLayout.helperText = "Ej: gracia, fe, oración"
        val topicsField = TextInputEditText(topicsLayout.context).apply {
            setText(doc.topics)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        topicsLayout.addView(topicsField)
        box.addView(topicsLayout)

        // Temas ya usados: tocar uno lo agrega
        val used = Storage.allTopics(ctx)
        if (used.isNotEmpty()) {
            box.addView(TextView(ctx).apply {
                text = "Temas que ya usaste (tocá para agregar):"
                setPadding(0, 0, 0, gap / 2)
            })
            val chips = ChipGroup(ctx)
            for (t in used) {
                chips.addView(Chip(ctx).apply {
                    text = t
                    setOnClickListener {
                        val current = topicsField.text.toString().split(',').map { it.trim() }
                            .filter { it.isNotEmpty() }
                        if (current.none { it.equals(t, ignoreCase = true) }) {
                            topicsField.setText((current + t).joinToString(", "))
                            topicsField.setSelection(topicsField.text?.length ?: 0)
                        }
                    }
                })
            }
            box.addView(chips)
        }

        val scroll = ScrollView(ctx).apply { addView(box) }

        MaterialAlertDialogBuilder(ctx)
            .setTitle("Datos del libro")
            .setView(scroll)
            .setPositiveButton("Guardar") { _, _ ->
                Storage.updateInfo(
                    ctx, id,
                    titleField.text.toString(),
                    authorField.text.toString(),
                    topicsField.text.toString()
                )
                onSaved()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }
}
