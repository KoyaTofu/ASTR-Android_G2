package io.github.koyatofu.astr.body.mouth

import android.content.Context
import android.media.AudioFocusRequest
import android.media.AudioManager
import io.github.koyatofu.astr.body.Organ
import io.github.koyatofu.astr.mind.Doing
import io.github.koyatofu.astr.mind.Posture

/**
 * 声の会話の間だけ、ゲームや動画の音を小さくしてもらう。止めはしない。
 *
 * 名前を待っている間は、ほかの音に何もしない。
 */
class Manners(context: Context) : Organ {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val request =
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(ASSISTANT_SOUND)
            .build()
    private var holding = false

    override fun take(posture: Posture) {
        val talking = posture.mouth != null || posture.standing?.doing in TALKING
        if (talking == holding) return
        holding = talking
        if (talking) audio.requestAudioFocus(request) else audio.abandonAudioFocusRequest(request)
    }

    private companion object {
        val TALKING = setOf(Doing.LISTENING, Doing.THINKING, Doing.SEARCHING, Doing.SPEAKING)
    }
}
