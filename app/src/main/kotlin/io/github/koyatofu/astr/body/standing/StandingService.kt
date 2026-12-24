package io.github.koyatofu.astr.body.standing

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import io.github.koyatofu.astr.body
import io.github.koyatofu.astr.body.notify.Notes
import io.github.koyatofu.astr.mind.Doing
import io.github.koyatofu.astr.mind.Door
import io.github.koyatofu.astr.mind.Event
import io.github.koyatofu.astr.mind.Standing
import io.github.koyatofu.astr.mind.Wish
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * マイクを使うための常駐。会話の中身には触れない。
 *
 * 通知のボタンもここに届く。通知を押して始めた常駐だけが、画面の外からマイクを使えるため。
 */
class StandingService : Service() {
    private var standing = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // OS が勝手に起こし直したときは、マイクを使えない。心が目覚めれば、再開の通知を出す
        if (intent == null) {
            stopSelf()
            return START_STICKY
        }
        if (!stand()) {
            stopSelf()
            return START_NOT_STICKY
        }
        body.scope.launch {
            eventOf(intent.action)?.let { body.soma.feelAndWait(it) }
            // 解除は、棚に残るまで少しかかる
            withTimeoutOrNull(RELEASE_LIMIT) {
                body.soma.world.first { it.born && it.releasing == null }
            }
            if (standing) body.footing.settle()
        }
        return START_STICKY
    }

    /** 足場に立つ。もう立っていれば、今の許可に合わせて立ち直す。 */
    fun stand(): Boolean {
        val note = body.footing.wanted ?: Standing(Doing.LISTENING, null)
        // 場所のほうだけが断られても、声の会話は続けられるようにする
        val stood = (note.place && standOn(note, withPlace = true)) ||
            standOn(note, withPlace = false)
        if (!stood) return false
        if (!standing) {
            standing = true
            body.footing.stoodOn(this)
            body.soma.feel(Event.Sensed { it.copy(rooted = true) })
        }
        return true
    }

    private fun standOn(note: Standing, withPlace: Boolean): Boolean = try {
        val notification = body.notes.standing(note)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val mic = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            val place = ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            startForeground(Notes.STANDING_ID, notification, if (withPlace) mic or place else mic)
        } else {
            // Android 10 には、マイク用という種類がない。マニフェストに書いた種類で立てば、どちらも使える
            startForeground(Notes.STANDING_ID, notification)
        }
        true
    } catch (e: RuntimeException) {
        Log.w("StandingService", "足場に立てない", e)
        false
    }

    /** もう立っていなくてよい。 */
    fun leave() = stopSelf()

    override fun onDestroy() {
        if (standing) {
            standing = false
            body.footing.stoodOn(null)
            body.soma.feel(Event.Sensed { it.copy(rooted = false) })
        }
        super.onDestroy()
    }

    private fun eventOf(action: String?): Event? = when (action) {
        TALK -> Event.Called(Door.NOTIFICATION)
        HUSH -> Event.Wished(Wish.StopSpeaking)
        END -> Event.Wished(Wish.EndVoice)
        STOP_WAITING -> Event.Wished(Wish.ListenForName(false))
        RELEASE -> Event.Wished(Wish.Release(confirmed = false))
        else -> null
    }

    companion object {
        const val TALK = "io.github.koyatofu.astr.TALK"
        const val HUSH = "io.github.koyatofu.astr.HUSH"
        const val END = "io.github.koyatofu.astr.END"
        const val STOP_WAITING = "io.github.koyatofu.astr.STOP_WAITING"
        const val RELEASE = "io.github.koyatofu.astr.RELEASE"
        const val RESUME = "io.github.koyatofu.astr.RESUME"
        private val RELEASE_LIMIT = 3.seconds
    }
}
