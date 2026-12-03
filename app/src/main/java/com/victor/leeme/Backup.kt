package com.victor.leeme

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Copia de seguridad de toda la biblioteca en un solo archivo (.zip): libros, títulos del índice,
 * portadas, autores, temas, marcadores y dónde quedaste. Se guarda donde elijas (Google Drive)
 * y después se actualiza sola.
 */
object Backup {

    private const val PREFS = "backup"
    private val safeName = Regex("^[A-Za-z0-9._-]+$")

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun target(ctx: Context): Uri? = prefs(ctx).getString("uri", null)?.let { Uri.parse(it) }

    fun lastBackup(ctx: Context): Long = prefs(ctx).getLong("last", 0L)

    fun lastError(ctx: Context): String? = prefs(ctx).getString("error", null)

    fun setTarget(ctx: Context, uri: Uri) {
        prefs(ctx).edit().putString("uri", uri.toString()).remove("error").apply()
    }

    /** Escribe la copia completa en el archivo elegido. Devuelve cuántos libros guardó. */
    @Synchronized
    fun write(ctx: Context, uri: Uri): Int {
        val docs = Storage.list(ctx)
        val out = ctx.contentResolver.openOutputStream(uri, "wt")
            ?: throw IllegalStateException("No se pudo abrir el archivo de copia")
        ZipOutputStream(out.buffered()).use { zip ->
            val index = File(ctx.filesDir, "docs.json")
            if (index.exists()) addFile(zip, "docs.json", index)
            val dir = Storage.docsDir(ctx)
            dir.listFiles()?.filter { it.isFile }?.forEach { addFile(zip, "docs/" + it.name, it) }
            // Resaltados, notas y planes de lectura
            Notes.fileForBackup(ctx).takeIf { it.exists() }?.let { addFile(zip, "notas.json", it) }
            Plans.fileForBackup(ctx).takeIf { it.exists() }?.let { addFile(zip, "planes.json", it) }
            // Preferencias de lectura (letra, apariencia, velocidad, voz)
            val settings = File(ctx.applicationInfo.dataDir, "shared_prefs/settings.xml")
            if (settings.exists()) addFile(zip, "settings.xml", settings)
        }
        prefs(ctx).edit().putLong("last", System.currentTimeMillis()).remove("error").apply()
        return docs.size
    }

    private fun addFile(zip: ZipOutputStream, name: String, f: File) {
        zip.putNextEntry(ZipEntry(name))
        FileInputStream(f).use { it.copyTo(zip) }
        zip.closeEntry()
    }

    /**
     * Trae los libros de una copia. No borra nada: agrega los que no están y,
     * si un libro está en los dos lados, se queda con la versión más nueva.
     * Devuelve cuántos libros agregó o actualizó.
     */
    @Synchronized
    fun restore(ctx: Context, uri: Uri): Int {
        val tmp = File(ctx.cacheDir, "restaurar").apply { deleteRecursively(); mkdirs() }
        val input = ctx.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("No se pudo abrir la copia")
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name
                // Solo se aceptan los archivos que esta app guarda (nada de rutas raras)
                val target = when {
                    entry.isDirectory -> null
                    name == "docs.json" -> File(tmp, "docs.json")
                    name == "notas.json" -> File(tmp, "notas.json")
                    name == "planes.json" -> File(tmp, "planes.json")
                    name.startsWith("docs/") && safeName.matches(name.removePrefix("docs/")) ->
                        File(File(tmp, "docs").apply { mkdirs() }, name.removePrefix("docs/"))
                    else -> null
                }
                if (target != null) FileOutputStream(target).use { zip.copyTo(it) }
                zip.closeEntry()
            }
        }
        val backupIndex = File(tmp, "docs.json")
        if (!backupIndex.exists()) {
            tmp.deleteRecursively()
            throw IllegalStateException("Ese archivo no es una copia de Biblioteca Victor")
        }
        val incoming = Storage.parse(backupIndex.readText())
        val local = Storage.list(ctx)
        val docsDir = Storage.docsDir(ctx)
        val tmpDocs = File(tmp, "docs")
        var changed = 0
        for (b in incoming) {
            val mine = local.firstOrNull { it.id == b.id }
            if (mine != null && mine.updatedAt >= b.updatedAt) continue
            tmpDocs.listFiles()?.filter { it.name.startsWith(b.id + ".") }?.forEach {
                it.copyTo(File(docsDir, it.name), overwrite = true)
            }
            if (mine != null) local.remove(mine)
            local.add(b)
            Covers.forget(b.id)
            SearchIndex.invalidate(b.id)
            changed++
        }
        Storage.saveAll(ctx, local)
        File(tmp, "notas.json").takeIf { it.exists() }?.let { changed += Notes.merge(ctx, it.readText()) }
        File(tmp, "planes.json").takeIf { it.exists() }?.let { changed += Plans.merge(ctx, it.readText()) }
        tmp.deleteRecursively()
        return changed
    }

    /**
     * Copia automática: si ya elegiste dónde guardar, actualiza la copia
     * (como mucho cada 15 minutos, o enseguida si force = true). Corre en segundo plano.
     */
    fun auto(ctx: Context, force: Boolean = false) {
        val app = ctx.applicationContext
        val uri = target(app) ?: return
        if (!force && System.currentTimeMillis() - lastBackup(app) < 15 * 60 * 1000L) return
        Thread {
            try {
                write(app, uri)
            } catch (e: Throwable) {
                prefs(app).edit().putString("error", e.message ?: e.javaClass.simpleName).apply()
            }
        }.start()
    }
}
