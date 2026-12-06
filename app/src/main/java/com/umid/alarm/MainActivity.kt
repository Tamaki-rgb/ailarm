package com.umid.alarm

import android.app.TimePickerDialog
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.widget.*

class MainActivity : GlassActivity() {
    private lateinit var p: SharedPreferences
    private lateinit var timeTv: TextView
    private lateinit var sub: TextView
    private lateinit var sw: Switch
    private lateinit var list: LinearLayout
    private lateinit var gf: EditText
    private val goals = ArrayList<String>()
    private var hh = 7
    private var mm = 0

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        p = getSharedPreferences("a", 0); hh = p.getInt("h", 7); mm = p.getInt("m", 0)
        goals.addAll(p.getString("goals", "")!!.lines().map { it.trim() }.filter { it.isNotEmpty() })

        timeTv = tv("", 80f, 255).apply {
            typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL); gravity = Gravity.CENTER
            setOnClickListener {
                TimePickerDialog(this@MainActivity, { _, a, c ->
                    hh = a; mm = c
                    val was = sw.isChecked
                    sw.isChecked = true          // выбрал время — значит, будильник нужен
                    if (was) persist()           // (если переключился сам — сработает слушатель)
                }, hh, mm, true).show()
            }
        }
        sub = tv("", 14f, 150).apply { gravity = Gravity.CENTER }
        sw = Switch(this).apply { text = "Будильник включён"; setTextColor(Color.WHITE); isChecked = p.getBoolean("on", false) }
        sw.setOnCheckedChangeListener { _, _ -> persist() }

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
        col.addView(head); col.addView(timeTv); col.addView(sub)
        col.addView(card(sw))
        col.addView(card(tv("Цели на день", 17f, 255).apply { setPadding(0, 0, 0, dp(10)) }, list, addRow))
        setContentView(page(col))

        render(); refresh()
        requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS, android.Manifest.permission.ACCESS_COARSE_LOCATION), 1)
    }

    private fun persist() {
        p.edit().putInt("h", hh).putInt("m", mm).putBoolean("on", sw.isChecked).apply()
        val t = LegacySched.set(this); refresh()
        val left = t - System.currentTimeMillis()
        Toast.makeText(this, if (t < 0) "Будильник выключен" else "Сигнал через ${left / 3600000} ч ${left / 60000 % 60} мин", Toast.LENGTH_SHORT).show()
    }

    private fun refresh() {
        timeTv.text = "%02d:%02d".format(hh, mm)
        val s = p.getInt("soft", 10); val st = (hh * 60 + mm - s + 1440) % 1440
        sub.text = if (!sw.isChecked) "Выключен" else if (s == 0) "Сигнал в %02d:%02d".format(hh, mm)
        else "Мелодия с %02d:%02d · сигнал в %02d:%02d".format(st / 60, st % 60, hh, mm)
    }

    private fun addGoal(s: String) {
        val g = s.trim(); if (g.isEmpty()) return
        goals.add(g); gf.setText(""); saveGoals(); render()
    }

    private fun saveGoals() { p.edit().putString("goals", goals.joinToString("\n")).apply() }

    private fun render() {
        list.removeAllViews()
        if (goals.isEmpty()) list.addView(tv("Пока пусто. Добавь цель, утром я её озвучу.", 14f, 130).apply { setPadding(0, dp(2), 0, dp(10)) })
        goals.forEachIndexed { i, g ->
            val del = TextView(this).apply {
                text = "✕"; textSize = 15f; setTextColor(Color.parseColor("#FF6B81")); gravity = Gravity.CENTER
                background = box(0x33FF4D6D, 12, 0x66FF4D6D); layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
                setOnClickListener { goals.removeAt(i); saveGoals(); render() }
            }
            list.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL; background = box(0x12FFFFFF, 14); setPadding(dp(14), dp(6), dp(6), dp(6))
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
                addView(tv(g, 16f, 235).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }); addView(del)
            })
        }
    }

    override fun onResume() { super.onResume(); Loc.cache(this); if (::sub.isInitialized) refresh() }
    override fun onRequestPermissionsResult(r: Int, p: Array<out String>, g: IntArray) { super.onRequestPermissionsResult(r, p, g); Loc.cache(this) }
}
