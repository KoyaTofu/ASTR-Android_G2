package io.github.koyatofu.astr.body.mouth

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.util.Log
import io.github.koyatofu.astr.R
import io.github.koyatofu.astr.body.Nerve
import io.github.koyatofu.astr.body.Organ
import io.github.koyatofu.astr.mind.Event
import io.github.koyatofu.astr.mind.Posture
import io.github.koyatofu.astr.mind.Saying
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

/** 声と合図の音の出し方。ゲームや動画の音とは別の、アシスタントの音として出す。 */
internal val ASSISTANT_SOUND: AudioAttributes = AudioAttributes.Builder()
    .setUsage(AudioAttributes.USAGE_ASSISTANT)
    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
    .build()

/** 口。形にある 1 つを言う。形から消えたら、途中でもすぐ止める。 */
class Mouth(
    private val context: Context,
    private val speech: Speech,
    private val nerve: Nerve,
    private val scope: CoroutineScope
) : Organ {
    private var saying: Saying? = null
    private var job: Job? = null
    private var ready = false

    override fun take(posture: Posture) {
        if (posture.ready && !ready) scope.launch { speech.warmUp() }
        ready = posture.ready
        val next = posture.mouth
        if (next?.id == saying?.id) return
        saying = next
        job?.cancel()
        job = next?.let {
            scope.launch {
                val ok =
                    it.text?.let { text -> speech.speak(text) { nerve.feel(Event.Began(it.id)) } }
                        ?: chime()
                nerve.feel(Event.Said(it.id, ok))
            }
        }
    }

    private suspend fun chime(): Boolean {
        val player = try {
            MediaPlayer.create(context, R.raw.noticed, ASSISTANT_SOUND, 0)
        } catch (e: RuntimeException) {
            Log.w("Mouth", "合図の音を出せない", e)
            null
        } ?: return false
        try {
            return suspendCancellableCoroutine { waiting ->
                player.setOnCompletionListener { if (waiting.isActive) waiting.resume(true) }
                player.setOnErrorListener { _, _, _ ->
                    if (waiting.isActive) waiting.resume(false)
                    true
                }
                player.start()
            }
        } finally {
            player.release()
        }
    }
}
