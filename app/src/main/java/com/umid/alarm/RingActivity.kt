package com.umid.alarm

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.*

class RingActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val d = resources.displayMetrics.density
        val clock = TextClock(this).apply {
            format24Hour = "HH:mm"; format12Hour = "HH:mm"; textSize = 84f; setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL); gravity = Gravity.CENTER
        }
        val sub = TextView(this).apply { text = "Вставай"; textSize = 20f; gravity = Gravity.CENTER; setTextColor(Color.argb(190, 255, 255, 255)) }
        val btn = Button(this).apply {
            text = "Я встал"; isAllCaps = false; textSize = 18f; setTextColor(Color.parseColor("#06222B"))
            background = GradientDrawable().apply { setColor(Color.parseColor("#2DD4BF")); cornerRadius = 20 * d }
            setOnClickListener { startService(Intent(this@RingActivity, AlarmService::class.java).setAction("DISMISS")); finish() }
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding((24 * d).toInt(), (32 * d).toInt(), (24 * d).toInt(), (24 * d).toInt())
            background = GradientDrawable().apply { setColor(0x1AFFFFFF); cornerRadius = 28 * d; setStroke(d.toInt(), 0x33FFFFFF) }
            addView(clock); addView(sub)
            addView(btn, LinearLayout.LayoutParams(-1, (64 * d).toInt()).apply { topMargin = (32 * d).toInt() })
        }
        setContentView(FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#0B1020"), Color.parseColor("#1A1245"), Color.parseColor("#0A2F38")))
            setPadding((24 * d).toInt(), 0, (24 * d).toInt(), 0)
            addView(card, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        })
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {} // назад не выйти — только кнопка
}
