package com.umid.alarm

import android.app.Activity
import android.app.NotificationManager
import android.app.TimePickerDialog
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.*

class MainActivity : Activity() {
    private lateinit var p: SharedPreferences
    private lateinit var timeTv: TextView
    private lateinit var sw: Switch
    private lateinit var name: EditText
    private lateinit var soft: EditText
    private lateinit var esc: EditText
    private lateinit var goals: EditText
    private lateinit var warn: LinearLayout
    private lateinit var stopCard: LinearLayout
    private var ui = false
    private var hh = 7
    private var mm = 0

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun box(a: Int, r: Int, stroke: Int = 0x33FFFFFF) =
        GradientDrawable().apply { setColor(a); cornerRadius = dp(r).toFloat(); setStroke(dp(1), stroke) }
    private fun tv(s: String, size: Float = 15f, a: Int = 200) =
        TextView(this).apply { text = s; textSize = size; setTextColor(Color.argb(a, 255, 255, 255)) }
    private fun lbl(s: String) = tv(s, 13f, 150).apply { setPadding(0, dp(12), 0, dp(4)) }
    private fun et(v: String, num: Boolean = false, multi: Boolean = false) = EditText(this).apply {
        setText(v); setTextColor(Color.WHITE); background = box(0x14FFFFFF, 12); setPadding(dp(14), dp(10), dp(14), dp(10))
        if (num) inputType = InputType.TYPE_CLASS_NUMBER
        if (multi) { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE; minLines = 4; gravity = Gravity.TOP
            hint = "Одна цель — одна строка"; setHintTextColor(Color.argb(90, 255, 255, 255)) }
    }
    private fun btn(s: String, accent: Boolean, f: () -> Unit) = Button(this).apply {
        text = s; isAllCaps = false; setTextColor(if (accent) Color.parseColor("#06222B") else Color.WHITE)
        background = if (accent) box(Color.parseColor("#2DD4BF"), 16, 0) else box(0x1AFFFFFF, 16)
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
        setOnClickListener { f() }
    }
    private fun card(vararg v: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(16), dp(18), dp(16)); background = box(0x1AFFFFFF, 24)
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) }
        v.forEach { addView(it) }
    }
    private fun blob(c: String, g: Int, tx: Int, ty: Int) = View(this).apply {
        background = GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT; gradientRadius = dp(180).toFloat()
            colors = intArrayOf(Color.parseColor("#88$c"), Color.parseColor("#00$c"))
        }
        layoutParams = FrameLayout.LayoutParams(dp(360), dp(360), g); translationX = dp(tx).toFloat(); translationY = dp(ty).toFloat()
    }
    private fun showTime() { timeTv.text = "%02d:%02d".format(hh, mm) }
    private fun go(i: Intent) {
        try { startActivity(i) } catch (e: Exception) { Toast.makeText(this, "Не удалось открыть настройки", Toast.LENGTH_SHORT).show() }
    }

    /** Сохраняет все поля и перепоставляет будильник. Вызывается кнопкой, при смене времени/переключателя и при уходе с экрана. */
    private fun save(toast: Boolean) {
        if (!ui) return
        val s = (soft.text.toString().toIntOrNull() ?: 10).coerceIn(0, 60)
        val e = (esc.text.toString().toIntOrNull() ?: 2).coerceIn(1, 30)
        p.edit().putInt("h", hh).putInt("m", mm).putBoolean("on", sw.isChecked)
            .putString("name", name.text.toString().trim().ifBlank { "Умид" }.take(30))
            .putInt("soft", s).putInt("esc", e)
            .putString("goals", goals.text.toString()).apply()
        val t = try { Sched.set(this) } catch (ex: Exception) { -2L }
        if (!toast) return
        soft.setText(s.toString()); esc.setText(e.toString())
        val left = t - System.currentTimeMillis()
        val msg = when {
            t == -2L -> "Не удалось поставить будильник"
            t < 0 -> "Будильник выключен"
            else -> "Сигнал через ${left / 3600000} ч ${left / 60000 % 60} мин"
        }
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }

    /** Предупреждения о выключенных уведомлениях и кнопка остановки, если будильник играет. */
    private fun refresh() {
        val nm = getSystemService(NotificationManager::class.java)
        warn.removeAllViews()
        if (!nm.areNotificationsEnabled()) {
            warn.addView(btn("⚠ Уведомления выключены: экран будильника не появится. Нажми, чтобы разрешить", false) {
                go(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
            })
        }
        if (Build.VERSION.SDK_INT >= 34 && !nm.canUseFullScreenIntent()) {
            warn.addView(btn("⚠ Разреши полноэкранные уведомления, иначе экран будильника не покажется на заблокированном телефоне", false) {
                go(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName")))
            })
        }
        warn.visibility = if (warn.childCount > 0) View.VISIBLE else View.GONE
        stopCard.visibility = if (AlarmService.active) View.VISIBLE else View.GONE
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        p = getSharedPreferences("a", 0); hh = p.getInt("h", 7); mm = p.getInt("m", 0)
        timeTv = tv("", 76f, 255).apply {
            typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL); gravity = Gravity.CENTER
            setOnClickListener { TimePickerDialog(this@MainActivity, { _, a, c -> hh = a; mm = c; showTime(); save(false) }, hh, mm, true).show() }
        }
        showTime()
        sw = Switch(this).apply { text = "Будильник включён"; setTextColor(Color.WHITE); isChecked = p.getBoolean("on", true) }
        sw.setOnCheckedChangeListener { _, _ -> save(false) }
        name = et(p.getString("name", "Умид")!!)
        soft = et(p.getInt("soft", 10).toString(), num = true)
        esc = et(p.getInt("esc", 2).toString(), num = true)
        goals = et(p.getString("goals", "")!!, multi = true)
        warn = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        stopCard = card(
            tv("Будильник сейчас звучит", 16f, 255),
            btn("Остановить", true) {
                startService(Intent(this, AlarmService::class.java).setAction("DISMISS"))
                stopCard.visibility = View.GONE
            })
        stopCard.visibility = View.GONE

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(64), dp(20), dp(40)) }
        col.addView(tv("Подъём", 14f, 140)); col.addView(timeTv)
        col.addView(warn)
        col.addView(stopCard)
        col.addView(card(sw))
        col.addView(card(tv("Цели на день", 16f, 255), goals))
        col.addView(card(tv("Настройки", 16f, 255),
            lbl("Как к тебе обращаться"), name,
            lbl("Мягкая мелодия за сколько минут до сигнала (0–60)"), soft,
            lbl("Подколы каждые N минут после сигнала (1–30)"), esc))
        col.addView(card(
            btn("Сохранить", true) { save(true) },
            btn("Выбрать голос озвучки", false) {
                try { startActivity(Intent("com.android.settings.TTS_SETTINGS")) } catch (e: Exception) { go(Intent(Settings.ACTION_SETTINGS)) }
            },
            btn("Не ограничивать батарею (Xiaomi, Samsung, Huawei)", false) {
                go(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            },
            btn("Тест (мелодия 20 секунд, потом сигнал)", false) {
                startForegroundService(Intent(this, AlarmService::class.java).putExtra("main", System.currentTimeMillis() + 20000))
                timeTv.postDelayed({ refresh() }, 1500)
            }))

        val root = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#0B1020"), Color.parseColor("#1A1245"), Color.parseColor("#0A2F38")))
            addView(blob("4F46E5", Gravity.TOP or Gravity.END, 100, -60))
            addView(blob("14B8A6", Gravity.BOTTOM or Gravity.START, -100, 80))
            addView(ScrollView(this@MainActivity).apply { addView(col) })
        }
        setContentView(root)
        ui = true
        if (b == null) {
            val need = ArrayList<String>()
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                need.add(android.Manifest.permission.POST_NOTIFICATIONS)
            if (checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED)
                need.add(android.Manifest.permission.ACCESS_COARSE_LOCATION)
            if (need.isNotEmpty()) requestPermissions(need.toTypedArray(), 1)
        }
        // будильник ставится сразу при первом запуске, не дожидаясь кнопки «Сохранить»
        save(false)
    }

    override fun onResume() { super.onResume(); Loc.cache(this); refresh() }
    override fun onPause() { save(false); super.onPause() }
    override fun onRequestPermissionsResult(r: Int, perms: Array<out String>, g: IntArray) {
        super.onRequestPermissionsResult(r, perms, g); Loc.cache(this); refresh()
    }
}
