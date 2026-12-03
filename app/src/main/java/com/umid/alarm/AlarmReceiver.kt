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
                try { Sched.update(c) } catch (e: Exception) { }
            "RING" -> ring(c, i)
        }
    }

    private fun ring(c: Context, i: Intent) {
        val id = i.getLongExtra("id", -1L)
        val main = i.getLongExtra("main", 0L)
        val snz = i.getIntExtra("snz", 0)
        val list = Store.load(c)
        val a = list.firstOrNull { it.id == id }
        if (snz == 0 && (a == null || !a.on || !Store.master(c))) {
            // устаревший или выключенный сигнал (например, от старой версии) — просто перепоставить расписание
            try { Sched.update(c) } catch (e: Exception) { }
            return
        }
        // сначала звук — это главное
        c.startForegroundService(
            Intent(c, AlarmService::class.java).putExtra("id", id).putExtra("main", main).putExtra("snz", snz)
        )
        if (snz == 0) {
            // отмечаем, что этот сигнал отработал, и ставим следующий
            try {
                Store.prefs(c).edit().putLong("done_$id", main).apply()
                if (a != null && a.days == 0) { a.on = false; Store.save(c, list) } // «один раз» выключается сам
                Sched.update(c)
            } catch (e: Exception) { }
        }
    }
}
