package io.github.koyatofu.astr.body.brain

import io.github.koyatofu.astr.body.Nerve
import io.github.koyatofu.astr.body.Organ
import io.github.koyatofu.astr.mind.Ask
import io.github.koyatofu.astr.mind.Event
import io.github.koyatofu.astr.mind.KeyTrial
import io.github.koyatofu.astr.mind.KeyUse
import io.github.koyatofu.astr.mind.Posture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** 頭脳。形にある頼みごとを AI に送る。形から消えた頼みごとは、途中でもやめる。 */
class Brain(
    private val anthropic: Anthropic,
    private val nerve: Nerve,
    private val scope: CoroutineScope
) : Organ {
    private val asking = mutableMapOf<Ask, Job>()
    private var trying: Pair<KeyTrial, Job>? = null

    private var ready = false

    override fun take(posture: Posture) {
        if (posture.ready && !ready) anthropic.warmUp()
        ready = posture.ready
        (asking.keys - posture.thinking).forEach { asking.remove(it)?.cancel() }
        (posture.thinking - asking.keys).forEach { ask ->
            asking[ask] = scope.launch {
                anthropic.stream(ask.key, ask.request).collect {
                    nerve.feel(Event.Thought(ask.id, it))
                }
            }
        }
        val trial = posture.trial?.takeIf { it.use == KeyUse.CLAUDE }
        if (trial?.id != trying?.first?.id) {
            trying?.second?.cancel()
            trying = trial?.let {
                it to scope.launch {
                    nerve.feel(Event.KeyTried(it.id, anthropic.tryKey(it.key)))
                }
            }
        }
    }
}
