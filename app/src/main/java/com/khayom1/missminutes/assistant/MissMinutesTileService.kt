package com.khayom1.missminutes.assistant

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.khayom1.missminutes.MainActivity

/** User-initiated launcher; never starts recording or reads device content. */
class MissMinutesTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        if (isLocked) {
            unlockAndRun { openAssistant() }
        } else {
            openAssistant()
        }
    }

    private fun openAssistant() {
        try {
            startActivityAndCollapse(launcherPendingIntent(this))
        } catch (_: SecurityException) {
            // System policy may block launching; the normal app launcher remains available.
        } catch (_: IllegalStateException) {
            // The tile may have been removed while the device was unlocking.
        }
    }

    companion object {
        internal fun launcherIntent(context: Context): Intent =
            Intent(context, MainActivity::class.java).apply {
                action = Intent.ACTION_MAIN
                addCategory(Intent.CATEGORY_LAUNCHER)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
            }

        internal fun launcherPendingIntent(context: Context): PendingIntent =
            PendingIntent.getActivity(context, 0, launcherIntent(context),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}
