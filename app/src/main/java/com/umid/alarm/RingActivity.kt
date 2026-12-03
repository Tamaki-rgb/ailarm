package com.umid.alarm

import android.animation.ArgbEvaluator
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.*

/** Экран будильника: пока играет мягкая фаза, фон плавно «рассветает», затем — яркий сигнал. */
class RingActivity : Activity() {
    private val h = Handler(Looper.getMainLooper())
    private var registered = false
    private lateinit var ui: Ui
    private lateinit var root: FrameLayout
    private lateinit var sun: View
    private lateinit var phase: TextView
    private lateinit var snoozeBtn: Button
    private var pulse: ObjectAnimator? = null
    private val ev = ArgbEvaluator()

    // тёмная ночь -> тёплый рассвет
    private val from = intArrayOf(Color.parseColor("#0B1020"), Color.parseColor("#1A1245"), Color.parseColor("#0A2F38"))
    private val to = intArrayOf(Color.parseColor("#3B1C6B"), Color.parseColor("#C2410C"), Color.parseColor("#F59E0B"))

    // сервис сообщает, что будильник выключен (например, кнопкой в уведомлении) — экран закрываем
    private val fin = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) { finish() }
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!AlarmService.active) { finish(); return }
            val s = AlarmService.softAt
            val m = AlarmService.mainAt
            val f = if (AlarmService.ringing || m <= s) 1f
            else ((System.currentTimeMillis() - s).toFloat() / (m - s)).coerceIn(0f, 1f)
            val cols = IntArray(3) { k -> ev.evaluate(f, from[k], to[k]) as Int }
            root.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, cols)
            sun.scaleX = 0.55f + 0.65f * f; sun.scaleY = 0.55f + 0.65f * f
            phase.text = if (AlarmService.ringing) "Вставай" else "Мягкий подъём…"
            snoozeBtn.visibility = if (AlarmService.snoozeLeft > 0) View.VISIBLE else View.GONE
            snoozeBtn.text = "Отложить на ${AlarmService.snoozeMin} мин  ·  осталось ${AlarmService.snoozeLeft}"
            h.postDelayed(this, 1000)
        }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        // будильник уже не звучит (экран открыт из «Недавних» или по старому уведомлению)
        if (!AlarmService.active) { finish(); return }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val f = IntentFilter(AlarmService.ACTION_FINISH)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(fin, f, Context.RECEIVER_NOT_EXPORTED) else registerReceiver(fin, f)
        registered = true
        ui = Ui(this)

        sun = View(this)
        val g = GradientDrawable()
        g.gradientType = GradientDrawable.RADIAL_GRADIENT
        g.gradientRadius = ui.dp(120).toFloat()
        g.colors = intArrayOf(Color.parseColor("#FFFFE9B0"), Color.parseColor("#00FFB347"))
        sun.background = g
        sun.layoutParams = LinearLayout.LayoutParams(ui.dp(240), ui.dp(240))
        pulse = ObjectAnimator.ofFloat(sun, "alpha", 0.7f, 1f).apply {
            duration = 1500; repeatCount = ValueAnimator.INFINITE; repeatMode = ValueAnimator.REVERSE; start()
        }

        val clock = TextClock(this)
        clock.format24Hour = "HH:mm"; clock.format12Hour = "HH:mm"; clock.textSize = 84f
        clock.setTextColor(Color.WHITE); clock.gravity = Gravity.CENTER
        clock.typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)

        val lab = ui.tv(AlarmService.label, 20f, 230)
        lab.gravity = Gravity.CENTER
        phase = ui.tv("", 18f, 200)
        phase.gravity = Gravity.CENTER

        snoozeBtn = ui.btn("", false) {
            startService(Intent(this, AlarmService::class.java).setAction("SNOOZE"))
            finish()
        }
        val stopBtn = ui.btn("Я встал", true) {
            startService(Intent(this, AlarmService::class.java).setAction("DISMISS"))
            finish()
        }
        stopBtn.textSize = 19f
        stopBtn.layoutParams = LinearLayout.LayoutParams(-1, ui.dp(68)).apply { topMargin = ui.dp(10) }

        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER_HORIZONTAL
        col.setPadding(ui.dp(24), ui.dp(48), ui.dp(24), ui.dp(32))
        col.addView(sun)
        col.addView(clock, LinearLayout.LayoutParams(-1, -2))
        col.addView(lab, LinearLayout.LayoutParams(-1, -2))
        col.addView(phase, LinearLayout.LayoutParams(-1, -2))
        col.addView(Space(this), LinearLayout.LayoutParams(0, 0, 1f))
        col.addView(snoozeBtn)
        col.addView(stopBtn)

        root = FrameLayout(this)
        root.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, from)
        root.addView(col, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        h.post(tick)
    }

    override fun onDestroy() {
        h.removeCallbacksAndMessages(null)
        pulse?.cancel()
        if (registered) { try { unregisterReceiver(fin) } catch (e: Exception) { } }
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {} // назад не выйти — только кнопки
}
