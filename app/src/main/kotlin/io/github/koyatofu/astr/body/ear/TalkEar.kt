package io.github.koyatofu.astr.body.ear

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.annotation.RequiresApi
import io.github.koyatofu.astr.mind.Ear
import io.github.koyatofu.astr.mind.EarProblem
import io.github.koyatofu.astr.mind.Hearing
import io.github.koyatofu.astr.mind.Sound
import kotlin.coroutines.resume
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 話を聞く耳。OS の音声認識で聞く。声は OS が直接受け取り、このアプリには文字だけが届く。
 *
 * SpeechRecognizer はメインスレッドからしか触れないので、どれもメインスレッドで呼ぶこと。
 */
class TalkEar(private val context: Context) : TalkHearing {
    private val audio = context.getSystemService(AudioManager::class.java)

    /** 端末の中だけではできないと、1 度分かったか。アプリが動いている間は覚えておく。 */
    private var insideFailed = false

    /** 訳の分からない失敗が、続けて何回あったか。1 回なら一時的なものとみなす。 */
    private var oddErrors = 0

    /** 声を文字にする力を調べる。 */
    suspend fun hearing(): Hearing {
        val outside = SpeechRecognizer.isRecognitionAvailable(context)
        val inside = when {
            !canStayInside() -> false
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU -> true
            else -> withTimeoutOrNull(SUPPORT_LIMIT) { japaneseInside() } != false
        }
        return when {
            inside -> Hearing.INSIDE
            outside -> Hearing.OUTSIDE_ONLY
            else -> Hearing.NONE
        }
    }

    // 端末の中だけで認識する係を使えるか。普通の係は、頼み方によらず声を外に送ることがある
    private fun canStayInside() = !insideFailed &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

    /** 日本語のデータが端末にあるか。分からなければ null。 */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private suspend fun japaneseInside(): Boolean? {
        val recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        try {
            return suspendCancellableCoroutine { waiting ->
                recognizer.checkRecognitionSupport(
                    REQUEST,
                    context.mainExecutor,
                    object : RecognitionSupportCallback {
                        override fun onSupportResult(support: RecognitionSupport) = waiting.resume(
                            support.installedOnDeviceLanguages.any { it.startsWith("ja") }
                        )

                        override fun onError(error: Int) = waiting.resume(null)
                    }
                )
            }
        } finally {
            recognizer.destroy()
        }
    }

    /** 1 回分を聞く。途中の文字は [partial] に渡し、最後のものを返す。必ずマイクを手放して終わる。 */
    override suspend fun listen(ear: Ear.Open, partial: (Sound) -> Unit): Sound {
        val outside = ear.outside
        if (audio.mode == AudioManager.MODE_IN_CALL ||
            audio.mode == AudioManager.MODE_IN_COMMUNICATION
        ) {
            return Sound.Trouble(EarProblem.UNAVAILABLE)
        }
        val inside = canStayInside()
        if (!inside) problemOutside(outside)?.let { return Sound.Trouble(it) }
        val recognizer = if (inside) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        } else {
            SpeechRecognizer.createSpeechRecognizer(context)
        }
        val last = CompletableDeferred<Sound>()
        val watch = EndWatch()
        fun now() = SystemClock.elapsedRealtime().milliseconds
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onPartialResults(partialResults: Bundle?) {
                textOf(partialResults)?.let {
                    watch.word(it, now())
                    partial(Sound.Partial(it))
                }
            }

            override fun onResults(results: Bundle?) {
                oddErrors = 0
                val text = textOf(results)
                last.complete(
                    text?.let { Sound.Utterance(it, watch.quietFor(now())) } ?: Sound.Silence
                )
            }

            override fun onError(error: Int) {
                last.complete(soundOf(error, inside, outside))
            }

            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = watch.loudness(rmsdB, now())
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })
        try {
            recognizer.startListening(
                Intent(REQUEST).putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, inside).apply {
                    // 手がかりは記憶から作るので、声を外に送る係には渡さない
                    if (inside && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        putStringArrayListExtra(
                            RecognizerIntent.EXTRA_BIASING_STRINGS,
                            ArrayList(ear.hints)
                        )
                    }
                }
            )
            // 言い終わったと OS が決めるのを待たず、こちらで先に気づけたら終わりにする
            while (true) {
                withTimeoutOrNull(WATCH_GAP) { last.await() }?.let { return it }
                if (watch.ended(now())) break
            }
            recognizer.stopListening()
            return last.await()
        } catch (_: SecurityException) {
            // 確かめてから始めるまでの間に、権限が外された
            return Sound.Trouble(EarProblem.PERMISSION)
        } finally {
            recognizer.cancel()
            recognizer.destroy()
        }
    }

    private fun problemOutside(allowed: Boolean): EarProblem? = when {
        !SpeechRecognizer.isRecognitionAvailable(context) -> EarProblem.UNAVAILABLE
        !allowed -> EarProblem.LEAVES_DEVICE
        else -> null
    }

    private fun textOf(results: Bundle?): String? = results
        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
        ?.firstOrNull()
        ?.takeIf(String::isNotBlank)

    private fun soundOf(error: Int, inside: Boolean, outside: Boolean): Sound = when (error) {
        // 何も聞き取れなかっただけ。前の 1 回が片付くまでの「使用中」も、少し待てば直る
        SpeechRecognizer.ERROR_NO_MATCH,
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> Sound.Silence

        // マイクの不調や、音声認識のアプリの側に権限がないとき。外に送っても直らない
        SpeechRecognizer.ERROR_AUDIO,
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> Sound.Trouble(EarProblem.UNAVAILABLE)

        // 日本語のデータがないなど。機種によって返る番号が違うので、ほかの失敗も、2 回続けば中ではできないとみなす
        else if inside -> {
            oddErrors++
            if (error in NOT_INSIDE || oddErrors >= ODD_LIMIT) insideFailed = true
            if (insideFailed) {
                problemOutside(outside)?.let(Sound::Trouble) ?: Sound.Silence
            } else {
                Sound.Silence
            }
        }

        else -> Sound.Trouble(EarProblem.UNAVAILABLE)
    }

    private companion object {
        val REQUEST: Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ja-JP")
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)

        /** 端末の中だけでは、はっきりできないと分かる失敗。 */
        val NOT_INSIDE = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            setOf(
                SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
                SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE
            )
        } else {
            emptySet()
        }
        const val ODD_LIMIT = 2
        val WATCH_GAP = 100.milliseconds

        /** 端末に日本語のデータがあるかを、OS に聞く締め切り。 */
        val SUPPORT_LIMIT = 3.seconds
    }
}
