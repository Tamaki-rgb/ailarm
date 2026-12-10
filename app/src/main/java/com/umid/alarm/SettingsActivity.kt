package com.umid.alarm

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.*

class SettingsActivity : GlassActivity() {
    private fun open(i: Intent) { try { startActivity(i) } catch (e: Exception) { startActivity(Intent(Settings.ACTION_SETTINGS)) } }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = getSharedPreferences("a", 0)
        val pkg = Uri.parse("package:$packageName")

        val head = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(this@SettingsActivity).apply {
                text = "‹"; textSize = 28f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
                background = box(0x1AFFFFFF, 22); layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
                setOnClickListener { finish() }
            })
            addView(tv("Настройки", 24f, 255).apply { setPadding(dp(14), 0, 0, 0) })
        }

        val general = card(
            tv("Общие", 17f, 255),
            lbl("Как к тебе обращаться"),
            field(p.getString("name", "Умид")!!, "Имя") { p.edit().putString("name", it.trim().ifBlank { "Умид" }).apply() },
            lbl("Мягкая мелодия за сколько минут до сигнала (0 — без неё)"),
            stepper(p.getInt("soft", 10), 0, 30, "мин") { p.edit().putInt("soft", it).apply(); Sched.setAll(this) },
            lbl("Подколы голосом каждые"),
            stepper(p.getInt("esc", 2), 1, 10, "мин") { p.edit().putInt("esc", it).apply() }
        )

        val voice = card(
            tv("Озвучка", 17f, 255),
            tv("Голос берётся из настроек телефона. Выбери самый приятный и скачай его заранее.", 13f, 150).apply { setPadding(0, dp(6), 0, 0) },
            btn("Выбрать голос") { open(Intent("com.android.settings.TTS_SETTINGS")) },
            btn("Тест: мелодия 20 секунд, затем сигнал", 1) {
                startForegroundService(Intent(this, AlarmService::class.java).putExtra("main", System.currentTimeMillis() + 20000).putExtra("test", true))
            }
        )

        val rel = mutableListOf<View>(
            tv("Надёжность", 17f, 255),
            tv("Без этого телефон может усыпить приложение, и будильник не сработает.", 13f, 150).apply { setPadding(0, dp(6), 0, 0) },
            btn("Не ограничивать работу батареи") { open(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        )
        if (Build.VERSION.SDK_INT >= 34)
            rel.add(btn("Показ поверх экрана блокировки") { open(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkg)) })
        rel.add(btn("Все разрешения приложения") { open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)) })

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(56), dp(20), dp(40)) }
        col.addView(head); col.addView(general); col.addView(voice); col.addView(card(*rel.toTypedArray()))
        setContentView(page(col))
    }
}
