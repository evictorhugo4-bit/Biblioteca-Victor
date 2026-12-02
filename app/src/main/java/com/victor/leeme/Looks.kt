package com.victor.leeme

import android.content.Context

/** Apariencia de las páginas: papel, blanco o noche (se usa en la lectura y en el índice). */
class Look(
    val bg: Int, val page: Int, val bar: Int, val text: Int, val muted: Int,
    val sentence: Int, val wordBg: Int, val wordFg: Int, val mark: Int,
    val ribbon: Int, val accent: Int, val onAccent: Int, val dark: Boolean
)

object Looks {
    private fun c(v: Long) = v.toInt()

    val ALL = arrayOf(
        // Papel: hoja crema, tinta marrón oscuro, resaltador amarillo
        Look(
            bg = c(0xFFE8DCC4), page = c(0xFFFBF4E4), bar = c(0xFFEFE4CC), text = c(0xFF3A2E24),
            muted = c(0xFF8A7862), sentence = c(0x88F6D365), wordBg = c(0xFFE0A526), wordFg = c(0xFF2A1F15),
            mark = c(0x55C0392B), ribbon = c(0xFFB03A2E), accent = c(0xFF8B5A2B), onAccent = c(0xFFFFF8EC),
            dark = false
        ),
        // Blanco
        Look(
            bg = c(0xFFEDEDED), page = c(0xFFFFFFFF), bar = c(0xFFF6F6F6), text = c(0xFF1E1E1E),
            muted = c(0xFF777777), sentence = c(0x77FFE082), wordBg = c(0xFFFFB300), wordFg = c(0xFF1E1E1E),
            mark = c(0x44E53935), ribbon = c(0xFFD32F2F), accent = c(0xFF5E35B1), onAccent = c(0xFFFFFFFF),
            dark = false
        ),
        // Noche: fondo oscuro cálido, letra sepia suave
        Look(
            bg = c(0xFF121110), page = c(0xFF1E1B18), bar = c(0xFF181614), text = c(0xFFD9CDB8),
            muted = c(0xFF8C8273), sentence = c(0x44E9B949), wordBg = c(0xFFB08932), wordFg = c(0xFFFFFFFF),
            mark = c(0x55E57373), ribbon = c(0xFFE57373), accent = c(0xFFD9A35B), onAccent = c(0xFF1E1B18),
            dark = true
        )
    )

    fun current(ctx: Context): Look {
        val i = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).getInt("look", 0)
        return ALL[i.coerceIn(0, ALL.size - 1)]
    }
}
