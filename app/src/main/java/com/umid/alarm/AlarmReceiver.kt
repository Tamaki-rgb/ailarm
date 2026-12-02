package com.umid.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        when (i.action) {
            // перезагрузка, обновление приложения, смена часового пояса / времени — перепоставить будильник
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_TIME_CHANGED ->
                try { Sched.set(c) } catch (e: Exception) { }
            "RING" -> {
                val p = c.getSharedPreferences("a", 0)
                if (!p.getBoolean("on", true)) return
                val main = i.getLongExtra("main", 0L)
                // сначала звук — это главное
                c.startForegroundService(Intent(c, AlarmService::class.java).putExtra("main", main))
                // затем отмечаем, что этот сигнал уже сработал, и ставим следующий
                try {
                    if (main > 0) p.edit().putLong("doneMain", main).apply()
                    Sched.set(c, maxOf(main, System.currentTimeMillis()) + 60000)
                } catch (e: Exception) { }
            }
        }
    }
}
