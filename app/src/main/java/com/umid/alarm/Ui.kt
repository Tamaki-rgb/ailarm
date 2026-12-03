package com.umid.alarm

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.*

/** Общий «неоновое стекло» набор виджетов для всех экранов. Один экземпляр на экран; в onDestroy вызвать stop(). */
class Ui(private val c: Context) {
    private val d = c.resources.displayMetrics.density
    private val anims = ArrayList<ObjectAnimator>()

    companion object {
        val TEAL = Color.parseColor("#2DD4BF")
        val DARK = Color.parseColor("#06222B")
        val BG = intArrayOf(Color.parseColor("#0B1020"), Color.parseColor("#1A1245"), Color.parseColor("#0A2F38"))
    }

    fun dp(v: Int): Int = (v * d).toInt()

    fun box(fill: Int, r: Int, stroke: Int = 0x33FFFFFF): GradientDrawable {
        val g = GradientDrawable()
        g.setColor(fill); g.cornerRadius = dp(r).toFloat(); g.setStroke(dp(1), stroke)
        return g
    }

    fun tv(s: String, size: Float = 15f, a: Int = 220, bold: Boolean = false): TextView {
        val t = TextView(c)
        t.text = s; t.textSize = size; t.setTextColor(Color.argb(a, 255, 255, 255))
        if (bold) t.typeface = Typeface.DEFAULT_BOLD
        return t
    }

    fun thin(s: String, size: Float): TextView {
        val t = tv(s, size, 255)
        t.typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
        return t
    }

    fun lbl(s: String): TextView {
        val t = tv(s, 13f, 150)
        t.setPadding(0, dp(14), 0, dp(4))
        return t
    }

    /** Лёгкое «вдавливание» при нажатии. */
    fun press(v: View) {
        v.setOnTouchListener { x, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> x.animate().scaleX(0.96f).scaleY(0.96f).setDuration(90).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> x.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
            }
            false
        }
    }

    fun btn(s: String, accent: Boolean = false, f: () -> Unit): Button {
        val b = Button(c)
        b.text = s; b.isAllCaps = false; b.textSize = 15f; b.stateListAnimator = null
        b.setTextColor(if (accent) DARK else Color.WHITE)
        b.background = if (accent) box(TEAL, 18, 0) else box(0x1AFFFFFF, 18)
        b.minimumHeight = dp(52)
        val lp = LinearLayout.LayoutParams(-1, -2)
        lp.topMargin = dp(10)
        b.layoutParams = lp
        b.setOnClickListener { f() }
        press(b)
        return b
    }

    fun card(vararg v: View): LinearLayout {
        val l = LinearLayout(c)
        l.orientation = LinearLayout.VERTICAL
        l.setPadding(dp(18), dp(16), dp(18), dp(16))
        l.background = box(0x1AFFFFFF, 24)
        val lp = LinearLayout.LayoutParams(-1, -2)
        lp.topMargin = dp(14)
        l.layoutParams = lp
        for (x in v) l.addView(x)
        return l
    }

    fun et(v: String, hint: String = "", num: Boolean = false, multi: Boolean = false): EditText {
        val e = EditText(c)
        e.setText(v); e.setTextColor(Color.WHITE); e.background = box(0x14FFFFFF, 12)
        e.setPadding(dp(14), dp(10), dp(14), dp(10))
        if (hint.isNotEmpty()) { e.hint = hint; e.setHintTextColor(Color.argb(90, 255, 255, 255)) }
        if (num) e.inputType = InputType.TYPE_CLASS_NUMBER
        if (multi) {
            e.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            e.minLines = 4; e.gravity = Gravity.TOP
        }
        return e
    }

    /** Переключаемая «таблетка». weight=true — равные доли ширины строки. */
    fun chip(s: String, on: Boolean, weight: Boolean = false, f: () -> Unit): TextView {
        val t = TextView(c)
        t.text = s; t.gravity = Gravity.CENTER; t.textSize = if (weight) 13f else 14f
        t.setPadding(dp(if (weight) 2 else 14), dp(10), dp(if (weight) 2 else 14), dp(10))
        val lp = if (weight) LinearLayout.LayoutParams(0, -2, 1f) else LinearLayout.LayoutParams(-2, -2)
        lp.rightMargin = dp(5)
        t.layoutParams = lp
        style(t, on)
        t.setOnClickListener { f() }
        press(t)
        return t
    }

    fun style(t: TextView, on: Boolean) {
        t.setTextColor(if (on) DARK else Color.WHITE)
        t.background = if (on) box(TEAL, 14, 0) else box(0x14FFFFFF, 14)
    }

    fun sw(s: String): Switch {
        val w = Switch(c)
        w.text = s; w.setTextColor(Color.WHITE)
        val st = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        w.thumbTintList = ColorStateList(st, intArrayOf(TEAL, Color.parseColor("#9CA3AF")))
        w.trackTintList = ColorStateList(st, intArrayOf(Color.argb(110, 45, 212, 191), Color.argb(80, 255, 255, 255)))
        return w
    }

    fun animateIn(v: View, i: Int) {
        v.alpha = 0f; v.translationY = dp(24).toFloat()
        v.animate().alpha(1f).translationY(0f).setStartDelay(i * 60L).setDuration(380).start()
    }

    private fun blob(color: String, g: Int, tx: Int, ty: Int): View {
        val v = View(c)
        val bg = GradientDrawable()
        bg.gradientType = GradientDrawable.RADIAL_GRADIENT
        bg.gradientRadius = dp(180).toFloat()
        bg.colors = intArrayOf(Color.parseColor("#88$color"), Color.parseColor("#00$color"))
        v.background = bg
        v.layoutParams = FrameLayout.LayoutParams(dp(360), dp(360), g)
        v.translationX = dp(tx).toFloat(); v.translationY = dp(ty).toFloat()
        val a = ObjectAnimator.ofFloat(v, "translationX", dp(tx).toFloat(), dp(tx + 50).toFloat())
        a.duration = 9000; a.repeatCount = ValueAnimator.INFINITE; a.repeatMode = ValueAnimator.REVERSE
        a.start(); anims.add(a)
        val b = ObjectAnimator.ofFloat(v, "translationY", dp(ty).toFloat(), dp(ty - 40).toFloat())
        b.duration = 12000; b.repeatCount = ValueAnimator.INFINITE; b.repeatMode = ValueAnimator.REVERSE
        b.start(); anims.add(b)
        return v
    }

    /** Фон-градиент с плавающими цветными пятнами; content кладётся в ScrollView. */
    fun root(content: View): FrameLayout {
        val r = FrameLayout(c)
        r.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, BG)
        r.addView(blob("4F46E5", Gravity.TOP or Gravity.END, 100, -60))
        r.addView(blob("14B8A6", Gravity.BOTTOM or Gravity.START, -100, 80))
        r.addView(blob("EC4899", Gravity.CENTER_VERTICAL or Gravity.END, 170, 0))
        val sv = ScrollView(c)
        sv.addView(content)
        r.addView(sv)
        return r
    }

    fun stop() { for (a in anims) a.cancel(); anims.clear() }
}
