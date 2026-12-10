package com.umid.alarm

import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.widget.*
import java.util.Calendar

class MainActivity : GlassActivity() {
    private lateinit var p: SharedPreferences
    private lateinit var nextTime: TextView
    private lateinit var nextSub: TextView
    private lateinit var alarmsBox: LinearLayout
    private lateinit var list: LinearLayout
    private lateinit var gf: EditText
    private val goals = ArrayList<String>()

    private fun thin(s: String, size: Float, a: Int) = tv(s, size, a).apply { typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL) }
    private fun edit(id: Int) = startActivity(Intent(this, AlarmEditActivity::class.java).putExtra("id", id))

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        p = getSharedPreferences("a", 0)
        goals.addAll(p.getString("goals", "")!!.lines().map { it.trim() }.filter { it.isNotEmpty() })

        nextTime = thin("", 72f, 255).apply { gravity = Gravity.CENTER }
        nextSub = tv("", 14f, 150).apply { gravity = Gravity.CENTER }
        alarmsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val head = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(tv("Подъём", 16f, 170).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f) })
            addView(TextView(this@MainActivity).apply {
                text = "⚙"; textSize = 22f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
                background = box(0x1AFFFFFF, 22); layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
                setOnClickListener { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) }
            })
        }

        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        gf = field("", "Новая цель") { addGoal(it) }
        val addRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(gf, LinearLayout.LayoutParams(0, -2, 1f))
            addView(btn("+", 1) { addGoal(gf.text.toString()); dismissKb() }
                .apply { layoutParams = LinearLayout.LayoutParams(dp(52), dp(48)).apply { leftMargin = dp(8) } })
        }

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(56), dp(20), dp(40)) }
        col.addView(head); col.addView(nextTime); col.addView(nextSub)
        col.addView(alarmsBox)
        col.addView(btn("＋ Добавить будильник", 1) { edit(-1) }.apply { layoutParams = LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(14) } })
        col.addView(card(tv("Цели на день", 17f, 255).apply { setPadding(0, 0, 0, dp(10)) }, list, addRow))
        setContentView(page(col))

        renderGoals()
        requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS, android.Manifest.permission.ACCESS_COARSE_LOCATION), 1)
    }

    private fun renderAlarms() {
        val all = Store.load(this).sortedBy { it.h * 60 + it.m }
        alarmsBox.removeAllViews()
        if (all.isEmpty()) alarmsBox.addView(card(tv("Будильников пока нет", 16f, 220), tv("Нажми «Добавить будильник» ниже.", 13f, 130)))
        all.forEach { a ->
            val sw = Switch(this).apply { isChecked = a.on }
            sw.setOnCheckedChangeListener { _, c ->
                a.on = c; Store.update(this, a); val t = Sched.set(this, a); refreshNext()
                val left = t - System.currentTimeMillis()
                Toast.makeText(this, if (t < 0) "Будильник выключен" else "Сигнал через ${left / 3600000} ч ${left / 60000 % 60} мин", Toast.LENGTH_SHORT).show()
                renderAlarms()
            }
            val info = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                addView(thin("%02d:%02d".format(a.h, a.m), 40f, if (a.on) 255 else 110))
                addView(tv(listOf(a.label, daysText(a.days)).filter { it.isNotBlank() }.joinToString(" · "), 13f, if (a.on) 170 else 100))
                addView(tv("♪ " + Sounds.title(a.soft) + " → " + Sounds.title(a.sound), 12f, 100))
            }
            val c = card(LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; addView(info); addView(sw) })
            c.setOnClickListener { edit(a.id) }
            alarmsBox.addView(c)
        }
    }

    private fun refreshNext() {
        val now = System.currentTimeMillis()
        val n = Store.load(this).filter { it.on }.map { Sched.next(it, now) }.filter { it > 0 }.minOrNull()
        if (n == null) { nextTime.text = "—:—"; nextSub.text = "Нет активных будильников"; return }
        val c = Calendar.getInstance().apply { timeInMillis = n }
        nextTime.text = "%02d:%02d".format(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
        val left = n - now
        nextSub.text = "Ближайший сработает через ${left / 3600000} ч ${left / 60000 % 60} мин"
    }

    private fun addGoal(s: String) {
        val g = s.trim(); if (g.isEmpty()) return
        goals.add(g); gf.setText(""); saveGoals(); renderGoals()
    }

    private fun saveGoals() { p.edit().putString("goals", goals.joinToString("\n")).apply() }

    private fun renderGoals() {
        list.removeAllViews()
        if (goals.isEmpty()) list.addView(tv("Пока пусто. Добавь цель, утром я её озвучу.", 14f, 130).apply { setPadding(0, dp(2), 0, dp(10)) })
        goals.forEachIndexed { i, g ->
            val del = TextView(this).apply {
                text = "✕"; textSize = 15f; setTextColor(Color.parseColor("#FF6B81")); gravity = Gravity.CENTER
                background = box(0x33FF4D6D, 12, 0x66FF4D6D); layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
                setOnClickListener { goals.removeAt(i); saveGoals(); renderGoals() }
            }
            list.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL; background = box(0x12FFFFFF, 14); setPadding(dp(14), dp(6), dp(6), dp(6))
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
                addView(tv(g, 16f, 235).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }); addView(del)
            })
        }
    }

    override fun onResume() { super.onResume(); Loc.cache(this); renderAlarms(); refreshNext() }
    override fun onRequestPermissionsResult(r: Int, p: Array<out String>, g: IntArray) { super.onRequestPermissionsResult(r, p, g); Loc.cache(this) }
}
