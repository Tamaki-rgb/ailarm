package com.umid.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.location.LocationManager
import org.json.JSONObject
import java.net.URL
import java.util.Calendar
import kotlin.random.Random

object Sched {
    /**
     * Ставит будильник на ближайшее время после `after`. Срабатывает в начале «мягкой» фазы.
     * Возвращает время основного сигнала или -1, если будильник выключен.
     * Сигнал, который уже сработал (doneMain), повторно не ставится — иначе открытие приложения
     * после подъёма снова запускало бы будильник.
     */
    fun set(c: Context, after: Long = System.currentTimeMillis()): Long {
        val p = c.getSharedPreferences("a", 0)
        val am = c.getSystemService(AlarmManager::class.java)
        val base = Intent(c, AlarmReceiver::class.java).setAction("RING")
        if (!p.getBoolean("on", true)) {
            PendingIntent.getBroadcast(c, 1, base, PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
                ?.let { am.cancel(it); it.cancel() }
            return -1
        }
        val now = System.currentTimeMillis()
        var a = after
        val done = p.getLong("doneMain", 0L)
        if (done > 0 && done <= now + 3 * 3600_000L) a = maxOf(a, done)
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, p.getInt("h", 7).coerceIn(0, 23)); set(Calendar.MINUTE, p.getInt("m", 0).coerceIn(0, 59))
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            while (timeInMillis <= a) add(Calendar.DAY_OF_YEAR, 1)
        }
        val main = cal.timeInMillis
        val trigger = maxOf(main - p.getInt("soft", 10).coerceIn(0, 60) * 60000L, now + 1500)
        val fl = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val pi = PendingIntent.getBroadcast(c, 1, base.putExtra("main", main), fl)
        val show = PendingIntent.getActivity(c, 2, Intent(c, MainActivity::class.java), fl)
        am.setAlarmClock(AlarmManager.AlarmClockInfo(trigger, show), pi)
        return main
    }
}

object Phrases {
    private val L = listOf(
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
    fun get(i: Int, n: String) = (if (i < L.size) L[i] else L[L.size - 4 + (i - L.size) % 4]).replace("{n}", n)
}

object Quotes {
    /** Пара (цитата, автор). Никогда не бросает исключений: при проблемах с файлом вернёт пустые строки. */
    fun random(c: Context): Pair<String, String> {
        try {
            val l = c.assets.open("quotes.txt").bufferedReader().use { it.readLines() }.filter { "|" in it }
            if (l.isEmpty()) return "" to ""
            val p = c.getSharedPreferences("a", 0)
            var i: Int
            do { i = Random.nextInt(l.size) } while (l.size > 1 && i == p.getInt("lastq", -1))
            p.edit().putInt("lastq", i).apply()
            val (t, a) = l[i].split("|", limit = 2)
            return t.trim() to a.trim()
        } catch (e: Exception) {
            return "" to ""
        }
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
            val u = "https://api.open-meteo.com/v1/forecast?latitude=${"%.4f".format(java.util.Locale.US, p.getFloat("lat", 0f))}&longitude=${"%.4f".format(java.util.Locale.US, p.getFloat("lon", 0f))}" +
                "&current=temperature_2m,weather_code&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max&timezone=auto&forecast_days=1"
            val con = URL(u).openConnection().apply { connectTimeout = 8000; readTimeout = 8000 }
            val j = JSONObject(con.getInputStream().bufferedReader().use { it.readText() })
            val cur = j.getJSONObject("current"); val d = j.getJSONObject("daily")
            val now = Math.round(cur.getDouble("temperature_2m"))
            val mx = Math.round(d.getJSONArray("temperature_2m_max").getDouble(0))
            val mn = Math.round(d.getJSONArray("temperature_2m_min").getDouble(0))
            val pr = d.getJSONArray("precipitation_probability_max").optInt(0)
            "Сейчас за окном $now по Цельсию, ${desc(cur.getInt("weather_code"))}. Днём до $mx, ночью до $mn. Вероятность осадков $pr процентов."
        } catch (e: Exception) { "" }
    }
}
