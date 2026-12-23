package io.github.koyatofu.astr.body.standing

import android.content.Context
import android.content.Intent
import android.util.Log
import io.github.koyatofu.astr.body.Organ
import io.github.koyatofu.astr.body.notify.Notes
import io.github.koyatofu.astr.mind.Doing
import io.github.koyatofu.astr.mind.Posture
import io.github.koyatofu.astr.mind.Standing

/**
 * 足場。画面の外でも耳を使えるように、通知を見せながら立っている。
 *
 * 足場がどうなったかは、[StandingService] が心に伝える。
 */
class Footing(
    private val context: Context,
    private val notes: Notes,
    private val visible: () -> Boolean
) : Organ {
    /** 今、立っていてほしい形。 */
    var wanted: Standing? = null
        private set
    private var service: StandingService? = null
    private var shown: Standing? = null
    private var resuming = false

    override fun take(posture: Posture) {
        wanted = posture.standing
        settle()
    }

    /** 立てたら [new]、足場がなくなったら null。 */
    fun stoodOn(new: StandingService?) {
        service = new
        shown = null
        settle()
    }

    /** 今の足場を、ほしい形に合わせる。 */
    fun settle() {
        val standing = wanted
        val service = service
        when {
            standing == null -> service?.leave()

            // 解除や再開の途中で、ほしい形が変わったときもここに来る
            service != null -> if (standing != shown) {
                shown = standing
                notes.showStanding(standing)
            }

            visible() -> start()
        }
        askToResume(standing?.takeIf { service == null && !visible() && it.doing == Doing.WAITING })
    }

    private fun askToResume(standing: Standing?) {
        if ((standing != null) == resuming) return
        resuming = standing != null
        if (standing != null) notes.showResume(standing.name) else notes.hideResume()
    }

    private fun start() {
        try {
            context.startForegroundService(Intent(context, StandingService::class.java))
        } catch (e: IllegalStateException) {
            // 画面を開いている間は、足場がなくても話せる
            Log.w("Footing", "足場を作れない", e)
        }
    }
}
