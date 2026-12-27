package io.github.koyatofu.astr.body.ear

import android.util.Log
import io.github.koyatofu.astr.body.Nerve
import io.github.koyatofu.astr.body.Organ
import io.github.koyatofu.astr.mind.Ear
import io.github.koyatofu.astr.mind.EarProblem
import io.github.koyatofu.astr.mind.Event
import io.github.koyatofu.astr.mind.Posture
import io.github.koyatofu.astr.mind.Sound
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 話を 1 回分聞く。最後のものを返すときには、マイクを手放している。 */
interface TalkHearing {
    suspend fun listen(ear: Ear.Open, partial: (Sound) -> Unit): Sound
}

/** 端末の中だけで聞く。終わるか止められたときには、マイクを手放している。使えなければ例外を投げる。 */
interface InnerHearing {
    suspend fun waitForName(samples: Set<String>)

    suspend fun practice(emit: (Sound) -> Unit)

    /** 双子が話している横で、大きく聞こえた言葉を伝える。止められるまで続ける。 */
    suspend fun overhear(emit: (Sound) -> Unit)
}

/**
 * 耳。形が変わったら、前の耳がマイクを手放すのを待ってから、次の耳を開ける。
 *
 * マイクに触れるのは、この器官だけ。
 */
class EarOrgan(
    private val talk: TalkHearing,
    private val inner: InnerHearing,
    private val nerve: Nerve,
    private val scope: CoroutineScope
) : Organ {
    private var shape: Ear = Ear.Closed
    private var open: Job? = null
    private val microphone = Mutex()

    override fun take(posture: Posture) {
        if (posture.ear == shape) return
        shape = posture.ear
        val ear = posture.ear
        open?.cancel()
        open = scope.launch {
            // 前の耳は、マイクを手放し終えるまで鍵を返さない
            microphone.withLock {
                when (ear) {
                    Ear.Closed -> Unit
                    is Ear.Open -> hear(ear)
                    is Ear.Aside -> overhear(ear)
                    is Ear.ForName -> waitForName(ear)
                    is Ear.Lesson -> practice(ear)
                }
            }
        }
    }

    private suspend fun hear(ear: Ear.Open) {
        val last = talk.listen(ear) { nerve.feel(Event.Heard(ear.session, it)) }
        nerve.feel(Event.Heard(ear.session, last))
    }

    private suspend fun waitForName(ear: Ear.ForName) {
        var rest = 5.seconds
        while (true) {
            try {
                inner.waitForName(ear.samples)
                nerve.feel(Event.Heard(NO_SESSION, Sound.Name))
                // 心が応えれば、耳の形が変わってここで止まる。応えなければ、また待つ
                delay(1.seconds)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 通話などでマイクが取れない。間を延ばしながら、空くのを待つ
                Log.w("EarOrgan", "名前を待てない", e)
                delay(rest)
                rest = (rest * 2).coerceAtMost(1.minutes)
            }
        }
    }

    // 聞けなくても、双子は話し続けられる。ボタンで止める道も残っている
    private suspend fun overhear(ear: Ear.Aside) = try {
        inner.overhear { nerve.feel(Event.Heard(ear.session, it)) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w("EarOrgan", "話しながら聞けない", e)
        Unit
    }

    private suspend fun practice(ear: Ear.Lesson) {
        val sound = try {
            inner.practice { nerve.feel(Event.Heard(ear.session, it)) }
            return
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("EarOrgan", "名前の練習を聞けない", e)
            Sound.Trouble(EarProblem.UNAVAILABLE)
        }
        nerve.feel(Event.Heard(ear.session, sound))
    }

    private companion object {
        /** 名前は、どの番号の耳にも属さない。 */
        const val NO_SESSION = 0L
    }
}
