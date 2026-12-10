package com.umid.alarm

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.widget.*

/** Свои фразы-подколы и их запись голосом: если запись есть, будильник играет её вместо синтезатора. */
class NagsActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var a: LegacyAlarm
    private lateinit var phrases: EditText
    private lateinit var rows: LinearLayout
    private var rec: MediaRecorder? = null
    private var recIdx = -1
    private var player: MediaPlayer? = null
    private var wantRec = -1

    private val defaultText get() = Phrases.DEFAULT.joinToString("\n")

    private fun lines(): List<String> = phrases.text.toString().lines().map { it.trim() }.filter { it.isNotEmpty() }

    private fun persist() {
        val t = lines().joinToString("\n")
        a.nags = if (t == defaultText) "" else t // пусто = стандартные
        val cur = LegacyStore.get(this, a.id) ?: return
        cur.nags = a.nags
        LegacyStore.upsert(this, cur)
    }

    @Suppress("DEPRECATION")
    private fun newRecorder(): MediaRecorder = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else MediaRecorder()

    private fun stopPlay() {
        try { player?.release() } catch (e: Exception) { }
        player = null
    }

    private fun startRec(k: Int) {
        stopPlay(); stopRec()
        try {
            LegacyStore.recDir(this).mkdirs()
            val r = newRecorder()
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioEncodingBitRate(96000)
            r.setAudioSamplingRate(44100)
            r.setOutputFile(LegacyStore.recFile(this, a.id, k).path)
            r.prepare()
            r.start()
            rec = r; recIdx = k
        } catch (e: Exception) {
            try { rec?.release() } catch (x: Exception) { }
            rec = null; recIdx = -1
            Toast.makeText(this, "Не удалось начать запись", Toast.LENGTH_SHORT).show()
        }
        buildRows()
    }

    private fun stopRec() {
        val r = rec ?: return
        val k = recIdx
        try { r.stop() } catch (e: Exception) { LegacyStore.recFile(this, a.id, k).delete() } // слишком короткая запись
        try { r.release() } catch (e: Exception) { }
        rec = null; recIdx = -1
        buildRows()
    }

    private fun playRec(k: Int) {
        stopPlay()
        val f = LegacyStore.recFile(this, a.id, k)
        if (!f.exists()) return
        try {
            val m = MediaPlayer()
            m.setDataSource(f.path)
            m.setOnCompletionListener { stopPlay() }
            m.prepare()
            m.start()
            player = m
        } catch (e: Exception) {
            Toast.makeText(this, "Не удалось проиграть", Toast.LENGTH_SHORT).show()
        }
    }

    private fun toggleRec(k: Int) {
        if (recIdx == k) { stopRec(); return }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            wantRec = k
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 5)
            return
        }
        startRec(k)
    }

    private fun buildRows() {
        rows.removeAllViews()
        val name = LegacyStore.name(this)
        val l = lines()
        if (l.isEmpty()) {
            rows.addView(ui.tv("Добавь хотя бы одну фразу выше.", 14f, 160))
            return
        }
        l.forEachIndexed { k, text ->
            val has = LegacyStore.recFile(this, a.id, k).exists()
            val title = ui.tv("${k + 1}. " + text.replace("{n}", name), 14f, 220)
            val status = ui.tv(if (recIdx == k) "● идёт запись…" else if (has) "✓ записано твоим голосом" else "читает синтезатор", 12f, 150)
            val bar = LinearLayout(this)
            bar.orientation = LinearLayout.HORIZONTAL
            bar.addView(ui.chip(if (recIdx == k) "■ Стоп" else "● Запись", recIdx == k, true) { toggleRec(k) })
            if (has) {
                bar.addView(ui.chip("▶ Слушать", false, true) { playRec(k) })
                bar.addView(ui.chip("✕", false, true) { LegacyStore.recFile(this, a.id, k).delete(); buildRows() })
            }
            val box = LinearLayout(this)
            box.orientation = LinearLayout.VERTICAL
            box.setPadding(0, ui.dp(12), 0, ui.dp(4))
            box.addView(title); box.addView(status); box.addView(bar)
            rows.addView(box)
        }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        ui = Ui(this)
        val found = LegacyStore.get(this, intent.getLongExtra("id", -1L))
        if (found == null) { finish(); return }
        a = found
        phrases = ui.et(if (a.nags.isBlank()) defaultText else a.nags, multi = true)
        phrases.minLines = 8
        rows = LinearLayout(this)
        rows.orientation = LinearLayout.VERTICAL

        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(ui.dp(20), ui.dp(48), ui.dp(20), ui.dp(40))
        col.addView(ui.tv("ПОДКОЛЫ", 13f, 130, true))
        col.addView(ui.thin("Фразы и голос", 32f))
        col.addView(ui.card(
            ui.tv("Текст фраз", 16f, 255),
            ui.tv("Одна фраза — одна строка. {n} заменится на твоё имя. Чем дольше лежишь, тем ближе к последним фразам.", 13f, 150),
            phrases,
            ui.btn("Обновить список для записи", true) { buildRows() },
            ui.btn("Вернуть стандартные фразы", false) { phrases.setText(defaultText); buildRows() }))
        col.addView(ui.card(
            ui.tv("Запиши своим голосом", 16f, 255),
            ui.tv("Нажми «Запись», наговори фразу, нажми «Стоп». Запись привязана к номеру строки: если поменяешь порядок, перезапиши. Без записи фразу прочитает синтезатор.", 13f, 150),
            rows))
        setContentView(ui.root(col))
        buildRows()
    }

    override fun onRequestPermissionsResult(r: Int, perms: Array<out String>, g: IntArray) {
        super.onRequestPermissionsResult(r, perms, g)
        if (r == 5 && g.isNotEmpty() && g[0] == PackageManager.PERMISSION_GRANTED && wantRec >= 0) startRec(wantRec)
        else if (r == 5) Toast.makeText(this, "Без доступа к микрофону запись невозможна", Toast.LENGTH_LONG).show()
        wantRec = -1
    }

    override fun onPause() {
        stopRec(); stopPlay()
        if (::a.isInitialized && ::phrases.isInitialized) persist()
        super.onPause()
    }

    override fun onDestroy() {
        if (::ui.isInitialized) ui.stop()
        super.onDestroy()
    }
}
