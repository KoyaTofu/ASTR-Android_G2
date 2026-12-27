package io.github.koyatofu.astr.body

import io.github.koyatofu.astr.mind.Answer
import io.github.koyatofu.astr.mind.Event
import io.github.koyatofu.astr.mind.Posture
import io.github.koyatofu.astr.mind.Reflex
import io.github.koyatofu.astr.mind.Wish
import io.github.koyatofu.astr.mind.World
import io.github.koyatofu.astr.mind.live
import io.github.koyatofu.astr.mind.postureOf
import io.github.koyatofu.astr.mind.reflexOf
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 心と器官をつなぐ、ただ 1 つの輪。脊髄もここを通る。
 *
 * 出来事を 1 つずつ心に渡し、できた世界から姿勢を導き、全部の器官に見せる。
 * 反射のある出来事だけは、心に渡す前に、今の姿勢を曲げて器官に見せる。心が追いつくまで、曲げたままにする。
 *
 * [scope] は 1 つのスレッドで動くこと。[thinking] は別のスレッドにする。心が考え込んでも、体が止まらないように。
 */
class Soma(
    private val scope: CoroutineScope,
    private val clock: Clock,
    private val thinking: CoroutineDispatcher
) : Nerve {
    private class Signal(val event: Event) {
        val done = CompletableDeferred<World>()
    }

    private val signals = Channel<Signal>(Channel.UNLIMITED)
    private val _world = MutableStateFlow(World())
    private var organs = emptyList<Organ>()

    /** 心が決めた姿勢。 */
    private var wanted = Posture()

    /** 心がまだ追いついていない反射。起きた順。 */
    private val held = LinkedHashMap<Signal, Reflex>()

    /** 器官に最後に見せた姿勢。 */
    private var shown: Posture? = null
    private var wake: Job? = null

    /** 今の世界。画面は、これだけを見て描く。 */
    val world: StateFlow<World> = _world.asStateFlow()

    /** 目覚めて、動き始める。目覚める前に届いた出来事は、待たせておいて順に渡す。反射は、目覚める前でも起きる。 */
    fun start(organs: List<Organ>, birth: suspend () -> Event.Born) {
        this.organs = organs
        scope.launch {
            step(Signal(birth()))
            for (signal in signals) step(signal)
        }
    }

    /** 反射のある出来事（[reflexOf]）は、[scope] と同じスレッドから伝えること。ほかは、どこからでもよい。 */
    override fun feel(event: Event) {
        send(event)
    }

    private fun send(event: Event): Signal {
        val signal = Signal(event)
        reflexOf(event)?.let {
            held[signal] = it
            show()
        }
        signals.trySend(signal)
        return signal
    }

    /** 出来事を伝え、器官が次の形を受け取るまで待つ。 */
    suspend fun feelAndWait(event: Event): World = send(event).done.await()

    /** 利用者の望みを伝え、答えをもらう。画面を閉じても、伝えた望みは取り消されない。 */
    suspend fun wish(wish: Wish): Answer = feelAndWait(Event.Wished(wish)).answered!!.answer

    private suspend fun step(signal: Signal) {
        val (next, shape) = withContext(thinking) {
            val next = live(_world.value, signal.event, clock.now())
            next to postureOf(next)
        }
        _world.value = next
        // 心がこの出来事まで追いついたので、反射の分はもう要らない
        held -= signal
        // 時計が戻されると、早く起きてしまい、同じ時刻をもう一度頼むことになる
        if (shape.wake != wanted.wake || wake?.isActive != true) wakeAt(shape.wake)
        wanted = shape
        show()
        signal.done.complete(next)
    }

    private fun show() {
        val shape = held.values.fold(wanted) { shape, reflex -> reflex(shape) }
        if (shape == shown) return
        shown = shape
        organs.forEach { it.take(shape) }
    }

    private fun wakeAt(at: Instant?) {
        wake?.cancel()
        wake = at?.let {
            scope.launch {
                // 少しでも早く起きると、まだ何も起きていないことになる
                delay((it - clock.now()).coerceAtLeast(Duration.ZERO) + 1.milliseconds)
                feel(Event.Tick)
            }
        }
    }
}
