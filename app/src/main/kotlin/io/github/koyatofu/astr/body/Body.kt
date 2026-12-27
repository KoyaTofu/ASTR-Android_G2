package io.github.koyatofu.astr.body

import android.app.Application
import io.github.koyatofu.astr.body.brain.Anthropic
import io.github.koyatofu.astr.body.brain.Brain
import io.github.koyatofu.astr.body.ear.EarModel
import io.github.koyatofu.astr.body.ear.EarOrgan
import io.github.koyatofu.astr.body.ear.InnerEar
import io.github.koyatofu.astr.body.ear.TalkEar
import io.github.koyatofu.astr.body.mouth.Manners
import io.github.koyatofu.astr.body.mouth.Mouth
import io.github.koyatofu.astr.body.mouth.Speech
import io.github.koyatofu.astr.body.notify.Notes
import io.github.koyatofu.astr.body.place.AppBadge
import io.github.koyatofu.astr.body.place.Places
import io.github.koyatofu.astr.body.place.Scout
import io.github.koyatofu.astr.body.place.Whereabouts
import io.github.koyatofu.astr.body.shelf.KeystoreLock
import io.github.koyatofu.astr.body.shelf.Lock
import io.github.koyatofu.astr.body.shelf.Shelf
import io.github.koyatofu.astr.body.standing.Footing
import io.github.koyatofu.astr.body.time.AlarmClock
import io.github.koyatofu.astr.body.time.Bell
import io.github.koyatofu.astr.mind.Event
import java.io.File
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlin.time.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

/**
 * 体。器官を組み立てて、心につなぐ。
 *
 * 器官を足すときは、ここに 1 行足す。ほかの器官も、心も、変えなくてよい。
 */
class Body(
    app: Application,
    lock: Lock = KeystoreLock(),
    aiUrl: String = AI_URL,
    placesUrl: String = PLACES_URL
) {
    /** 体の中のことは、どれもメインスレッドで 1 つずつ起きる。重い仕事だけを外に出す。 */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val soma = Soma(scope, Clock.System, Dispatchers.Default)

    val notes = Notes(app, Clock.System)
    val alarms = AlarmClock(app)
    private val bell = Bell(app, notes, alarms::canBeExact)
    private val earModel = EarModel(app)
    private val talkEar = TalkEar(app)
    private val whereabouts = Whereabouts(app)
    val feelers = Feelers(app, alarms, whereabouts, talkEar, earModel, soma, scope)
    val footing = Footing(app, notes, feelers::visible)
    private val shelf = Shelf(
        File(app.filesDir, "shelf"),
        lock,
        soma,
        scope,
        Dispatchers.IO.limitedParallelism(1)
    )

    /**
     * 締め切りは心が持つので、ここの時間切れは止まったときの歯止めだけにする。
     * 自動の再試行は、締め切りの中に収まらないので切る。
     */
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .build()

    /** 閉じるものと足場を先に、時間のかかるものを後に置く。 */
    private val organs = listOf(
        EarOrgan(talkEar, InnerEar(app, earModel), soma, scope),
        Mouth(app, Speech(app), soma, scope),
        Manners(app),
        footing,
        bell,
        alarms,
        notes,
        shelf,
        Brain(Anthropic(http, aiUrl.toHttpUrl()), soma, scope),
        Scout(whereabouts, Places(http, placesUrl.toHttpUrl(), AppBadge.of(app)), soma, scope)
    )

    fun wakeUp() {
        feelers.start()
        soma.start(organs) {
            val found = shelf.self()
            Event.Born(ZoneId.systemDefault(), feelers.now(), found.text, found.lost)
        }
        scope.launch { soma.feel(Event.Recalled(shelf.others())) }
    }

    private companion object {
        const val AI_URL = "https://api.anthropic.com/"
        const val PLACES_URL = "https://places.googleapis.com/"
    }
}
