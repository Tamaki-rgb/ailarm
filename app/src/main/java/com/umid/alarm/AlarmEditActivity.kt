package com.umid.alarm

import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.*

class AlarmEditActivity : GlassActivity() {
    private lateinit var a: Alarm
    private var isNew = false
    private lateinit var timeTv: TextView
    private lateinit var daysRow: LinearLayout
    private lateinit var daysHint: TextView
    private lateinit var softBox: LinearLayout
    private lateinit var soundBox: LinearLayout
    private lateinit var labelF: EditText
    private var pv: MediaPlayer? = null
    private val h = Handler(Looper.getMainLooper())

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val found = Store.load(this).find { it.id == intent.getIntExtra("id", -1) }
        isNew = found == null
        a = found ?: Alarm(0)

        val head = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(this@AlarmEditActivity).apply {
                text = "‹"; textSize = 28f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
                background = box(0x1AFFFFFF, 22); layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)); setOnClickListener { finish() }
            })
            addView(tv(if (isNew) "Новый будильник" else "Будильник", 24f, 255).apply { setPadding(dp(14), 0, 0, 0) })
        }

        timeTv = tv("", 80f, 255).apply {
            typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL); gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(4))
            setOnClickListener { TimePickerDialog(this@AlarmEditActivity, { _, hh, mm -> a.h = hh; a.m = mm; showTime() }, a.h, a.m, true).show() }
        }
        showTime()
        val tap = tv("Нажми на время, чтобы изменить", 12f, 110).apply { gravity = Gravity.CENTER }

        daysRow = LinearLayout(this)
        daysHint = tv("", 13f, 150).apply { setPadding(0, dp(8), 0, 0) }
        drawDays()
        labelF = field(a.label, "Например: Работа") { a.label = it.trim() }
        softBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        soundBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        drawAll()

        val actions = mutableListOf<android.view.View>(
            btn("Сохранить", 1) { save() },
            btn("Проверить (мелодия 20 сек, затем сигнал)") {
                startForegroundService(Intent(this, AlarmService::class.java).putExtra("main", System.currentTimeMillis() + 20000)
                    .putExtra("soft", a.soft).putExtra("sound", a.sound).putExtra("test", true))
            })
        if (!isNew) actions.add(btn("Удалить будильник", 2) { confirmDelete() })

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(56), dp(20), dp(40)) }
        col.addView(head); col.addView(timeTv); col.addView(tap)
        col.addView(card(tv("Повтор", 16f, 255), daysRow, daysHint))
        col.addView(card(tv("Название", 16f, 255), labelF))
        col.addView(card(tv("Мягкая мелодия (перед сигналом)", 16f, 255), softBox))
        col.addView(card(tv("Сигнал", 16f, 255), soundBox))
        col.addView(card(*actions.toTypedArray()))
        setContentView(page(col))
    }

    private fun showTime() { timeTv.text = "%02d:%02d".format(a.h, a.m) }

    private fun drawDays() {
        daysRow.removeAllViews()
        listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс").forEachIndexed { i, n ->
            val on = ((a.days shr i) and 1) == 1
            daysRow.addView(TextView(this).apply {
                text = n; gravity = Gravity.CENTER; textSize = 13f
                setTextColor(if (on) Color.parseColor("#06222B") else Color.WHITE)
                background = if (on) box(Color.parseColor("#2DD4BF"), 12, 0) else box(0x14FFFFFF, 12)
                layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply { setMargins(dp(2), dp(8), dp(2), 0) }
                setOnClickListener { a.days = a.days xor (1 shl i); drawDays() }
            })
        }
        daysHint.text = daysText(a.days)
    }

    private fun drawAll() {
        drawBox(softBox, Sounds.soft, { a.soft }, { a.soft = it }, 1)
        drawBox(soundBox, Sounds.alarm, { a.sound }, { a.sound = it }, 2)
    }

    private fun drawBox(host: LinearLayout, items: List<Pair<String, String>>, get: () -> String, set: (String) -> Unit, req: Int) {
        host.removeAllViews()
        val cur = get()
        val all = if (cur.startsWith("uri:")) items + (cur to "Свой файл") else items
        all.forEach { (k, t) ->
            val sel = k == cur
            val play = TextView(this).apply {
                text = "▶"; textSize = 14f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
                background = box(0x1AFFFFFF, 12); layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)); setOnClickListener { preview(k) }
            }
            host.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), dp(6), dp(6), dp(6))
                background = if (sel) box(0x332DD4BF, 14, Color.parseColor("#AA2DD4BF")) else box(0x12FFFFFF, 14)
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
                addView(tv(t, 16f, if (sel) 255 else 210).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }); addView(play)
                setOnClickListener { set(k); drawAll() }
            })
        }
        host.addView(btn("＋ Свой файл с телефона") {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("audio/*").addCategory(Intent.CATEGORY_OPENABLE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION), req)
        })
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(rq: Int, rs: Int, d: Intent?) {
        super.onActivityResult(rq, rs, d)
        val u = d?.data ?: return
        if (rs != RESULT_OK) return
        try { contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (e: Exception) {}
        if (rq == 1) a.soft = "uri:$u" else a.sound = "uri:$u"
        drawAll()
    }

    private fun preview(k: String) {
        h.removeCallbacksAndMessages(null); pv?.release()
        pv = Sounds.player(this, k, 0.6f, AudioAttributes.USAGE_MEDIA) // слышно на громкости медиа
        h.postDelayed({ pv?.release(); pv = null }, 10000)
    }

    private fun save() {
        a.label = labelF.text.toString().trim(); a.on = true
        val l = Store.load(this)
        if (isNew) { a.id = Store.nextId(l); l.add(a) } else { val i = l.indexOfFirst { it.id == a.id }; if (i >= 0) l[i] = a else l.add(a) }
        Store.save(this, l)
        val t = Sched.set(this, a); val left = t - System.currentTimeMillis()
        Toast.makeText(this, "Сигнал через ${left / 3600000} ч ${left / 60000 % 60} мин", Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun confirmDelete() {
        AlertDialog.Builder(this).setTitle("Удалить будильник?")
            .setPositiveButton("Удалить") { _, _ ->
                Sched.cancel(this, a); Store.save(this, Store.load(this).filter { it.id != a.id }); finish()
            }.setNegativeButton("Отмена", null).show()
    }

    override fun onPause() { super.onPause(); h.removeCallbacksAndMessages(null); pv?.release(); pv = null }
}
