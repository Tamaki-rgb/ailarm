package com.umid.alarm

import android.app.Activity
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*

/** Общая база экранов: стеклянные элементы + нормальное поведение клавиатуры. */
open class GlassActivity : Activity() {
    private var rootView: View? = null

    fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    fun box(a: Int, r: Int, stroke: Int = 0x33FFFFFF) =
        GradientDrawable().apply { setColor(a); cornerRadius = dp(r).toFloat(); setStroke(dp(1), stroke) }

    fun tv(s: String, size: Float = 15f, a: Int = 200) =
        TextView(this).apply { text = s; textSize = size; setTextColor(Color.argb(a, 255, 255, 255)) }

    fun lbl(s: String) = tv(s, 13f, 150).apply { setPadding(0, dp(14), 0, dp(6)) }

    /** Однострочное поле: Enter («Готово») сохраняет и убирает клавиатуру; потеря фокуса тоже сохраняет. */
    fun field(v: String, hint: String = "", num: Boolean = false, onDone: (String) -> Unit = {}) = EditText(this).apply {
        setText(v); this.hint = hint; setHintTextColor(Color.argb(90, 255, 255, 255)); setTextColor(Color.WHITE)
        background = box(0x14FFFFFF, 14); setPadding(dp(14), dp(12), dp(14), dp(12))
        inputType = if (num) InputType.TYPE_CLASS_NUMBER else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        setSingleLine(true); imeOptions = EditorInfo.IME_ACTION_DONE
        setOnEditorActionListener { _, a, _ ->
            if (a == EditorInfo.IME_ACTION_DONE) { onDone(text.toString()); dismissKb(); true } else false
        }
        setOnFocusChangeListener { _, f -> if (!f) onDone(text.toString()) }
    }

    /** style: 0 — стекло, 1 — акцент, 2 — опасное действие (красный) */
    fun btn(s: String, style: Int = 0, f: () -> Unit) = Button(this).apply {
        text = s; isAllCaps = false
        when (style) {
            1 -> { setTextColor(Color.parseColor("#06222B")); background = box(Color.parseColor("#2DD4BF"), 16, 0) }
            2 -> { setTextColor(Color.parseColor("#FF6B81")); background = box(0x33FF4D6D, 16, 0x66FF4D6D) }
            else -> { setTextColor(Color.WHITE); background = box(0x1AFFFFFF, 16) }
        }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
        setOnClickListener { f() }
    }

    fun card(vararg v: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(16), dp(18), dp(18)); background = box(0x1AFFFFFF, 24)
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) }
        v.forEach { addView(it) }
    }

    /** Строка «− значение +» вместо ввода цифр с клавиатуры. */
    fun stepper(v: Int, min: Int, max: Int, unit: String, onChange: (Int) -> Unit): View {
        var cur = v
        val t = tv("$cur $unit", 18f, 255).apply { gravity = Gravity.CENTER; layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
        fun round(s: String, d: Int) = btn(s) { cur = (cur + d).coerceIn(min, max); t.text = "$cur $unit"; onChange(cur) }
            .apply { layoutParams = LinearLayout.LayoutParams(dp(60), dp(48)) }
        return LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(round("−", -1)); addView(t); addView(round("+", 1))
        }
    }

    private fun blob(c: String, g: Int, tx: Int, ty: Int) = View(this).apply {
        background = GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT; gradientRadius = dp(180).toFloat()
            colors = intArrayOf(Color.parseColor("#88$c"), Color.parseColor("#00$c"))
        }
        layoutParams = FrameLayout.LayoutParams(dp(360), dp(360), g)
        translationX = dp(tx).toFloat(); translationY = dp(ty).toFloat()
    }

    /** Оборачивает содержимое в фон-градиент со «стеклянными» пятнами и прокрутку. */
    fun page(content: View): View {
        val r = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#0B1020"), Color.parseColor("#1A1245"), Color.parseColor("#0A2F38")))
            isFocusableInTouchMode = true
            addView(blob("4F46E5", Gravity.TOP or Gravity.END, 100, -60))
            addView(blob("14B8A6", Gravity.BOTTOM or Gravity.START, -100, 80))
            addView(ScrollView(this@GlassActivity).apply { addView(content) })
        }
        rootView = r
        return r
    }

    fun dismissKb() {
        rootView?.requestFocus()
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(window.decorView.windowToken, 0)
    }

    /** Тап мимо поля ввода убирает клавиатуру. */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.action == MotionEvent.ACTION_DOWN) {
            val f = currentFocus
            if (f is EditText) {
                val r = Rect(); f.getGlobalVisibleRect(r)
                if (!r.contains(ev.rawX.toInt(), ev.rawY.toInt())) dismissKb()
            }
        }
        return super.dispatchTouchEvent(ev)
    }
}
