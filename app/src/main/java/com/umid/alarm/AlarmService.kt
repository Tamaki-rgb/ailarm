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
import android.os.*
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.text.SimpleDateFormat
import java.util.*
import kotlin.concurrent.thread

class AlarmService : Service() {
    companion object {
        /** true, пока сервис жив (будильник звучит или читается брифинг). Процесс один, поэтому достаточно поля. */
        @Volatile var active = false
        const val ACTION_FINISH = "com.umid.alarm.FINISH"
    }

    private val h = Handler(Looper.getMainLooper())
    private lateinit var p: SharedPreferences
    private var mp: MediaPlayer? = null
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
    private var ringing = false
    private var idx = 0
    private var mainAt = 0L
    private var softAt = 0L
    @Volatile private var weather = ""
    private val esc: Int get() = p.getInt("esc", 2).coerceIn(1, 30)

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (i?.action == "DISMISS") { dismiss(); return START_NOT_STICKY }
        if (started) return START_STICKY
        started = true
        active = true
        p = getSharedPreferences("a", 0)
        val nm = getSystemService(NotificationManager::class.java)
        nm.deleteNotificationChannel("alarm") // старый канал со звуком
        nm.createNotificationChannel(NotificationChannel("alarm2", "Будильник", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, null); enableVibration(false) // звук даёт сам будильник, а не уведомление
        })
        val fl = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val pi = PendingIntent.getActivity(this, 3, Intent(this, RingActivity::class.java), fl)
        val stopPi = PendingIntent.getService(this, 4, Intent(this, AlarmService::class.java).setAction("DISMISS"), fl)
        val stopAct = Notification.Action.Builder(
            Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel), "Я встал", stopPi).build()
        val n = Notification.Builder(this, "alarm2").setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Подъём").setContentText("Пора вставать").setCategory(Notification.CATEGORY_ALARM)
            .setOngoing(true).setContentIntent(pi).setFullScreenIntent(pi, true).addAction(stopAct).build()
        startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        wl = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "umid:alarm")
            .apply { acquire(2 * 60 * 60 * 1000L) }
        initTts()
        thread { weather = Weather.fetch(p) }
        // время сигнала: из интента, а при перезапуске системой (интент == null) — из сохранённого
        mainAt = i?.getLongExtra("main", 0L) ?: p.getLong("curMain", 0L)
        p.edit().putLong("curMain", mainAt).apply()
        val now = System.currentTimeMillis()
        grabFocus()
        if (mainAt - now > 2000) startSoft(now) else startAlarm()
        return START_STICKY
    }

    // ---------- звук ----------
    private fun volume(f: Float) {
        try {
            val a = getSystemService(AudioManager::class.java)
            if (origVol < 0) origVol = a.getStreamVolume(AudioManager.STREAM_ALARM) // чтобы вернуть как было
            a.setStreamVolume(AudioManager.STREAM_ALARM, (a.getStreamMaxVolume(AudioManager.STREAM_ALARM) * f).toInt().coerceAtLeast(1), 0)
        } catch (e: Exception) { }
    }

    private fun grabFocus() {
        try {
            val r = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()).build()
            getSystemService(AudioManager::class.java).requestAudioFocus(r)
            focus = r
        } catch (e: Exception) { }
    }

    private fun play(res: Int, v: Float): MediaPlayer? = try {
        MediaPlayer.create(
            this, res,
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build(),
            getSystemService(AudioManager::class.java).generateAudioSessionId()
        )?.apply { isLooping = true; setVolume(v, v); start() }
    } catch (e: Exception) { null }

    /** Запасной вариант, если свой файл не проигрался: системный рингтон будильника. */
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
        try { rt?.stop() } catch (e: Exception) { }
        rt = null
    }

    private val ramp = object : Runnable {
        override fun run() {
            val f = ((System.currentTimeMillis() - softAt).toFloat() / (mainAt - softAt).coerceAtLeast(1)).coerceIn(0f, 1f)
            val v = 0.03f + 0.67f * f * f // громкость растёт плавно, по параболе
            try { mp?.setVolume(v, v) } catch (e: Exception) { }
            if (!ringing) h.postDelayed(this, 3000)
        }
    }

    private fun startSoft(now: Long) {
        softAt = now; volume(0.6f); mp = play(R.raw.soft, 0.03f)
        h.post(ramp)
        h.postDelayed({ startAlarm() }, mainAt - now)
    }

    private fun startAlarm() {
        ringing = true; h.removeCallbacks(ramp)
        stopSound(); volume(1f)
        mp = play(R.raw.alarm, 1f)
        if (mp == null) playFallback()
        h.postDelayed(nag, esc * 60000L)
    }

    // ---------- подколы: чем дольше лежишь, тем чаще ----------
    private val nag = object : Runnable {
        override fun run() {
            if (!ringing) return
            say(Phrases.get(idx++, p.getString("name", "Умид")!!), "nag")
            h.postDelayed(this, maxOf(30000L, esc * 60000L - idx * 15000L))
        }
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
            pending.toList().forEach { (t, i, fl) -> say(t, i, fl) }; pending.clear()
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

    private fun briefing(): String {
        val name = p.getString("name", "Умид")!!
        val date = SimpleDateFormat("EEEE, d MMMM", Locale("ru")).format(Date())
        val goals = p.getString("goals", "")!!.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val g = if (goals.isEmpty()) "Целей на сегодня нет. Добавь хотя бы одну."
        else "Цели на сегодня. " + goals.mapIndexed { i, s -> "${i + 1}. ${s.dot()}" }.joinToString(" ")
        val (q, a) = Quotes.random(this)
        val tail = if (q.isEmpty()) "" else " Мысль дня. ${q.dot()}" + (if (a.isEmpty()) "" else " ${a.dot()}")
        return "Доброе утро, $name. Сегодня $date. $weather $g$tail"
    }

    // ---------- завершение ----------
    private fun dismiss() {
        if (!started) { stopSelf(); return }
        if (dismissed) return
        dismissed = true; ringing = false
        h.removeCallbacksAndMessages(null)
        stopSound()
        pending.clear(); try { tts?.stop() } catch (e: Exception) { }
        sendBroadcast(Intent(ACTION_FINISH).setPackage(packageName)) // закрыть экран будильника
        volume(0.7f)
        val text = try { briefing() } catch (e: Exception) { "Доброе утро." }
        val parts = chunks(text)
        parts.forEachIndexed { k, s -> say(s, if (k == parts.lastIndex) "final" else "part", k == 0) }
        if (parts.isEmpty()) { done(); return }
        // страховка: даже если озвучка зависла, сервис гарантированно завершится
        h.postDelayed({ done() }, 60000L + text.length * 120L)
    }

    private fun done() {
        if (finished) return
        finished = true
        stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
    }

    override fun onDestroy() {
        active = false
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
