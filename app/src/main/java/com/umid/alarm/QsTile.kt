package com.umid.alarm

import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Плитка в шторке: включает и выключает все будильники разом. */
class QsTile : TileService() {
    override fun onStartListening() { refresh() }

    override fun onClick() {
        Store.setMaster(this, !Store.master(this))
        try { Sched.update(this) } catch (e: Exception) { }
        refresh()
    }

    private fun refresh() {
        val t = qsTile ?: return
        val on = Store.master(this)
        val n = if (on) Sched.next(this) else null
        t.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.label = "Подъём"
        t.subtitle = when {
            !on -> "Выключено"
            n == null -> "Нет будильников"
            else -> SimpleDateFormat("EEE", Locale("ru")).format(Date(n.second)) + " " + n.first.time()
        }
        t.icon = Icon.createWithResource(this, R.drawable.ic_tile)
        t.updateTile()
    }
}
