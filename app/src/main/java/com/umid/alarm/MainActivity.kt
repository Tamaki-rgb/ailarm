package com.umid.alarm

import android.app.Activity
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var heroBig: TextView
    private lateinit var heroSub: TextView
    private lateinit var master: Switch
    private lateinit var warn: LinearLayout
    private lateinit var stopCard: LinearLayout
    private lateinit var listBox: LinearLayout
    private lateinit var name: EditText
    private val h = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() { hero(); h.postDelayed(this, 15000) }
    }

    private fun go(i: Intent) {
        try { startActivity(i) } catch (e: Exception) { Toast.makeText(this, "Не удалось открыть настройки", Toast.LENGTH_SHORT).show() }
    }

    /** Крупный блок: сколько осталось до ближайшего будильника. */
    private fun hero() {
        val n = Sched.next(this)
        if (n == null) {
            val on = Store.master(this)
            heroBig.text = if (on) "Будильников нет" else "Всё выключено"
            heroSub.text = if (on) "Нажми «Новый будильник» ниже" else "Включи переключатель «Все будильники»"
            return
        }
        val a = n.first
        val main = n.second
        val left = main - System.currentTimeMillis()
        val d = left / 86400000
        val hr = left / 3600000 % 24
        val mi = left / 60000 % 60
        heroBig.text = when {
            d > 0 -> "Через $d д $hr ч"
            hr > 0 -> "Через $hr ч $mi мин"
            mi > 0 -> "Через $mi мин"
            else -> "Меньше минуты"
        }
        val day = SimpleDateFormat("EEEE", Locale("ru")).format(Date(main))
        heroSub.text = day + ", " + a.time() + (if (a.label.isBlank()) "" else " · " + a.label)
    }

    private fun alarmCard(a: Alarm): LinearLayout {
        val sw = ui.sw("")
        sw.isChecked = a.on
        val time = ui.thin(a.time(), 46f)
        val sub = ui.tv(if (a.label.isBlank()) a.daysText() else a.label + " · " + a.daysText(), 14f, 170)
        val days = LinearLayout(this)
        days.orientation = LinearLayout.HORIZONTAL
        days.setPadding(0, ui.dp(6), 0, 0)
        if (a.days != 0) {
            for (i in 0..6) {
                val on = ((a.days shr i) and 1) == 1
                val t = ui.tv(Store.DAYS[i], 12f, if (on) 255 else 70, on)
                if (on) t.setTextColor(Ui.TEAL)
                t.setPadding(0, 0, ui.dp(9), 0)
                days.addView(t)
            }
        }
        val left = LinearLayout(this)
        left.orientation = LinearLayout.VERTICAL
        left.addView(time); left.addView(sub); left.addView(days)
        left.layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.addView(left); row.addView(sw)
        val card = ui.card(row)
        card.alpha = if (a.on) 1f else 0.55f
        card.setOnClickListener { startActivity(Intent(this, EditActivity::class.java).putExtra("id", a.id)) }
        ui.press(card)
        sw.setOnCheckedChangeListener { _, v ->
            a.on = v
            Store.upsert(this, a)
            Sched.update(this)
            card.animate().alpha(if (v) 1f else 0.55f).setDuration(200).start()
            hero()
        }
        return card
    }

    private fun render() {
        listBox.removeAllViews()
        val l = Store.load(this).sortedWith(compareBy<Alarm>({ it.h }, { it.m }))
        if (l.isEmpty()) listBox.addView(ui.card(ui.tv("Пока нет ни одного будильника.", 15f, 200)))
        l.forEachIndexed { i, a ->
            val v = alarmCard(a)
            listBox.addView(v)
            ui.animateIn(v, i)
        }
    }

    /** Предупреждения о выключенных уведомлениях и кнопка остановки, если будильник играет. */
    private fun refresh() {
        val nm = getSystemService(NotificationManager::class.java)
        warn.removeAllViews()
        if (!nm.areNotificationsEnabled()) {
            warn.addView(ui.btn("⚠ Уведомления выключены: экран будильника не появится. Нажми, чтобы разрешить", false) {
                go(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
            })
        }
        if (Build.VERSION.SDK_INT >= 34 && !nm.canUseFullScreenIntent()) {
            warn.addView(ui.btn("⚠ Разреши полноэкранные уведомления, иначе экран будильника не покажется на заблокированном телефоне", false) {
                go(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName")))
            })
        }
        warn.visibility = if (warn.childCount > 0) View.VISIBLE else View.GONE
        stopCard.visibility = if (AlarmService.active) View.VISIBLE else View.GONE
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        ui = Ui(this)
        heroBig = ui.thin("", 36f)
        heroSub = ui.tv("", 15f, 180)
        master = ui.sw("Все будильники")
        master.isChecked = Store.master(this)
        master.setOnCheckedChangeListener { _, v ->
            Store.setMaster(this, v)
            Sched.update(this)
            hero()
        }
        warn = LinearLayout(this)
        warn.orientation = LinearLayout.VERTICAL
        warn.visibility = View.GONE
        stopCard = ui.card(
            ui.tv("Будильник сейчас звучит", 16f, 255),
            ui.btn("Остановить", true) {
                startService(Intent(this, AlarmService::class.java).setAction("DISMISS"))
                stopCard.visibility = View.GONE
            })
        stopCard.visibility = View.GONE
        listBox = LinearLayout(this)
        listBox.orientation = LinearLayout.VERTICAL
        name = ui.et(Store.name(this))

        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(ui.dp(20), ui.dp(56), ui.dp(20), ui.dp(40))
        col.addView(ui.tv("ПОДЪЁМ", 13f, 130, true))
        col.addView(heroBig)
        col.addView(heroSub)
        col.addView(warn)
        col.addView(stopCard)
        col.addView(ui.card(master))
        col.addView(listBox)
        col.addView(ui.btn("＋ Новый будильник", true) { startActivity(Intent(this, EditActivity::class.java)) })
        col.addView(ui.card(
            ui.tv("Общие настройки", 16f, 255),
            ui.lbl("Как к тебе обращаться"), name,
            ui.btn("Выбрать голос озвучки", false) {
                try { startActivity(Intent("com.android.settings.TTS_SETTINGS")) } catch (e: Exception) { go(Intent(Settings.ACTION_SETTINGS)) }
            },
            ui.btn("Не ограничивать батарею (Xiaomi, Samsung, Huawei)", false) {
                go(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }))
        setContentView(ui.root(col))

        if (b == null) {
            val need = ArrayList<String>()
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                need.add(android.Manifest.permission.POST_NOTIFICATIONS)
            if (checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED)
                need.add(android.Manifest.permission.ACCESS_COARSE_LOCATION)
            if (need.isNotEmpty()) requestPermissions(need.toTypedArray(), 1)
        }
        try { Sched.update(this) } catch (e: Exception) { }
    }

    override fun onResume() {
        super.onResume()
        Loc.cache(this)
        if (master.isChecked != Store.master(this)) master.isChecked = Store.master(this)
        render()
        refresh()
        h.post(tick)
    }

    override fun onPause() {
        h.removeCallbacks(tick)
        Store.prefs(this).edit().putString("name", name.text.toString().trim().ifBlank { "Умид" }.take(30)).apply()
        super.onPause()
    }

    override fun onDestroy() {
        ui.stop()
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(r: Int, perms: Array<out String>, g: IntArray) {
        super.onRequestPermissionsResult(r, perms, g)
        Loc.cache(this)
        refresh()
    }
}
