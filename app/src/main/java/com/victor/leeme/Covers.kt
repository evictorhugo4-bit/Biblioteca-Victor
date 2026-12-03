package com.victor.leeme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.util.LruCache
import java.io.FileOutputStream

/** Portadas de los libros: la primera página del PDF, o una imagen que elijas. */
object Covers {

    private const val WIDTH = 360
    private val cache = LruCache<String, Bitmap>(60)

    /** Dibuja la primera página de un PDF como portada. Devuelve null si no se puede. */
    fun renderPdf(ctx: Context, uri: Uri): Bitmap? = try {
        ctx.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                if (renderer.pageCount == 0) null else renderer.openPage(0).use { page ->
                    val w = WIDTH
                    val h = (w.toFloat() * page.height / page.width.coerceAtLeast(1)).toInt().coerceIn(200, 900)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp
                }
            }
        }
    } catch (e: Throwable) {
        null
    }

    /** Lee una imagen de la galería o de archivos, achicada para portada. */
    fun fromImage(ctx: Context, uri: Uri): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= WIDTH) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val raw = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        raw?.let { scale(it) }
    } catch (e: Throwable) {
        null
    }

    private fun scale(b: Bitmap): Bitmap {
        if (b.width <= WIDTH) return b
        val h = (b.height.toFloat() * WIDTH / b.width).toInt()
        return Bitmap.createScaledBitmap(b, WIDTH, h, true)
    }

    fun save(ctx: Context, id: String, bmp: Bitmap) {
        FileOutputStream(Storage.coverFile(ctx, id)).use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        cache.remove(id)
    }

    fun remove(ctx: Context, id: String) {
        Storage.coverFile(ctx, id).delete()
        cache.remove(id)
    }

    /** Portada guardada del libro (o null si no tiene). */
    fun load(ctx: Context, id: String): Bitmap? {
        cache.get(id)?.let { return it }
        val f = Storage.coverFile(ctx, id)
        if (!f.exists()) return null
        val b = BitmapFactory.decodeFile(f.path) ?: return null
        cache.put(id, b)
        return b
    }

    fun forget(id: String) {
        cache.remove(id)
    }
}
