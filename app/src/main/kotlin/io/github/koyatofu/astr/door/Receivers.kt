package io.github.koyatofu.astr.door

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.koyatofu.astr.body
import io.github.koyatofu.astr.mind.Event
import io.github.koyatofu.astr.mind.Wish
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** 頼んでおいた時刻に起こされた。 */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val body = context.body
        if (intent.action == BELL) body.bell.ringFirst()
        finishLater(context) {
            val world = body.soma.feelAndWait(Event.Tick)
            // もう止めたタイマーだったら、先に鳴らしたのを止める
            body.bell.settle(world.rangAt.isNotEmpty())
        }
    }

    companion object {
        const val BELL = "io.github.koyatofu.astr.BELL"
        const val LOOK = "io.github.koyatofu.astr.LOOK"
    }
}

/** 鳴っている通知の「止める」が押された。 */
class StopTimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = finishLater(context) {
        context.body.soma.wish(Wish.StopTimer(null))
    }
}

/** スマホが起動した、時計やタイムゾーンが変わった、アプリが更新された、正確な時刻の権限が付いた。 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in ACTIONS) return
        finishLater(context) {
            val body = context.body
            body.feelers.feelAgain()
            body.soma.feelAndWait(Event.Tick)
            body.alarms.askAgain()
        }
    }

    private companion object {
        val ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            // Android 12 からの合図なので、名前で書く
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED"
        )
    }
}

/** 受信口は 10 秒ほどで OS に止められるので、その前に終える。 */
private val RECEIVER_LIMIT = 9.seconds

private fun BroadcastReceiver.finishLater(context: Context, work: suspend () -> Unit) {
    val pending = goAsync()
    context.body.scope.launch {
        try {
            withTimeoutOrNull(RECEIVER_LIMIT) { work() }
        } finally {
            pending.finish()
        }
    }
}
