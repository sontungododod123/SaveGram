package com.savegram.app

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi

/** A button in Android's quick settings that downloads the link copied last. */
class QuickTile : TileService() {
    @SuppressLint("StartActivityAndCollapseDeprecated") // the only way before Android 14
    override fun onClick() {
        val open = Intent(this, MainActivity::class.java).setAction(MainActivity.ACTION_PASTE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 2, open, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(open)
        }
    }
}

/** Android asks the person whether to add the button. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
fun Context.offerTile() = getSystemService(StatusBarManager::class.java).requestAddTileService(
    ComponentName(this, QuickTile::class.java), getString(R.string.tile_label), Icon.createWithResource(this, R.drawable.ic_download), mainExecutor,
) {}
