package com.umid.alarm

import android.app.*
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.*
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.text.SimpleDateFormat
import java.util.*
import kotlin.concurrent.thread

class AlarmService : Service() {
    companion object {
        const val ACTION_FINISH = "com.umid.alarm.FINISH"

        // Состояние для экрана будильника (процесс один, поэтому достаточно полей)
        @Volatile var active = false
        @Volatile var ringing = false
        @Volatile var softAt = 0L
        @Volatile var mainAt = 0L
        @Volatile var snoozeLeft = 0
        @Volatile var snoozeMin = 0
        @Volatile var label = ""
    }

    private val h = Handler(Looper.getMainLooper())
    private lateinit var p: SharedPreferences
    private lateinit var a: Alarm
    private var snz = 0
    private var mp: MediaPlayer? = null
    private var nagMp: MediaPlayer? = null
    private var rt: Ringtone? = null
    private var tts: TextToSpeech? = null
    private var ready = false
    private var ttsDead = false
    private val pending = ArrayList<Triple<String, String, Boolean>>()
    private var wl: PowerManager.WakeLock? = null
    private var focus: AudioFocusRequest? = null
    private var origVol = -1
    private var started = false
    private var dismissed = false
    private var finished = false
    private var softIsFile = false
    private var idx = 0
    @Volatile private var weather = ""

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        when (i?.action) {
            "DISMISS" -> { dismiss(); return START_NOT_STICKY }
            "SNOOZE" -> { snooze(); return START_NOT_STICKY }
        }
        if (started) return START_STICKY
        started = true
        active = true
        p = Store.prefs(this)
        // какой будильник звонит: из интента, а при перезапуске системой (интент == null) — из сохранённого
        val aid = i?.getLongExtra("id", -1L) ?: p.getLong("curId", -1L)
        a = Store.get(this, aid) ?: Alarm(id = aid)
        snz = i?.getIntExtra("snz", 0) ?: 0
        mainAt = i?.getLongExtra("main", 0L) ?: p.getLong("curMain", 0L)
        p.edit().putLong("curId", aid).putLong("curMain", mainAt).apply()
        snoozeLeft = (a.snoozeMax - snz).coerceAtLeast(0)
        snoozeMin = a.snoozeMin.coerceIn(1, 30)
        label = a.label

        val nm = getSystemService(NotificationManager::class.java)
        nm.deleteNotificationChannel("alarm") // старый канал со звуком
        nm.createNotificationChannel(NotificationChannel("alarm2", "Будильник", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, null); enableVibration(false) // звук даёт сам будильник, а не уведомление
        })
        val fl = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val pi = PendingIntent.getActivity(this, 3, Intent(this, RingActivity::class.java), fl)
        val stopPi = PendingIntent.getService(this, 4, Intent(this, AlarmService::class.java).setAction("DISMISS"), fl)
        val nb = Notification.Builder(this, "alarm2").setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Подъём").setContentText(if (a.label.isBlank()) "Пора вставать" else a.label)
            .setCategory(Notification.CATEGORY_ALARM).setOngoing(true).setContentIntent(pi).setFullScreenIntent(pi, true)
            .addAction(Notification.Action.Builder(
                Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel), "Я встал", stopPi).build())
        if (snoozeLeft > 0) {
            val snzPi = PendingIntent.getService(this, 5, Intent(this, AlarmService::class.java).setAction("SNOOZE"), fl)
            nb.addAction(Notification.Action.Builder(
                Icon.createWithResource(this, android.R.drawable.ic_media_pause), "Отложить на $snoozeMin мин", snzPi).build())
        }
        startForeground(7, nb.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        wl = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "umid:alarm")
            .apply { acquire(2 * 60 * 60 * 1000L) }
        initTts()
        thread { weather = Weather.fetch(p) }
        val now = System.currentTimeMillis()
        grabFocus()
        if (mainAt - now > 2000) startSoft(now) else startAlarm()
        return START_STICKY
    }

    // ---------- звук ----------
    private fun attrs(): AudioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()

    private fun volume(f: Float) {
        try {
            val am = getSystemService(AudioManager::class.java)
            if (origVol < 0) origVol = am.getStreamVolume(AudioManager.STREAM_ALARM) // чтобы вернуть как было
            am.setStreamVolume(AudioManager.STREAM_ALARM, (am.getStreamMaxVolume(AudioManager.STREAM_ALARM) * f).toInt().coerceAtLeast(1), 0)
        } catch (e: Exception) { }
    }

    private fun grabFocus() {
        try {
            val r = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(attrs()).build()
            getSystemService(AudioManager::class.java).requestAudioFocus(r)
            focus = r
        } catch (e: Exception) { }
    }

    private fun play(res: Int, v: Float): MediaPlayer? = try {
        MediaPlayer.create(this, res, attrs(), getSystemService(AudioManager::class.java).generateAudioSessionId())
            ?.apply { isLooping = true; setVolume(v, v); start() }
    } catch (e: Exception) { null }

    private fun playUri(u: Uri, v: Float): MediaPlayer? {
        val m = MediaPlayer()
        return try {
            m.setAudioAttributes(attrs())
            m.setDataSource(this, u)
            m.isLooping = true
            m.setVolume(v, v)
            m.prepare()
            m.start()
            m
        } catch (e: Exception) {
            try { m.release() } catch (x: Exception) { }
            null
        }
    }

    /** Запасной вариант, если мелодия не проигралась: системный рингтон будильника. */
    private fun playFallback() {
        try {
            rt = RingtoneManager.getRingtone(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM))?.apply {
                audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
                isLooping = true; play()
            }
        } catch (e: Exception) { }
    }

    private fun stopSound() {
        try { mp?.release() } catch (e: Exception) { }
        mp = null
        try { nagMp?.release() } catch (e: Exception) { }
        nagMp = null
        try { rt?.stop() } catch (e: Exception) { }
        rt = null
    }

    private fun fileUri(): Uri? = if (a.melody == Store.FILE && a.melodyUri.isNotBlank()) Uri.parse(a.melodyUri) else null
    private fun track(): Track = Store.TRACKS[if (a.melody in Store.TRACKS.indices) a.melody else 0]

    private val ramp = object : Runnable {
        override fun run() {
            val f = ((System.currentTimeMillis() - softAt).toFloat() / (mainAt - softAt).coerceAtLeast(1)).coerceIn(0f, 1f)
            val v = 0.03f + 0.67f * f * f // громкость растёт плавно, по параболе
            try { mp?.setVolume(v, v) } catch (e: Exception) { }
            if (!ringing) h.postDelayed(this, 3000)
        }
    }

    private fun startSoft(now: Long) {
        softAt = now; volume(0.6f)
        val u = fileUri()
        if (u != null) mp = playUri(u, 0.03f)
        softIsFile = mp != null
        if (mp == null) mp = play(track().soft, 0.03f)
        h.post(ramp)
        h.postDelayed({ startAlarm() }, mainAt - now)
    }

    private fun startAlarm() {
        ringing = true; h.removeCallbacks(ramp)
        volume(1f)
        if (softIsFile && mp != null) {
            try { mp?.setVolume(1f, 1f) } catch (e: Exception) { } // свой файл продолжает играть, но уже громко
        } else {
            stopSound()
            mp = when (a.melody) {
                Store.RINGTONE -> null
                Store.FILE -> fileUri()?.let { playUri(it, 1f) }
                else -> play(track().main, 1f)
            }
            if (mp == null) playFallback()
        }
        h.postDelayed(nag, a.esc.coerceIn(1, 30) * 60000L)
    }

    // ---------- подколы: чем дольше лежишь, тем чаще ----------
    private val nag = object : Runnable {
        override fun run() {
            if (!ringing) return
            val list = Phrases.raw(a)
            val k = Phrases.slot(idx++, list.size)
            val text = list[k].replace("{n}", Store.name(this@AlarmService))
            sayNag(text, Store.recFile(this@AlarmService, a.id, k))
            h.postDelayed(this, maxOf(30000L, a.esc.coerceIn(1, 30) * 60000L - idx * 15000L))
        }
    }

    /** Если для фразы есть твоя запись — играем её, иначе читаем текст системным голосом. */
    private fun sayNag(text: String, rec: java.io.File) {
        if (rec.exists() && rec.length() > 0) {
            try {
                nagMp?.release()
                val m = MediaPlayer()
                m.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                m.setDataSource(rec.path)
                m.setOnCompletionListener { x ->
                    h.post { if (ringing) mp?.setVolume(1f, 1f) }
                    try { x.release() } catch (e: Exception) { }
                    if (nagMp === x) nagMp = null
                }
                m.prepare()
                mp?.setVolume(0.15f, 0.15f)
                m.start()
                nagMp = m
                return
            } catch (e: Exception) {
                nagMp = null
            }
        }
        say(text, "nag")
    }

    // ---------- озвучка ----------
    private fun initTts() {
        tts = TextToSpeech(this) { s ->
            if (s != TextToSpeech.SUCCESS) { onTtsDead(); return@TextToSpeech }
            val r = tts?.setLanguage(Locale("ru", "RU"))
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) { onTtsDead(); return@TextToSpeech }
            tts?.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            tts?.setSpeechRate(0.95f)
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) { if (id == "nag") h.post { if (ringing) mp?.setVolume(0.15f, 0.15f) } }
                override fun onDone(id: String?) {
                    if (id == "nag") h.post { if (ringing) mp?.setVolume(1f, 1f) }
                    if (id == "final") h.post { done() }
                }
                override fun onError(id: String?) { onDone(id) }
            })
            ready = true
            pending.toList().forEach { (t, i, fl) -> say(t, i, fl) }
            pending.clear()
        }
    }

    /** Озвучка недоступна (нет движка / русского голоса): будильник работает без голоса. */
    private fun onTtsDead() {
        ttsDead = true; ready = false; pending.clear()
        if (dismissed) h.post { done() }
    }

    private fun say(t: String, id: String, flush: Boolean = false) {
        if (ttsDead) { if (id == "final") h.post { done() }; return }
        if (!ready) { pending.add(Triple(t, id, flush)); return }
        val r = try { tts?.speak(t, if (flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, id) } catch (e: Exception) { TextToSpeech.ERROR }
        if (r != TextToSpeech.SUCCESS && id == "final") h.post { done() }
    }

    /** Движок TTS отказывается читать слишком длинный текст, поэтому режем по предложениям. */
    private fun chunks(s: String, max: Int = 3000): List<String> {
        val out = ArrayList<String>()
        var cur = StringBuilder()
        for (sent in s.split(Regex("(?<=[.!?])\\s+"))) {
            if (cur.isNotEmpty() && cur.length + sent.length + 1 > max) { out.add(cur.toString()); cur = StringBuilder() }
            var x = sent
            while (x.length > max) { out.add(x.take(max)); x = x.drop(max) }
            if (cur.isNotEmpty()) cur.append(' ')
            cur.append(x)
        }
        if (cur.isNotEmpty()) out.add(cur.toString())
        return out
    }

    private fun String.dot() = if (isEmpty() || last() in ".!?…") this else "$this."

    private fun minWord(n: Int): String = when {
        n % 10 == 1 && n % 100 != 11 -> "минуту"
        n % 10 in 2..4 && n % 100 !in 12..14 -> "минуты"
        else -> "минут"
    }

    private fun briefing(): String {
        val name = Store.name(this)
        val date = SimpleDateFormat("EEEE, d MMMM", Locale("ru")).format(Date())
        val goals = a.goals.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val g = if (goals.isEmpty()) "Целей на сегодня нет. Добавь хотя бы одну."
        else "Цели на сегодня. " + goals.mapIndexed { i, s -> "${i + 1}. ${s.dot()}" }.joinToString(" ")
        val (q, au) = Quotes.random(this)
        val tail = if (q.isEmpty()) "" else " Мысль дня. ${q.dot()}" + (if (au.isEmpty()) "" else " ${au.dot()}")
        return "Доброе утро, $name. Сегодня $date. $weather $g$tail"
    }

    // ---------- завершение ----------
    private fun stopAll() {
        dismissed = true; ringing = false
        h.removeCallbacksAndMessages(null)
        stopSound()
        pending.clear()
        try { tts?.stop() } catch (e: Exception) { }
        sendBroadcast(Intent(ACTION_FINISH).setPackage(packageName)) // закрыть экран будильника
        volume(0.7f)
    }

    private fun dismiss() {
        if (!started) { stopSelf(); return }
        if (dismissed) return
        stopAll()
        Sched.cancelSnooze(this)
        val text = try { briefing() } catch (e: Exception) { "Доброе утро." }
        val parts = chunks(text)
        parts.forEachIndexed { k, s -> say(s, if (k == parts.lastIndex) "final" else "part", k == 0) }
        if (parts.isEmpty()) { done(); return }
        // страховка: даже если озвучка зависла, сервис гарантированно завершится
        h.postDelayed({ done() }, 60000L + text.length * 120L)
    }

    /** Отложить: гасим звук и ставим отдельный сигнал через N минут. */
    private fun snooze() {
        if (!started || dismissed || finished) return
        if (a.snoozeMax - snz <= 0) return
        stopAll()
        val m = a.snoozeMin.coerceIn(1, 30)
        Sched.snooze(this, a.id, System.currentTimeMillis() + m * 60000L, snz + 1)
        say("Ладно. Ещё $m ${minWord(m)}. Но потом без поблажек.", "final", true)
        h.postDelayed({ done() }, 20000L)
    }

    private fun done() {
        if (finished) return
        finished = true
        stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
    }

    override fun onDestroy() {
        active = false; ringing = false
        h.removeCallbacksAndMessages(null)
        stopSound()
        try { tts?.shutdown() } catch (e: Exception) { }
        try {
            val am = getSystemService(AudioManager::class.java)
            if (origVol >= 0) am.setStreamVolume(AudioManager.STREAM_ALARM, origVol, 0)
            focus?.let { am.abandonAudioFocusRequest(it) }
        } catch (e: Exception) { }
        if (wl?.isHeld == true) wl?.release()
        super.onDestroy()
    }
}
