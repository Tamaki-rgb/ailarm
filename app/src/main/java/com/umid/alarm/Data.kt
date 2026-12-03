package com.umid.alarm

import android.content.Context
import android.content.SharedPreferences
import android.location.LocationManager
import org.json.JSONObject
import java.net.URL
import kotlin.random.Random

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

    /** Фразы будильника: свои (по строке) или стандартные. {n} в тексте заменяется на имя. */
    fun raw(a: Alarm): List<String> {
        val custom = a.nags.lines().map { it.trim() }.filter { it.isNotEmpty() }
        return if (custom.isEmpty()) DEFAULT else custom
    }

    /** Какую по счёту фразу брать на i-м подколе: сначала по порядку, потом крутим четыре последние. */
    fun slot(i: Int, n: Int): Int = when {
        n <= 0 -> 0
        i < n -> i
        n >= 4 -> n - 4 + (i - n) % 4
        else -> i % n
    }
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
