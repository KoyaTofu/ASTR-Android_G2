package io.github.koyatofu.astr.door

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.koyatofu.astr.body
import io.github.koyatofu.astr.mind.Door
import io.github.koyatofu.astr.mind.Event

/** 上から引き出すパネルの「ASTR と話す」。ゲームや動画の上からでも呼べる。 */
class TalkTile : TileService() {
    override fun onStartListening() {
        qsTile?.apply {
            state = if (body.soma.world.value.voice.on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        // もう足場があれば、今の画面に何も重ねない
        if (body.soma.world.value.senses.rooted) {
            body.soma.feel(Event.Called(Door.TILE))
            return
        }
        val call = Intent(this, CallActivity::class.java)
            .setAction(CallActivity.TILE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 0, call, PendingIntent.FLAG_IMMUTABLE)
            )
        } else {
            openOld(call)
        }
    }

    // Android 13 までは、この形しかない
    @Suppress("DEPRECATION")
    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openOld(call: Intent) = startActivityAndCollapse(call)
}
