package io.github.koyatofu.astr.body.time

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import io.github.koyatofu.astr.R
import io.github.koyatofu.astr.body.Organ
import io.github.koyatofu.astr.body.notify.Notes
import io.github.koyatofu.astr.mind.Posture

/** ベル。機械音とバイブで知らせる。音が出せなくても、バイブと通知は続ける。 */
class Bell(
    private val context: Context,
    private val notes: Notes,
    private val canStand: () -> Boolean
) : Organ {
    private val vibrator = context.vibrator()
    private var player: MediaPlayer? = null
    private var ringing = false

    override fun take(posture: Posture) = settle(posture.ringing)

    /** 時刻が来た。急ぎなので、心の答えを待たずにまず鳴らす。後で必ず [settle] で心に合わせる。 */
    fun ringFirst() = settle(true)

    fun settle(ring: Boolean) {
        if (ring == ringing) return
        ringing = ring
        if (ring) ring() else stop()
    }

    private fun ring() {
        attempt("バイブ") { vibrator.vibrateAsAlarm() }
        attempt("音") {
            player = MediaPlayer.create(context, R.raw.timer_beep, ALARM_SOUND, 0)?.apply {
                isLooping = true
                start()
            }
        }
        // Android 14 からは、正確な時刻の権限がないと、この種類の常駐を始められない
        val standing = canStand() && attempt("常駐") {
            context.startForegroundService(Intent(context, RingService::class.java))
        }
        if (!standing) notes.showRinging()
    }

    private fun stop() {
        attempt("音の停止") { player?.release() }
        player = null
        attempt("バイブの停止") { vibrator.cancel() }
        context.stopService(Intent(context, RingService::class.java))
        notes.hideRinging()
    }

    // どれか 1 つがだめでも、残りで知らせる
    private fun attempt(what: String, action: () -> Unit): Boolean = try {
        action()
        true
    } catch (e: RuntimeException) {
        Log.w("Bell", "$what に失敗した", e)
        false
    }

    private companion object {
        /** 休みと振動の長さ（ミリ秒）。 */
        val VIBRATION = longArrayOf(0, 500, 500)
        val ALARM_SOUND: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        // アラームのバイブだと伝えないと、裏にいるときに止められる。
        // AudioAttributes で伝える形は非推奨だが、Android 12 までは代わりがない
        @Suppress("DEPRECATION")
        fun Vibrator.vibrateAsAlarm() {
            val effect = VibrationEffect.createWaveform(VIBRATION, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
            } else {
                vibrate(effect, ALARM_SOUND)
            }
        }

        fun Context.vibrator(): Vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            getSystemService(Vibrator::class.java)
        }
    }
}
