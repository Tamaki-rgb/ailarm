package com.umid.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action == Intent.ACTION_BOOT_COMPLETED) { LegacySched.set(c); return }
        c.startForegroundService(Intent(c, AlarmService::class.java).putExtra("main", i.getLongExtra("main", 0L)))
    }
}
