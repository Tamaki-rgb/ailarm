package com.umid.alarm

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Виджет на рабочий стол: ближайший будильник. Касание открывает приложение. */
class AlarmWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) {
        refresh(c)
    }

    companion object {
        fun refresh(c: Context) {
            val m = AppWidgetManager.getInstance(c)
            val ids = m.getAppWidgetIds(ComponentName(c, AlarmWidget::class.java))
            if (ids.isEmpty()) return
            val v = RemoteViews(c.packageName, R.layout.widget)
            val n = Sched.next(c)
            if (n == null) {
                v.setTextViewText(R.id.w_time, "—")
                v.setTextViewText(R.id.w_sub, if (Store.master(c)) "Будильников нет" else "Всё выключено")
            } else {
                val a = n.first
                val day = SimpleDateFormat("EEE", Locale("ru")).format(Date(n.second))
                v.setTextViewText(R.id.w_time, a.time())
                v.setTextViewText(R.id.w_sub, day + (if (a.label.isBlank()) "" else " · " + a.label))
            }
            val pi = PendingIntent.getActivity(c, 20, Intent(c, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            v.setOnClickPendingIntent(R.id.w_root, pi)
            m.updateAppWidget(ids, v)
        }
    }
}
