package com.umid.alarm

import android.app.*
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.*
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.text.SimpleDateFormat
import java.util.*
import kotlin.concurrent.thread

class AlarmService : Service() {
    private val h = Handler(Looper.getMainLooper())
    private lateinit var p: SharedPreferences
    private var mp: MediaPlayer? = null
    private var tts: TextToSpeech? = null
    private var ready = false
    private val pending = ArrayList<Triple<String, String, Boolean>>()
    private var wl: PowerManager.WakeLock? = null
    private var started = false
    private var dismissed = false
    private var ringing = false
    private var idx = 0
    private var mainAt = 0L
    private var softAt = 0L
    @Volatile private var weather = ""
    private var softKey = "soft_dawn"
    private var soundKey = "alarm_bells"
    private val esc: Int get() = p.getInt("esc", 2).coerceAtLeast(1)

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (i?.action == "DISMISS") { dismiss(); return START_NOT_STICKY }
        if (started) return START_STICKY
        started = true
        p = getSharedPreferences("a", 0)
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("alarm", "Будильник", NotificationManager.IMPORTANCE_HIGH))
        val pi = PendingIntent.getActivity(this, 3, Intent(this, RingActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = Notification.Builder(this, "alarm").setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Подъём").setContentText("Пора вставать").setCategory(Notification.CATEGORY_ALARM)
            .setOngoing(true).setContentIntent(pi).setFullScreenIntent(pi, true).build()
        startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        wl = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "umid:alarm")
            .apply { acquire(60 * 60 * 1000L) }
        initTts()
        thread { weather = Weather.fetch(p) }
        val id = i?.getIntExtra("id", -1) ?: -1
        val a = Store.load(this).find { it.id == id } ?: Alarm(-1)
        softKey = i?.getStringExtra("soft") ?: a.soft
        soundKey = i?.getStringExtra("sound") ?: a.sound
        mainAt = i?.getLongExtra("main", 0L) ?: 0L
        val now = System.currentTimeMillis()
        if (a.id >= 0 && i?.getBooleanExtra("test", false) != true) {
            if (a.days == 0) { a.on = false; Store.update(this, a) } // разовый — выключаем
            Sched.set(this, a, maxOf(mainAt, now) + 60000)          // следующий раз ставим сразу, на случай если телефон умрёт
        }
        if (mainAt - now > 2000) startSoft(now) else startAlarm()
        return START_STICKY
    }

    // ---------- звук ----------
    private fun volume(f: Float) {
        val a = getSystemService(AudioManager::class.java)
        a.setStreamVolume(AudioManager.STREAM_ALARM, (a.getStreamMaxVolume(AudioManager.STREAM_ALARM) * f).toInt().coerceAtLeast(1), 0)
    }

    private fun play(res: Int, v: Float) = MediaPlayer.create(
        this, res,
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build(),
        getSystemService(AudioManager::class.java).generateAudioSessionId()
    ).apply { isLooping = true; setVolume(v, v); start() }

    private val ramp = object : Runnable {
        override fun run() {
            val f = ((System.currentTimeMillis() - softAt).toFloat() / (mainAt - softAt).coerceAtLeast(1)).coerceIn(0f, 1f)
            val v = 0.03f + 0.67f * f * f // громкость растёт плавно, по параболе
            mp?.setVolume(v, v)
            if (!ringing) h.postDelayed(this, 3000)
        }
    }

    private fun startSoft(now: Long) {
        softAt = now; volume(0.6f); mp = Sounds.player(this, softKey, 0.03f)
        h.post(ramp)
        h.postDelayed({ startAlarm() }, mainAt - now)
    }

    private fun startAlarm() {
        ringing = true; h.removeCallbacks(ramp)
        mp?.release(); volume(1f); mp = Sounds.player(this, soundKey, 1f)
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
            if (s != TextToSpeech.SUCCESS) return@TextToSpeech
            tts?.language = Locale("ru", "RU")
            tts?.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            tts?.setSpeechRate(0.95f)
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) { if (id == "nag") h.post { mp?.setVolume(0.15f, 0.15f) } }
                override fun onDone(id: String?) {
                    if (id == "nag") h.post { if (ringing) mp?.setVolume(1f, 1f) }
                    if (id == "final") h.post { done() }
                }
                override fun onError(id: String?) { onDone(id) }
            })
            ready = true
            pending.forEach { (t, i, fl) -> say(t, i, fl) }; pending.clear()
        }
    }

    private fun say(t: String, id: String, flush: Boolean = false) {
        if (!ready) { pending.add(Triple(t, id, flush)); return }
        tts?.speak(t, if (flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, id)
    }

    private fun briefing(): String {
        val name = p.getString("name", "Умид")!!
        val date = SimpleDateFormat("EEEE, d MMMM", Locale("ru")).format(Date())
        val goals = p.getString("goals", "")!!.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val g = if (goals.isEmpty()) "Целей на сегодня нет. Добавь хотя бы одну."
        else "Цели на сегодня. " + goals.mapIndexed { i, s -> "${i + 1}. $s." }.joinToString(" ")
        val (q, a) = Quotes.random(this)
        return "Доброе утро, $name. Сегодня $date. $weather $g Мысль дня. $q. $a."
    }

    // ---------- завершение ----------
    private fun dismiss() {
        if (!started) { stopSelf(); return }
        if (dismissed) return
        dismissed = true; ringing = false
        h.removeCallbacksAndMessages(null)
        mp?.release(); mp = null
        pending.clear(); tts?.stop()
        volume(0.7f)
        say(briefing(), "final", true)
    }

    private fun done() { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }

    override fun onDestroy() {
        h.removeCallbacksAndMessages(null)
        mp?.release(); tts?.shutdown()
        if (wl?.isHeld == true) wl?.release()
        super.onDestroy()
    }
}
