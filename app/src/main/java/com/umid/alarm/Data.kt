package com.umid.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.location.LocationManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import java.util.Calendar
import kotlin.random.Random

/** days: битовая маска Пн=1 ... Вс=64; 0 — один раз. */
data class Alarm(
    var id: Int, var h: Int = 7, var m: Int = 0, var on: Boolean = true, var days: Int = 127,
    var label: String = "", var soft: String = "soft_dawn", var sound: String = "alarm_bells",
    var softMinutes: Int? = null
) {
    fun time(): String = "%02d:%02d".format(h, m)
}

fun daysText(m: Int) = when (m) {
    0 -> "Один раз"; 127 -> "Каждый день"; 31 -> "Будни"; 96 -> "Выходные"
    else -> listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс").filterIndexed { i, _ -> ((m shr i) and 1) == 1 }.joinToString(" ")
}

object Store {
    private fun p(c: Context) = c.getSharedPreferences("a", 0)

    fun master(c: Context): Boolean = p(c).getBoolean("master", true)
    fun setMaster(c: Context, enabled: Boolean) { p(c).edit().putBoolean("master", enabled).apply() }

    fun load(c: Context): MutableList<Alarm> {
        val s = p(c).getString("alarms", null)
        if (s == null) { // миграция со старой версии с одним будильником
            val l = if (p(c).contains("h")) mutableListOf(Alarm(1, p(c).getInt("h", 7), p(c).getInt("m", 0), p(c).getBoolean("on", false))) else mutableListOf()
            save(c, l); return l
        }
        return try {
            val stored = JSONArray(s)
            var migrated = false
            var nextId = 1
            val usedIds = HashSet<Int>()
            val alarms = (0 until stored.length()).map { index ->
                val o = stored.getJSONObject(index)
                val oldId = o.optLong("id", 0L)
                var id = oldId.takeIf { it in 1..Int.MAX_VALUE.toLong() }?.toInt() ?: 0
                if (id == 0 || !usedIds.add(id)) {
                    while (nextId in usedIds) nextId++
                    id = nextId++
                    usedIds.add(id)
                    migrated = true
                }

                val oldSoft = o.opt("soft") as? Number
                val oldMelody = o.has("melody") || o.has("melodyUri")
                val legacyPair = legacyMelody(o.optInt("melody", 0), o.optString("melodyUri"))
                if (oldSoft != null || oldMelody) migrated = true
                Alarm(
                    id = id,
                    h = o.optInt("h", 7),
                    m = o.optInt("m", 0),
                    on = o.optBoolean("on", true),
                    days = o.optInt("days", 127),
                    label = o.optString("label"),
                    soft = if (oldSoft != null || oldMelody) legacyPair.first else o.optString("soft", "soft_dawn"),
                    sound = if (oldSoft != null || oldMelody) legacyPair.second else o.optString("sound", "alarm_bells"),
                    softMinutes = oldSoft?.toInt()?.coerceIn(0, 60)
                        ?: o.optInt("softMinutes", -1).takeIf { it >= 0 }
                )
            }.toMutableList()
            if (migrated) save(c, alarms)
            alarms
        } catch (e: Exception) { mutableListOf() }
    }

    fun save(c: Context, l: List<Alarm>) {
        val a = JSONArray()
        l.forEach { a.put(JSONObject().put("id", it.id).put("h", it.h).put("m", it.m).put("on", it.on).put("days", it.days)
            .put("label", it.label).put("soft", it.soft).put("sound", it.sound).put("softMinutes", it.softMinutes)) }
        p(c).edit().putString("alarms", a.toString()).apply()
    }

    fun update(c: Context, a: Alarm) { val l = load(c); val i = l.indexOfFirst { it.id == a.id }; if (i >= 0) { l[i] = a; save(c, l) } }
    fun nextId(l: List<Alarm>) = (l.maxOfOrNull { it.id } ?: 0) + 1

    private fun legacyMelody(index: Int, uri: String): Pair<String, String> {
        if (uri.isNotBlank()) return "uri:$uri" to "uri:$uri"
        return when (index) {
            1 -> "bells_soft" to "bells_main"
            2 -> "piano_soft" to "piano_main"
            3 -> "birds_soft" to "birds_main"
            4 -> "beat_soft" to "beat_main"
            else -> "soft" to "alarm"
        }
    }
}

object Sounds {
    val soft = listOf("soft_dawn" to "Рассвет", "soft_ocean" to "Океан", "soft_musicbox" to "Музыкальная шкатулка",
        "soft_forest" to "Лес", "soft_piano" to "Пианино", "soft" to "Рассвет (классика)",
        "bells_soft" to "Колокольчики (классика)", "piano_soft" to "Пианино (классика)",
        "birds_soft" to "Птицы", "beat_soft" to "Бодрый бит")
    val alarm = listOf("alarm_bells" to "Колокольчики", "alarm_pulse" to "Пульс", "alarm_lighthouse" to "Маяк", "alarm_synth" to "Космос",
        "alarm" to "Рассвет (классика)", "bells_main" to "Колокольчики (классика)", "piano_main" to "Пианино (классика)",
        "birds_main" to "Птицы", "beat_main" to "Бодрый бит")

    fun title(k: String) = (soft + alarm).firstOrNull { it.first == k }?.second ?: "Свой файл"

    /** key: имя ресурса или «uri:...» для файла с телефона. Возвращает уже играющий зацикленный плеер. */
    fun player(c: Context, key: String, v: Float, usage: Int = AudioAttributes.USAGE_ALARM): MediaPlayer? {
        val mp = MediaPlayer()
        return try {
            mp.setAudioAttributes(AudioAttributes.Builder().setUsage(usage).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            if (key.startsWith("uri:")) mp.setDataSource(c, Uri.parse(key.substring(4)))
            else c.resources.openRawResourceFd(c.resources.getIdentifier(key, "raw", c.packageName)).use {
                mp.setDataSource(it.fileDescriptor, it.startOffset, it.length)
            }
            mp.isLooping = true; mp.setVolume(v, v); mp.prepare(); mp.start(); mp
        } catch (e: Exception) {
            mp.release(); if (key != "alarm_bells") player(c, "alarm_bells", v, usage) else null
        }
    }
}

object Sched {
    /** Ближайшее срабатывание сигнала строго после `after` или -1. */
    fun next(a: Alarm, after: Long): Long {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, a.h); set(Calendar.MINUTE, a.m); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        repeat(8) {
            val d = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7 // Пн=0
            if (cal.timeInMillis > after && (a.days == 0 || ((a.days shr d) and 1) == 1)) return cal.timeInMillis
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return -1
    }

    fun next(c: Context): Pair<Alarm, Long>? {
        if (!Store.master(c)) return null
        val now = System.currentTimeMillis()
        return Store.load(c).asSequence()
            .filter { it.on }
            .map { it to next(it, now) }
            .filter { it.second > 0 }
            .minByOrNull { it.second }
    }

    private fun pi(c: Context, a: Alarm, main: Long = 0L) = PendingIntent.getBroadcast(
        c, a.id, Intent(c, AlarmReceiver::class.java).setAction("RING").putExtra("id", a.id).putExtra("main", main),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    fun cancel(c: Context, a: Alarm) = c.getSystemService(AlarmManager::class.java).cancel(pi(c, a))

    /** Ставит один будильник. Срабатывает в начале «мягкой» фазы. Возвращает время сигнала или -1. */
    fun set(c: Context, a: Alarm, after: Long = System.currentTimeMillis()): Long {
        val main = if (a.on && Store.master(c)) next(a, after) else -1
        if (main < 0) { cancel(c, a); return -1 }
        val soft = a.softMinutes ?: c.getSharedPreferences("a", 0).getInt("soft", 10)
        val trigger = maxOf(main - soft * 60000L, System.currentTimeMillis() + 1500)
        val show = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        c.getSystemService(AlarmManager::class.java).setAlarmClock(AlarmManager.AlarmClockInfo(trigger, show), pi(c, a, main))
        return main
    }

    fun setAll(c: Context) = Store.load(c).forEach { set(c, it) }
    fun update(c: Context) = setAll(c)
}

object Phrases {
    val DEFAULT = listOf(
        "{n}, у тебя вообще есть планы сегодня подняться? Город сам себя не спасёт.",
        "{n}, подъём. Каждая минута в кровати отбирается у твоих целей.",
        "Ноги на пол. Прямо сейчас. Не через минуту.",
        "Ну ты и лох, конечно. Встать не можешь.",
        "Сайтама каждый день делает сто отжиманий. А ты не можешь сесть на кровати.",
        "Тебя победила подушка, {n}. Подушка. Серьёзно?",
        "Встань, умойся холодной водой, и дальше будет легче. Обещаю.",
        "Твои цели на сегодня сами себя не выполнят. Вставай.",
        "{n}, я могу так до вечера. А ты?",
        "Хватит. Вставай. Сейчас же."
    )
    fun get(i: Int, n: String) = (if (i < DEFAULT.size) DEFAULT[i] else DEFAULT[DEFAULT.size - 4 + (i - DEFAULT.size) % 4]).replace("{n}", n)
}

object Quotes {
    fun random(c: Context): Pair<String, String> {
        val l = c.assets.open("quotes.txt").bufferedReader().readLines().filter { "|" in it }
        val p = c.getSharedPreferences("a", 0)
        var i: Int
        do { i = Random.nextInt(l.size) } while (l.size > 1 && i == p.getInt("lastq", -1))
        p.edit().putInt("lastq", i).apply()
        val (t, a) = l[i].split("|", limit = 2)
        return t.trim() to a.trim()
    }
}

object Loc {
    /** Кэширует последнюю известную позицию (вызывается, пока приложение открыто). */
    @android.annotation.SuppressLint("MissingPermission")
    fun cache(c: Context) {
        if (c.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) != 0) return
        val lm = c.getSystemService(LocationManager::class.java)
        val l = lm.getProviders(true).mapNotNull { try { lm.getLastKnownLocation(it) } catch (e: Exception) { null } }
            .maxByOrNull { it.time } ?: return
        c.getSharedPreferences("a", 0).edit().putFloat("lat", l.latitude.toFloat()).putFloat("lon", l.longitude.toFloat()).apply()
    }
}

object Weather {
    private fun desc(c: Int) = when (c) {
        0 -> "ясно"; 1, 2, 3 -> "облачно"; 45, 48 -> "туман"; in 51..67 -> "дождь"
        in 71..77 -> "снег"; in 80..82 -> "ливень"; in 85..86 -> "снегопад"; in 95..99 -> "гроза"; else -> ""
    }

    fun fetch(p: SharedPreferences): String {
        if (!p.contains("lat")) return "Погоду определить не удалось: открой приложение и разреши геолокацию."
        return try {
            val u = "https://api.open-meteo.com/v1/forecast?latitude=${p.getFloat("lat", 0f)}&longitude=${p.getFloat("lon", 0f)}" +
                "&current=temperature_2m,weather_code&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max&timezone=auto&forecast_days=1"
            val con = URL(u).openConnection().apply { connectTimeout = 8000; readTimeout = 8000 }
            val j = JSONObject(con.getInputStream().bufferedReader().readText())
            val cur = j.getJSONObject("current"); val d = j.getJSONObject("daily")
            val now = Math.round(cur.getDouble("temperature_2m"))
            val mx = Math.round(d.getJSONArray("temperature_2m_max").getDouble(0))
            val mn = Math.round(d.getJSONArray("temperature_2m_min").getDouble(0))
            val pr = d.getJSONArray("precipitation_probability_max").optInt(0)
            "Сейчас за окном $now по Цельсию, ${desc(cur.getInt("weather_code"))}. Днём до $mx, ночью до $mn. Вероятность осадков $pr процентов."
        } catch (e: Exception) { "" }
    }
}
