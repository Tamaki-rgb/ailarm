package com.umid.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action == Intent.ACTION_BOOT_COMPLETED) { Sched.setAll(c); return }
        c.startForegroundService(Intent(c, AlarmService::class.java)
            .putExtra("id", i.getIntExtra("id", -1)).putExtra("main", i.getLongExtra("main", 0L)))
    }
}
