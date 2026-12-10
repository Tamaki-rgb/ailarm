package com.umid.alarm

import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.Gravity
import android.widget.*

class EditActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var a: LegacyAlarm
    private var save = false // новый будильник сохраняется только после «Сохранить» (или Тест / Подколы)
    private lateinit var timeTv: TextView
    private lateinit var label: EditText
    private lateinit var goals: EditText
    private lateinit var soft: EditText
    private lateinit var esc: EditText
    private lateinit var snzMin: EditText
    private lateinit var snzMax: EditText
    private lateinit var fileTv: TextView
    private val dayChips = ArrayList<TextView>()
    private val melodyRows = ArrayList<TextView>()
    private var preview: MediaPlayer? = null

    private fun num(e: EditText, def: Int, lo: Int, hi: Int): Int = (e.text.toString().toIntOrNull() ?: def).coerceIn(lo, hi)

    private fun collect() {
        a.label = label.text.toString().trim().take(40)
        a.goals = goals.text.toString()
        a.soft = num(soft, 10, 0, 60)
        a.esc = num(esc, 2, 1, 30)
        a.snoozeMin = num(snzMin, 5, 1, 30)
        a.snoozeMax = num(snzMax, 2, 0, 10)
    }

    private fun persist() {
        collect()
        LegacyStore.upsert(this, a)
        LegacySched.update(this)
    }

    private fun styleDays() {
        for (i in 0..6) ui.style(dayChips[i], ((a.days shr i) and 1) == 1)
    }

    private fun styleMelody() {
        for (i in melodyRows.indices) ui.style(melodyRows[i], a.melody == i)
    }

    private fun fileText(): String =
        if (a.melodyUri.isBlank()) "Файл не выбран" else "Файл: " + a.melodyName.ifBlank { "выбран" }

    private fun stopPreview() {
        try { preview?.release() } catch (e: Exception) { }
        preview = null
    }

    private fun playPreview(i: Int) {
        stopPreview()
        try {
            val m: MediaPlayer? = when {
                i in LegacyStore.TRACKS.indices -> MediaPlayer.create(this, LegacyStore.TRACKS[i].main)
                i == LegacyStore.FILE && a.melodyUri.isNotBlank() -> {
                    val x = MediaPlayer()
                    x.setDataSource(this, Uri.parse(a.melodyUri)); x.prepare(); x
                }
                else -> null
            }
            if (m == null) { Toast.makeText(this, "Нечего проигрывать", Toast.LENGTH_SHORT).show(); return }
            m.setOnCompletionListener { stopPreview() }
            m.start()
            preview = m
            // ограничим прослушивание, чтобы не играло вечно
            timeTv.postDelayed({ if (preview === m) stopPreview() }, 12000)
        } catch (e: Exception) {
            Toast.makeText(this, "Не удалось проиграть", Toast.LENGTH_SHORT).show()
        }
    }

    private fun pickFile() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
        i.addCategory(Intent.CATEGORY_OPENABLE)
        i.type = "audio/*"
        try { startActivityForResult(i, 11) } catch (e: Exception) {
            Toast.makeText(this, "Не нашёл приложение для выбора файлов", Toast.LENGTH_SHORT).show()
        }
    }

    private fun queryName(u: Uri): String = try {
        contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: "Файл"
    } catch (e: Exception) { "Файл" }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (req != 11 || res != RESULT_OK) return
        val u = data?.data ?: return
        try { contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (e: Exception) { }
        a.melodyUri = u.toString()
        a.melodyName = queryName(u)
        a.melody = LegacyStore.FILE
        styleMelody()
        fileTv.text = fileText()
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        ui = Ui(this)
        val existing = LegacyStore.get(this, intent.getLongExtra("id", -1L))
        a = existing ?: LegacyAlarm()
        save = existing != null

        timeTv = ui.thin(a.time(), 76f)
        timeTv.gravity = Gravity.CENTER
        timeTv.setOnClickListener {
            TimePickerDialog(this, { _, hh, mm -> a.h = hh; a.m = mm; timeTv.text = a.time() }, a.h, a.m, true).show()
        }
        label = ui.et(a.label, "Название (необязательно), например: Работа")

        // дни недели
        val dayRow = LinearLayout(this)
        dayRow.orientation = LinearLayout.HORIZONTAL
        for (i in 0..6) {
            val t = ui.chip(LegacyStore.DAYS[i], false, true) { }
            t.setOnClickListener { a.days = a.days xor (1 shl i); styleDays() }
            dayChips.add(t); dayRow.addView(t)
        }
        styleDays()
        val presets = LinearLayout(this)
        presets.orientation = LinearLayout.HORIZONTAL
        presets.setPadding(0, ui.dp(8), 0, 0)
        presets.addView(ui.chip("Будни", false, true) { a.days = 31; styleDays() })
        presets.addView(ui.chip("Каждый день", false, true) { a.days = 127; styleDays() })
        presets.addView(ui.chip("Один раз", false, true) { a.days = 0; styleDays() })

        goals = ui.et(a.goals, "Одна цель — одна строка", multi = true)

        // мелодии: выбор + прослушивание
        val melodyBox = LinearLayout(this)
        melodyBox.orientation = LinearLayout.VERTICAL
        val titles = LegacyStore.TRACKS.map { it.title } + listOf("Системный рингтон", "Свой файл с телефона")
        for (i in titles.indices) {
            val name = ui.chip(titles[i], false, true) { }
            name.gravity = Gravity.CENTER_VERTICAL or Gravity.START
            name.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12))
            name.layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            name.setOnClickListener { a.melody = i; styleMelody() }
            melodyRows.add(name)
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            val rp = LinearLayout.LayoutParams(-1, -2)
            rp.topMargin = ui.dp(6)
            row.layoutParams = rp
            row.addView(name)
            if (i != LegacyStore.RINGTONE) {
                val play = ui.chip("▶", false, false) { playPreview(i) }
                play.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12))
                row.addView(play)
            }
            melodyBox.addView(row)
        }
        styleMelody()
        fileTv = ui.tv(fileText(), 13f, 160)
        fileTv.setPadding(0, ui.dp(8), 0, 0)

        soft = ui.et(a.soft.toString(), num = true)
        esc = ui.et(a.esc.toString(), num = true)
        snzMin = ui.et(a.snoozeMin.toString(), num = true)
        snzMax = ui.et(a.snoozeMax.toString(), num = true)

        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(ui.dp(20), ui.dp(48), ui.dp(20), ui.dp(40))
        col.addView(ui.tv(if (existing == null) "НОВЫЙ БУДИЛЬНИК" else "БУДИЛЬНИК", 13f, 130, true))
        col.addView(timeTv)
        col.addView(ui.card(ui.lbl("Название"), label, ui.lbl("Повтор"), dayRow, presets))
        col.addView(ui.card(ui.tv("Цели на день", 16f, 255), goals))
        col.addView(ui.card(
            ui.tv("Мелодия", 16f, 255), melodyBox, ui.btn("Выбрать файл с телефона", false) { pickFile() }, fileTv))
        col.addView(ui.card(
            ui.tv("Подъём и подколы", 16f, 255),
            ui.lbl("Мягкая мелодия за сколько минут до сигнала (0–60)"), soft,
            ui.lbl("Подколы каждые N минут после сигнала (1–30)"), esc,
            ui.lbl("Отложить на сколько минут (1–30)"), snzMin,
            ui.lbl("Сколько раз можно откладывать (0 — нельзя)"), snzMax,
            ui.btn("Свои фразы и голосовые записи", false) {
                persist(); save = true
                startActivity(Intent(this, NagsActivity::class.java).putExtra("id", a.id))
            }))
        col.addView(ui.btn("Сохранить", true) {
            persist(); save = true
            Toast.makeText(this, "Сохранено", Toast.LENGTH_SHORT).show()
            finish()
        })
        col.addView(ui.btn("Тест (мелодия 20 секунд, потом сигнал)", false) {
            persist(); save = true
            startForegroundService(Intent(this, AlarmService::class.java)
                .putExtra("id", a.id).putExtra("main", System.currentTimeMillis() + 20000))
            Toast.makeText(this, "Тест запущен: вернись на главный экран", Toast.LENGTH_SHORT).show()
        })
        if (existing != null) {
            col.addView(ui.btn("Удалить будильник", false) {
                AlertDialog.Builder(this).setMessage("Удалить этот будильник?")
                    .setPositiveButton("Удалить") { _, _ ->
                        save = false
                        LegacyStore.delete(this, a.id)
                        LegacySched.update(this)
                        finish()
                    }
                    .setNegativeButton("Отмена", null).show()
            })
        }
        setContentView(ui.root(col))
    }

    override fun onResume() {
        super.onResume()
        // фразы могли поменяться на экране «Свои фразы»
        LegacyStore.get(this, a.id)?.let { a.nags = it.nags }
    }

    override fun onPause() {
        stopPreview()
        if (save) persist()
        super.onPause()
    }

    override fun onDestroy() {
        ui.stop()
        super.onDestroy()
    }
}
