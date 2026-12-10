package com.umid.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar

/** Встроенная мелодия: мягкая версия для рассвета и бодрая для сигнала. */
class Track(val title: String, val soft: Int, val main: Int)

/** Один будильник со всеми своими настройками. days — битовая маска: Пн=1, Вт=2 ... Вс=64; 0 = один раз. */
data class LegacyAlarm(
    var id: Long = System.currentTimeMillis(),
    var h: Int = 7, var m: Int = 0,
    var days: Int = 31,
    var on: Boolean = true,
    var label: String = "",
    var goals: String = "",
    var soft: Int = 10, var esc: Int = 2,
    var snoozeMin: Int = 5, var snoozeMax: Int = 2,
    var melody: Int = 0,            // 0..4 встроенные (LegacyStore.TRACKS), 5 системный рингтон, 6 свой файл
    var melodyUri: String = "", var melodyName: String = "",
    var nags: String = ""           // свои подколы, по строке; пусто = стандартные
) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("h", h).put("m", m).put("days", days).put("on", on)
        .put("label", label).put("goals", goals).put("soft", soft).put("esc", esc)
        .put("snoozeMin", snoozeMin).put("snoozeMax", snoozeMax)
        .put("melody", melody).put("melodyUri", melodyUri).put("melodyName", melodyName).put("nags", nags)

    fun time(): String = "%02d:%02d".format(h, m)

    fun daysText(): String = when (days) {
        0 -> "Один раз"
        127 -> "Каждый день"
        31 -> "Будни"
        96 -> "Выходные"
        else -> LegacyStore.DAYS.filterIndexed { i, _ -> ((days shr i) and 1) == 1 }.joinToString(" ")
    }

    companion object {
        fun fromJson(o: JSONObject) = LegacyAlarm(
            id = o.optLong("id", System.currentTimeMillis()),
            h = o.optInt("h", 7).coerceIn(0, 23), m = o.optInt("m", 0).coerceIn(0, 59),
            days = o.optInt("days", 127) and 127, on = o.optBoolean("on", true),
            label = o.optString("label", ""), goals = o.optString("goals", ""),
            soft = o.optInt("soft", 10).coerceIn(0, 60), esc = o.optInt("esc", 2).coerceIn(1, 30),
            snoozeMin = o.optInt("snoozeMin", 5).coerceIn(1, 30), snoozeMax = o.optInt("snoozeMax", 2).coerceIn(0, 10),
            melody = o.optInt("melody", 0).coerceIn(0, 6), melodyUri = o.optString("melodyUri", ""),
            melodyName = o.optString("melodyName", ""), nags = o.optString("nags", "")
        )
    }
}

object LegacyStore {
    val DAYS = arrayOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс")
    const val RINGTONE = 5
    const val FILE = 6
    val TRACKS = listOf(
        Track("Рассвет", R.raw.soft, R.raw.alarm),
        Track("Колокольчики", R.raw.bells_soft, R.raw.bells_main),
        Track("Пианино", R.raw.piano_soft, R.raw.piano_main),
        Track("Птицы", R.raw.birds_soft, R.raw.birds_main),
        Track("Бодрый бит", R.raw.beat_soft, R.raw.beat_main)
    )

    fun prefs(c: Context) = c.getSharedPreferences("a", 0)
    fun name(c: Context): String = (prefs(c).getString("name", "Умид") ?: "Умид").ifBlank { "Умид" }
    fun master(c: Context): Boolean = prefs(c).getBoolean("master", true)
    fun setMaster(c: Context, v: Boolean) { prefs(c).edit().putBoolean("master", v).apply() }

    fun load(c: Context): MutableList<LegacyAlarm> {
        val p = prefs(c)
        val s = p.getString("alarms", null)
        if (s == null) {
            if (!p.contains("h")) return mutableListOf()
            // миграция со старой версии, где был один будильник
            val a = LegacyAlarm(
                h = p.getInt("h", 7), m = p.getInt("m", 0), days = 127, on = p.getBoolean("on", true),
                goals = p.getString("goals", "") ?: "", soft = p.getInt("soft", 10).coerceIn(0, 60), esc = p.getInt("esc", 2).coerceIn(1, 30)
            )
            val l = mutableListOf(a)
            save(c, l)
            return l
        }
        return try {
            val arr = JSONArray(s)
            val out = ArrayList<LegacyAlarm>()
            for (i in 0 until arr.length()) out.add(LegacyAlarm.fromJson(arr.getJSONObject(i)))
            out
        } catch (e: Exception) {
            mutableListOf()
        }
    }

    fun save(c: Context, l: List<LegacyAlarm>) {
        val arr = JSONArray()
        for (a in l) arr.put(a.toJson())
        prefs(c).edit().putString("alarms", arr.toString()).commit()
    }

    fun get(c: Context, id: Long): LegacyAlarm? = load(c).firstOrNull { it.id == id }

    fun upsert(c: Context, a: LegacyAlarm) {
        val l = load(c)
        val i = l.indexOfFirst { it.id == a.id }
        if (i >= 0) l[i] = a else l.add(a)
        save(c, l)
    }

    fun delete(c: Context, id: Long) {
        save(c, load(c).filter { it.id != id })
        recDir(c).listFiles()?.filter { it.name.startsWith("${id}_") }?.forEach { it.delete() }
    }

    fun recDir(c: Context) = File(c.filesDir, "rec")
    fun recFile(c: Context, id: Long, k: Int) = File(recDir(c), "${id}_$k.m4a")
}

object LegacySched {
    private fun dayIdx(cal: Calendar) = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7 // Пн=0 ... Вс=6

    /** Ближайшее время сигнала строго позже `now` и позже уже отработавшего `done`; -1 если нет. */
    fun nextMain(a: LegacyAlarm, now: Long, done: Long): Long {
        val lim = maxOf(now, done)
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, a.h); cal.set(Calendar.MINUTE, a.m)
        cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
        for (n in 0..8) {
            val okDay = a.days == 0 || ((a.days shr dayIdx(cal)) and 1) == 1
            if (okDay && cal.timeInMillis > lim) return cal.timeInMillis
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return -1L
    }

    private fun cands(c: Context): List<Pair<LegacyAlarm, Long>> {
        if (!LegacyStore.master(c)) return emptyList()
        val p = LegacyStore.prefs(c)
        val now = System.currentTimeMillis()
        val out = ArrayList<Pair<LegacyAlarm, Long>>()
        for (a in LegacyStore.load(c)) {
            if (!a.on) continue
            val d = p.getLong("done_${a.id}", 0L)
            val main = nextMain(a, now, if (d <= now + 3 * 3600_000L) d else 0L)
            if (main > 0) out.add(a to main)
        }
        return out
    }

    /** Ближайший включённый будильник и время его основного сигнала. */
    fun next(c: Context): Pair<LegacyAlarm, Long>? = cands(c).minByOrNull { it.second }

    /** Перепоставляет системный будильник на ближайший сигнал (с учётом «мягкой» фазы). */
    fun update(c: Context) {
        val am = c.getSystemService(AlarmManager::class.java)
        val now = System.currentTimeMillis()
        val pick = cands(c).minByOrNull { maxOf(it.second - it.first.soft * 60000L, now + 1500) }
        if (pick == null) {
            PendingIntent.getBroadcast(c, 1, Intent(c, AlarmReceiver::class.java).setAction("RING"),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)?.let { am.cancel(it); it.cancel() }
        } else {
            val a = pick.first
            val main = pick.second
            val trig = maxOf(main - a.soft * 60000L, now + 1500)
            val fl = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val pi = PendingIntent.getBroadcast(c, 1,
                Intent(c, AlarmReceiver::class.java).setAction("RING").putExtra("id", a.id).putExtra("main", main), fl)
            val show = PendingIntent.getActivity(c, 2, Intent(c, MainActivity::class.java), fl)
            am.setAlarmClock(AlarmManager.AlarmClockInfo(trig, show), pi)
        }
        try { AlarmWidget.refresh(c) } catch (e: Exception) { }
    }

    /** Отложенный сигнал: отдельный системный будильник, не мешает расписанию. */
    fun snooze(c: Context, id: Long, at: Long, count: Int) {
        val am = c.getSystemService(AlarmManager::class.java)
        val fl = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val pi = PendingIntent.getBroadcast(c, 9,
            Intent(c, AlarmReceiver::class.java).setAction("RING").putExtra("id", id).putExtra("main", at).putExtra("snz", count), fl)
        val show = PendingIntent.getActivity(c, 2, Intent(c, MainActivity::class.java), fl)
        am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), pi)
    }

    fun cancelSnooze(c: Context) {
        val am = c.getSystemService(AlarmManager::class.java)
        PendingIntent.getBroadcast(c, 9, Intent(c, AlarmReceiver::class.java).setAction("RING"),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)?.let { am.cancel(it); it.cancel() }
    }
}
