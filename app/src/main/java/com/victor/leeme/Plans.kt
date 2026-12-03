package com.victor.leeme

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.util.Calendar
import java.util.UUID

/** Un plan de lectura: la Biblia en un año, el Nuevo Testamento, o uno de tus libros por partes. */
class Plan(
    val id: String,
    val kind: String,       // "biblia", "nt", "salmos", "libro"
    val title: String,
    val startDay: Long,     // día de inicio (LocalDate.toEpochDay)
    val days: Int,
    val docId: String = "",
    val done: MutableSet<Int> = HashSet()
)

/** Lo que hay que leer un día: un pasaje de la Biblia o una parte de un libro. */
class PlanItem(val label: String, val ref: Ref? = null, val docId: String = "", val pos: Int = -1)

object Plans {

    private fun file(ctx: Context) = File(ctx.filesDir, "planes.json")

    fun fileForBackup(ctx: Context): File = file(ctx)

    val KINDS = arrayOf(
        "📖 La Biblia completa en un año (365 días)",
        "✝️ El Nuevo Testamento en 90 días",
        "🎵 Salmos y Proverbios en un mes (31 días)",
        "📚 Uno de mis libros, por partes"
    )

    @Synchronized
    fun all(ctx: Context): MutableList<Plan> {
        val f = file(ctx)
        if (!f.exists()) return mutableListOf()
        return parse(f.readText())
    }

    private fun parse(json: String): MutableList<Plan> = try {
        val arr = JSONArray(json)
        MutableList(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            val done = HashSet<Int>()
            val d = o.optJSONArray("done")
            if (d != null) for (k in 0 until d.length()) done.add(d.getInt(k))
            Plan(o.getString("id"), o.getString("kind"), o.getString("title"), o.getLong("start"), o.getInt("days"),
                o.optString("doc", ""), done)
        }
    } catch (e: Exception) {
        mutableListOf()
    }

    @Synchronized
    fun saveAll(ctx: Context, plans: List<Plan>) {
        val arr = JSONArray()
        for (p in plans) {
            arr.put(
                JSONObject().put("id", p.id).put("kind", p.kind).put("title", p.title).put("start", p.startDay)
                    .put("days", p.days).put("doc", p.docId).put("done", JSONArray(p.done.sorted()))
            )
        }
        file(ctx).writeText(arr.toString())
    }

    fun create(ctx: Context, kind: String, title: String, days: Int, docId: String = ""): Plan {
        val p = Plan(UUID.randomUUID().toString(), kind, title, LocalDate.now().toEpochDay(), days, docId)
        val list = all(ctx)
        list.add(p)
        saveAll(ctx, list)
        return p
    }

    fun setDone(ctx: Context, planId: String, day: Int, done: Boolean) {
        val list = all(ctx)
        val p = list.firstOrNull { it.id == planId } ?: return
        if (done) p.done.add(day) else p.done.remove(day)
        saveAll(ctx, list)
    }

    fun delete(ctx: Context, planId: String) {
        val list = all(ctx)
        list.removeAll { it.id == planId }
        saveAll(ctx, list)
    }

    /** Une planes de una copia de seguridad (los que no estaban). */
    fun merge(ctx: Context, json: String): Int {
        val list = all(ctx)
        var n = 0
        for (p in parse(json)) {
            val i = list.indexOfFirst { it.id == p.id }
            if (i < 0) { list.add(p); n++ } else { list[i].done.addAll(p.done) }
        }
        saveAll(ctx, list)
        return n
    }

    /** Qué día del plan es hoy (0 = primer día). */
    fun today(p: Plan): Int = (LocalDate.now().toEpochDay() - p.startDay).toInt().coerceIn(0, p.days - 1)

    /** Días anteriores a hoy que quedaron sin leer. */
    fun behind(p: Plan): Int = (0 until today(p)).count { it !in p.done }

    // ---------- Qué leer cada día ----------

    private fun chaptersOf(kind: String): List<Pair<Int, Int>> {
        val books = when (kind) {
            "nt" -> Bible.NT_START..65
            "salmos" -> listOf(18, 19)
            else -> 0..65
        }
        val out = ArrayList<Pair<Int, Int>>()
        for (b in books) for (c in 1..Bible.CHAPTERS[b]) out.add(b to c)
        return out
    }

    fun itemsFor(ctx: Context, p: Plan, day: Int): List<PlanItem> {
        if (p.kind == "libro") return bookItems(ctx, p, day)
        val all = if (p.kind == "salmos") salmosYProverbios() else chaptersOf(p.kind)
        val from = (day.toLong() * all.size / p.days).toInt()
        val to = ((day + 1).toLong() * all.size / p.days).toInt()
        val slice = all.subList(from, to.coerceAtLeast(from))
        // Junta capítulos seguidos del mismo libro: "Génesis 1–3"
        val out = ArrayList<PlanItem>()
        var i = 0
        while (i < slice.size) {
            val (b, c) = slice[i]
            var j = i
            while (j + 1 < slice.size && slice[j + 1].first == b) j++
            val last = slice[j].second
            val label = if (last > c) "${Bible.NAMES[b]} $c–$last" else "${Bible.NAMES[b]} $c"
            out.add(PlanItem(label, Ref(b, c)))
            i = j + 1
        }
        return out
    }

    /** Salmos (150) y Proverbios (31) en 31 días: ~5 salmos y 1 proverbio por día. */
    private fun salmosYProverbios(): List<Pair<Int, Int>> {
        val out = ArrayList<Pair<Int, Int>>()
        for (d in 0 until 31) {
            val a = d * 150 / 31 + 1
            val b = (d + 1) * 150 / 31
            for (c in a..b) out.add(18 to c)
            out.add(19 to d + 1)
        }
        return out
    }

    private fun bookItems(ctx: Context, p: Plan, day: Int): List<PlanItem> {
        val doc = Storage.get(ctx, p.docId) ?: return listOf(PlanItem("(El libro ya no está en la biblioteca)"))
        val heads = Storage.loadHeadings(ctx, p.docId) ?: emptyList()
        val len = doc.length.coerceAtLeast(1)
        val from = (day.toLong() * len / p.days).toInt()
        val to = ((day + 1).toLong() * len / p.days).toInt()
        val pctA = (from.toLong() * 100 / len).toInt()
        val pctB = (to.toLong() * 100 / len).toInt()
        val inside = heads.filter { it.pos in from until to }.map { it.title }
        val label = if (inside.isNotEmpty()) {
            "${doc.title}: " + inside.take(3).joinToString(" · ") + if (inside.size > 3) " …" else ""
        } else {
            "${doc.title}: del $pctA% al $pctB%"
        }
        return listOf(PlanItem(label, docId = p.docId, pos = from))
    }

    // ---------- Recordatorio diario ----------

    private const val CHANNEL = "planes"

    fun reminderTime(ctx: Context): Pair<Int, Int>? {
        val prefs = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val h = prefs.getInt("planHour", -1)
        return if (h < 0) null else h to prefs.getInt("planMinute", 0)
    }

    fun setReminder(ctx: Context, hour: Int, minute: Int) {
        ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).edit()
            .putInt("planHour", hour).putInt("planMinute", minute).apply()
        schedule(ctx)
    }

    fun cancelReminder(ctx: Context) {
        ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putInt("planHour", -1).apply()
        (ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(alarmIntent(ctx))
    }

    private fun alarmIntent(ctx: Context): PendingIntent = PendingIntent.getBroadcast(
        ctx, 7, Intent(ctx, PlanReminderReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    /** Programa el aviso diario (se vuelve a programar al reiniciar el celular). */
    fun schedule(ctx: Context) {
        val (h, m) = reminderTime(ctx) ?: return
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, m); set(Calendar.SECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
        }
        (ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager).setInexactRepeating(
            AlarmManager.RTC_WAKEUP, cal.timeInMillis, AlarmManager.INTERVAL_DAY, alarmIntent(ctx)
        )
    }

    fun notifyToday(ctx: Context) {
        val plans = all(ctx).filter { today(it) !in it.done }
        if (plans.isEmpty()) return
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Planes de lectura", NotificationManager.IMPORTANCE_DEFAULT))
        }
        val text = plans.joinToString("\n") { p -> itemsFor(ctx, p, today(p)).joinToString(", ") { it.label } }
        val open = PendingIntent.getActivity(
            ctx, 8, Intent(ctx, PlansActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_leeme)
            .setContentTitle("📖 Tu lectura de hoy")
            .setContentText(text.lineSequence().first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try { nm.notify(43, n) } catch (e: SecurityException) { }
    }
}

/** Muestra el aviso diario del plan de lectura y lo vuelve a programar al reiniciar. */
class PlanReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            Plans.schedule(context)
        } else {
            val pending = goAsync()
            Thread {
                try { Plans.notifyToday(context) } finally { pending.finish() }
            }.start()
        }
    }
}
