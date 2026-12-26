package io.github.koyatofu.astr.body.time

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import io.github.koyatofu.astr.body.Organ
import io.github.koyatofu.astr.door.AlarmReceiver
import io.github.koyatofu.astr.mind.Alarm
import io.github.koyatofu.astr.mind.Posture
import io.github.koyatofu.astr.ui.openApp

/** 目覚まし。形にある時刻に、眠っていても OS に起こしてもらう。 */
class AlarmClock(private val context: Context) : Organ {
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private var asked = emptySet<Alarm>()

    fun canBeExact(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()

    override fun take(posture: Posture) {
        if (posture.alarms == asked) return
        val gone = asked - posture.alarms
        val new = posture.alarms - asked
        asked = posture.alarms
        // 見直しの目覚ましは 1 つだけで、頼み直すと置き換わる。先に消してから頼む
        gone.forEach { alarms.cancel(intentOf(it)) }
        new.forEach(::ask)
    }

    /** 起動し直した、時計が変わった、権限が付いた。どれも頼んだものがずれるか消えるので、頼み直す。 */
    fun askAgain() = asked.forEach(::ask)

    private fun ask(alarm: Alarm) {
        val at = alarm.at.toEpochMilliseconds()
        try {
            if (alarm is Alarm.Bell && canBeExact()) {
                // 深いスリープ中でも、続けて鳴らせる頼み方。状態バーに時計の印が出る
                val info = AlarmManager.AlarmClockInfo(at, context.openApp())
                alarms.setAlarmClock(info, intentOf(alarm))
            } else {
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intentOf(alarm))
            }
        } catch (e: RuntimeException) {
            // 確かめた直後に権限が外れた、頼める数を超えたなど。起きている間は、心が自分で気づく
            Log.w("AlarmClock", "目覚ましを頼めない", e)
        }
    }

    private fun intentOf(alarm: Alarm): PendingIntent {
        val bell = alarm as? Alarm.Bell
        val action = if (bell != null) AlarmReceiver.BELL else AlarmReceiver.LOOK
        return PendingIntent.getBroadcast(
            context,
            bell?.id?.toInt() ?: 0,
            Intent(context, AlarmReceiver::class.java)
                .setAction(action)
                .putExtra(AlarmReceiver.TIMER, bell?.id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }
}
