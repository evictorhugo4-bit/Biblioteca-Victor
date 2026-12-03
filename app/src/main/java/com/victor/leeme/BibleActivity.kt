package com.victor.leeme

import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowInsetsControllerCompat

/** Pantalla de la Biblia Reina-Valera 1909. */
class BibleActivity : AppCompatActivity() {

    private lateinit var panel: BiblePanel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()
        Paginator.init(this)
        val look = Looks.current(this)
        val d = resources.displayMetrics.density

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(look.bg)
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((4 * d).toInt(), 0, (4 * d).toInt(), 0)
        }
        val back = ImageButton(this).apply {
            setImageResource(R.drawable.ic_back)
            setBackgroundResource(android.R.color.transparent)
            imageTintList = android.content.res.ColorStateList.valueOf(look.muted)
            contentDescription = "Volver"
            setOnClickListener { finish() }
        }
        top.addView(back, LinearLayout.LayoutParams((48 * d).toInt(), (48 * d).toInt()))
        top.addView(TextView(this).apply {
            text = "Santa Biblia · Reina-Valera 1909"
            setTypeface(Paginator.typeface(false), Typeface.ITALIC)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(look.text)
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(android.view.View(this), LinearLayout.LayoutParams((48 * d).toInt(), 1))
        root.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (52 * d).toInt()))

        val card = com.google.android.material.card.MaterialCardView(this).apply {
            setCardBackgroundColor(look.page)
            radius = 3 * d
            cardElevation = 4 * d
            strokeWidth = 0
        }
        panel = BiblePanel(this, look)
        card.addView(panel)
        root.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
            setMargins((10 * d).toInt(), 0, (10 * d).toInt(), (10 * d).toInt())
        })
        setContentView(root)

        window.statusBarColor = look.bg
        window.navigationBarColor = look.bg
        WindowInsetsControllerCompat(window, root).apply {
            isAppearanceLightStatusBars = !look.dark
            isAppearanceLightNavigationBars = !look.dark
        }

        val b = intent.getIntExtra("book", -1)
        if (b in 0..65) {
            panel.open(Ref(b, intent.getIntExtra("chap", 1), intent.getIntExtra("verse", 0), intent.getIntExtra("verse2", 0)))
        }
    }

    override fun onResume() {
        super.onResume()
        panel.refresh()
    }

    override fun onStop() {
        super.onStop()
        Backup.auto(this)
    }
}
