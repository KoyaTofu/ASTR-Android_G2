package io.github.koyatofu.astr.body

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Bundle
import io.github.koyatofu.astr.body.ear.EarModel
import io.github.koyatofu.astr.body.ear.TalkEar
import io.github.koyatofu.astr.body.place.Whereabouts
import io.github.koyatofu.astr.body.time.AlarmClock
import io.github.koyatofu.astr.mind.Event
import io.github.koyatofu.astr.mind.Senses
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** 感覚。周りの様子が変わったら、心に伝える。 */
class Feelers(
    private val app: Application,
    private val alarms: AlarmClock,
    private val whereabouts: Whereabouts,
    private val talkEar: TalkEar,
    private val earModel: EarModel,
    private val nerve: Nerve,
    private val scope: CoroutineScope
) {
    private val network = app.getSystemService(ConnectivityManager::class.java)
    private var screens = 0

    /** ASTR の画面が見えているか。 */
    val visible: Boolean get() = screens > 0

    /** 目覚めたときの様子。 */
    fun now() = Senses(
        online = network.activeNetwork?.let(network::getNetworkCapabilities).isOnline(),
        micAllowed = micAllowed(),
        exactAlarmAllowed = alarms.canBeExact(),
        visible = visible,
        place = whereabouts.access()
    )

    fun start() {
        network.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                val online = caps.isOnline()
                nerve.feel(Event.Sensed { it.copy(online = online) })
            }

            override fun onLost(network: Network) =
                nerve.feel(Event.Sensed { it.copy(online = false) })
        })
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                screens++
                feelAgain()
            }

            // 権限の窓などは、画面を閉じずに重なって出る。戻ってきたら確かめ直す
            override fun onActivityResumed(activity: Activity) = feelAgain()

            override fun onActivityStopped(activity: Activity) {
                screens--
                feelAgain()
            }

            override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
        scope.launch {
            val ready = earModel.prepare()
            nerve.feel(Event.Sensed { it.copy(nameEar = ready) })
        }
        feelHearing()
    }

    /** 権限や時計は、いつの間にか変わる。画面が動くたびと、OS の知らせのたびに確かめる。 */
    fun feelAgain() {
        val mic = micAllowed()
        val exact = alarms.canBeExact()
        val seen = visible
        val place = whereabouts.access()
        nerve.feel(
            Event.Sensed {
                it.copy(
                    micAllowed = mic,
                    exactAlarmAllowed = exact,
                    visible = seen,
                    place = place
                )
            }
        )
        nerve.feel(Event.ZoneMoved(ZoneId.systemDefault()))
    }

    private fun feelHearing() {
        scope.launch {
            val hearing = talkEar.hearing()
            nerve.feel(Event.Sensed { it.copy(hearing = hearing) })
        }
    }

    private fun micAllowed() = (app as Context).checkSelfPermission(
        Manifest.permission.RECORD_AUDIO
    ) == PackageManager.PERMISSION_GRANTED

    // OS がインターネットに届くと確かめた接続だけを、つながっているとみなす
    private fun NetworkCapabilities?.isOnline() = this != null &&
        hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
        hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
}
