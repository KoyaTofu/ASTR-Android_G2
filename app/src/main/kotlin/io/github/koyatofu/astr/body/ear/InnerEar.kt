package io.github.koyatofu.astr.body.ear

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import io.github.koyatofu.astr.mind.Sound
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.vosk.Recognizer

/** 端末の中だけで聞く耳。名前と、双子の話への割り込みを聞く。録音も送信もしない。 */
class InnerEar(private val context: Context, private val model: EarModel) : InnerHearing {
    private val side = SideWatch()

    /** 名前を呼ばれるまで聞く。マイクが使えなければ例外を投げる。 */
    override suspend fun waitForName(samples: Set<String>): Unit = withContext(Dispatchers.IO) {
        // 覚えた呼び方の語と「それ以外」だけを聞き分ける。何でも文字にするより、ずっと軽くて確か
        val grammar = buildJsonArray {
            samples.forEach { add(JsonPrimitive(it)) }
            add(JsonPrimitive("[unk]"))
        }
        Recognizer(model.load(), RATE.toFloat(), grammar.toString()).use { recognizer ->
            recognizer.setWords(true)
            var heardUntil = 0.0
            listenToVoices { chunk ->
                heardUntil += chunk.size / RATE.toDouble()
                val ended = recognizer.acceptWaveForm(chunk, chunk.size)
                ended && calls(wordsOf(recognizer.result), samples, heardUntil)
            }
        }
    }

    /** 名前の練習。1 回呼ばれるたびに、どう聞こえたかを [emit] に渡す。止められるまで続ける。 */
    override suspend fun practice(emit: (Sound) -> Unit): Unit = withContext(Dispatchers.IO) {
        Recognizer(model.load(), RATE.toFloat()).use { recognizer ->
            listenToVoices { chunk ->
                if (recognizer.acceptWaveForm(chunk, chunk.size)) {
                    val text = textOf(recognizer.result, "text")
                    if (text.isNotEmpty()) emit(Sound.Sample(text))
                }
                false
            }
        }
    }

    /** 双子が話している横で聞く。止められるまで続ける。 */
    override suspend fun overhear(emit: (Sound) -> Unit): Unit = withContext(Dispatchers.IO) {
        Recognizer(model.load(), RATE.toFloat()).use { recognizer ->
            side.restart()
            // 双子の声や動画の音を差し引く働きは、通話用の録り方でいちばんよく効く
            listen(MediaRecorder.AudioSource.VOICE_COMMUNICATION) { chunk ->
                val ended = recognizer.acceptWaveForm(chunk, chunk.size)
                val text = if (ended) {
                    textOf(recognizer.result, "text")
                } else {
                    textOf(recognizer.partialResult, "partial")
                }
                side.hear(loudnessOf(chunk), text, ended)?.let { emit(Sound.Overheard(it)) }
                false
            }
        }
    }

    /** 音がしている間だけ聞く。 */
    private suspend fun listenToVoices(done: (ShortArray) -> Boolean) {
        val gate = VoiceGate()
        listen(MediaRecorder.AudioSource.VOICE_RECOGNITION) { gate.pass(it).any(done) }
    }

    /** マイクを開け、[done] が true を返すか、止められるまで聞く。必ずマイクを手放して終わる。 */
    @SuppressLint("MissingPermission")
    private suspend fun listen(source: Int, done: (ShortArray) -> Boolean) {
        val granted = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) throw IOException("マイクの権限がない")
        // モデルを読んでいる間に止められていたら、マイクを開けない
        currentCoroutineContext().ensureActive()
        val least = AudioRecord.getMinBufferSize(RATE, CHANNEL, ENCODING)
        val record = AudioRecord(
            source,
            RATE,
            CHANNEL,
            ENCODING,
            maxOf(least, RATE * 2)
        )
        // スマホ自身が鳴らしている動画やゲームの音を、できる機種では差し引く
        var echo: AcousticEchoCanceler? = null
        try {
            if (record.state != AudioRecord.STATE_INITIALIZED) throw IOException("マイクを開けない")
            if (AcousticEchoCanceler.isAvailable()) {
                echo = AcousticEchoCanceler.create(record.audioSessionId)?.apply { enabled = true }
            }
            record.startRecording()
            val buffer = ShortArray(CHUNK)
            while (currentCoroutineContext().isActive) {
                val count = record.read(buffer, 0, CHUNK)
                if (count < 0) throw IOException("マイクから読めない: $count")
                if (done(buffer.copyOf(count))) return
            }
        } finally {
            echo?.release()
            record.release()
        }
    }

    private companion object {
        const val RATE = 16_000
        const val CHUNK = RATE / 10
        const val CHANNEL = AudioFormat.CHANNEL_IN_MONO
        const val ENCODING = AudioFormat.ENCODING_PCM_16BIT

        fun textOf(result: String, key: String): String =
            Json.parseToJsonElement(result).jsonObject[key]?.jsonPrimitive?.content.orEmpty()

        fun wordsOf(result: String): List<HeardWord> {
            val words = Json.parseToJsonElement(result).jsonObject["result"] as? JsonArray
            return words.orEmpty().map { it as JsonObject }.map {
                HeardWord(
                    text = it.getValue("word").jsonPrimitive.content,
                    start = it.getValue("start").jsonPrimitive.double,
                    end = it.getValue("end").jsonPrimitive.double,
                    sureness = it.getValue("conf").jsonPrimitive.double
                )
            }
        }
    }
}
