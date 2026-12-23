package io.github.koyatofu.astr.body

import io.github.koyatofu.astr.mind.Answer
import io.github.koyatofu.astr.mind.Event
import io.github.koyatofu.astr.mind.Posture
import io.github.koyatofu.astr.mind.Wish
import io.github.koyatofu.astr.mind.World
import io.github.koyatofu.astr.mind.live
import io.github.koyatofu.astr.mind.postureOf
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 心と器官をつなぐ、ただ 1 つの輪。
 *
 * 出来事を 1 つずつ心に渡し、できた世界から姿勢を導き、全部の器官に見せる。それだけをする。
 * [scope] は 1 つのスレッドで動くこと。
 */
class Soma(private val scope: CoroutineScope, private val clock: Clock) : Nerve {
    private class Signal(val event: Event, val done: CompletableDeferred<World>? = null)

    private val signals = Channel<Signal>(Channel.UNLIMITED)
    private val _world = MutableStateFlow(World())
    private var posture: Posture? = null
    private var wake: Job? = null

    /** 今の世界。画面は、これだけを見て描く。 */
    val world: StateFlow<World> = _world.asStateFlow()

    /** 目覚めて、動き始める。目覚める前に届いた出来事は、待たせておいて順に渡す。 */
    fun start(organs: List<Organ>, birth: suspend () -> Event.Born) {
        scope.launch {
            step(birth(), organs)
            for (signal in signals) {
                step(signal.event, organs)
                signal.done?.complete(_world.value)
            }
        }
    }

    override fun feel(event: Event) {
        signals.trySend(Signal(event))
    }

    /** 出来事を伝え、器官が次の形を受け取るまで待つ。 */
    suspend fun feelAndWait(event: Event): World {
        val done = CompletableDeferred<World>()
        signals.trySend(Signal(event, done))
        return done.await()
    }

    /** 利用者の望みを伝え、答えをもらう。画面を閉じても、伝えた望みは取り消されない。 */
    suspend fun wish(wish: Wish): Answer = feelAndWait(Event.Wished(wish)).answered!!.answer

    private fun step(event: Event, organs: List<Organ>) {
        val next = live(_world.value, event, clock.now())
        _world.value = next
        val shape = postureOf(next)
        if (shape == posture) return
        posture = shape
        organs.forEach { it.take(shape) }
        wakeAt(shape)
    }

    private fun wakeAt(posture: Posture) {
        wake?.cancel()
        val at = posture.wake ?: return
        wake = scope.launch {
            // 少しでも早く起きると、まだ何も起きていないことになる
            delay((at - clock.now()).coerceAtLeast(Duration.ZERO) + 1.milliseconds)
            feel(Event.Tick)
        }
    }
}
