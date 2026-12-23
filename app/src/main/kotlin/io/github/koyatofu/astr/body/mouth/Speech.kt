package io.github.koyatofu.astr.body.mouth

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** OS の読み上げで話す。準備に失敗したら、次に話すときにもう一度準備する。 */
class Speech(private val context: Context) {
    private val preparing = Mutex()

    @Volatile
    private var engine: TextToSpeech? = null

    /** すぐ話せるように、先に準備しておく。 */
    suspend fun warmUp() {
        ready()
    }

    private suspend fun ready() = preparing.withLock { engine ?: prepare().also { engine = it } }

    /** 言い終えるまで待つ。声が出始めたら [began] を呼ぶ。声が出せなければ false。 */
    suspend fun speak(text: String, began: () -> Unit): Boolean {
        val tts = ready() ?: return false
        // 準備の間に止められていたら、声を出さない
        currentCoroutineContext().ensureActive()
        return suspendCancellableCoroutine { waiter ->
            val id = UUID.randomUUID().toString()
            fun finish(utterance: String, ok: Boolean) {
                if (utterance == id && waiter.isActive) waiter.resume(ok)
            }
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String) {
                    if (utteranceId == id) began()
                }

                override fun onDone(utteranceId: String) = finish(utteranceId, true)

                @Deprecated("OS が呼ぶので、残しておく")
                override fun onError(utteranceId: String) = finish(utteranceId, false)

                override fun onError(utteranceId: String, errorCode: Int) =
                    finish(utteranceId, false)
            })
            waiter.invokeOnCancellation { tts.stop() }
            if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) != TextToSpeech.SUCCESS) {
                // 読み上げのアプリとの接続が切れている。次に話すときに準備し直す
                engine = null
                tts.shutdown()
                finish(id, false)
            }
        }
    }

    private suspend fun prepare(): TextToSpeech? {
        val started = CompletableDeferred<Int>()
        val tts = TextToSpeech(context) { started.complete(it) }
        var ready = false
        try {
            ready = started.await() == TextToSpeech.SUCCESS &&
                tts.setLanguage(Locale.JAPAN) >= TextToSpeech.LANG_AVAILABLE
            if (ready) tts.setAudioAttributes(ASSISTANT_SOUND)
        } finally {
            if (!ready) tts.shutdown()
        }
        return tts.takeIf { ready }
    }
}
