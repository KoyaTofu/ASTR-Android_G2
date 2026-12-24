package io.github.koyatofu.astr.body.place

import io.github.koyatofu.astr.body.Nerve
import io.github.koyatofu.astr.body.Organ
import io.github.koyatofu.astr.mind.Errand
import io.github.koyatofu.astr.mind.Event
import io.github.koyatofu.astr.mind.Finding
import io.github.koyatofu.astr.mind.KeyTrial
import io.github.koyatofu.astr.mind.KeyUse
import io.github.koyatofu.astr.mind.Loss
import io.github.koyatofu.astr.mind.PlaceAccess
import io.github.koyatofu.astr.mind.Posture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** 使い走り。形にある用足しに出て、見てきたことを心に返す。形から消えた用足しは、途中でもやめる。 */
class Scout(
    private val whereabouts: Whereabouts,
    private val places: Places,
    private val nerve: Nerve,
    private val scope: CoroutineScope
) : Organ {
    private val out = mutableMapOf<Errand, Job>()
    private var trying: Pair<KeyTrial, Job>? = null

    override fun take(posture: Posture) {
        (out.keys - posture.errands).forEach { out.remove(it)?.cancel() }
        (posture.errands - out.keys).forEach { errand ->
            out[errand] = scope.launch { nerve.feel(Event.Returned(errand.id, run(errand))) }
        }
        val trial = posture.trial?.takeIf { it.use == KeyUse.SHOPS }
        if (trial?.id != trying?.first?.id) {
            trying?.second?.cancel()
            trying = trial?.let {
                it to scope.launch { nerve.feel(Event.KeyTried(it.id, places.tryKey(it.key))) }
            }
        }
    }

    private suspend fun run(errand: Errand): Finding {
        val access = whereabouts.access()
        if (access == PlaceAccess.NONE) return Finding.Lost(Loss.NOT_ALLOWED)
        val here = whereabouts.here(exact = errand is Errand.Shops)
            ?: return Finding.Lost(Loss.NOWHERE)
        return when (errand) {
            is Errand.Area ->
                whereabouts.areaName(here)?.let(Finding::Area) ?: Finding.Lost(Loss.NO_NAME)

            is Errand.Shops ->
                places.near(here, errand.query, errand.key, rough = access == PlaceAccess.ROUGH)
        }
    }
}
