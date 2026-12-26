package io.github.koyatofu.astr.body.time

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import io.github.koyatofu.astr.body
import io.github.koyatofu.astr.body.notify.Notes

/** 音が鳴っている間だけの足場。画面を閉じていても、鳴らし続けられるようにする。鳴らすのは [Bell]。 */
class RingService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notes = body.notes
        try {
            val id = Notes.RINGING_ID
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val type = ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED
                startForeground(id, notes.ringing(), type)
            } else {
                startForeground(id, notes.ringing())
            }
        } catch (e: RuntimeException) {
            // 音はもう鳴っている。通知だけを出す
            Log.w("RingService", "鳴らす間の常駐を始められない", e)
            notes.showRinging()
            stopSelf()
        }
        return START_NOT_STICKY
    }
}
