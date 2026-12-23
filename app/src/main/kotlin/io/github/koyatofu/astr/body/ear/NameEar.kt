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

/** 名前だけを聞く耳。声は端末の中だけで聞き、録音も送信もしない。 */
class NameEar(private val context: Context, private val model: EarModel) : NameHearing {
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
            listen { chunk ->
                heardUntil += chunk.size / RATE.toDouble()
                val ended = recognizer.acceptWaveForm(chunk, chunk.size)
                ended && calls(wordsOf(recognizer.result), samples, heardUntil)
            }
        }
    }

    /** 名前の練習。1 回呼ばれるたびに、どう聞こえたかを [emit] に渡す。止められるまで続ける。 */
    override suspend fun practice(emit: (Sound) -> Unit): Unit = withContext(Dispatchers.IO) {
        Recognizer(model.load(), RATE.toFloat()).use { recognizer ->
            listen { chunk ->
                if (recognizer.acceptWaveForm(chunk, chunk.size)) {
                    val text = textOf(recognizer.result)
                    if (text.isNotEmpty()) emit(Sound.Sample(text))
                }
                false
            }
        }
    }

    /** マイクを開け、[done] が true を返すか、止められるまで聞く。必ずマイクを手放して終わる。 */
    @SuppressLint("MissingPermission")
    private suspend fun listen(done: (ShortArray) -> Boolean) {
        val granted = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) throw IOException("マイクの権限がない")
        // モデルを読んでいる間に止められていたら、マイクを開けない
        currentCoroutineContext().ensureActive()
        val least = AudioRecord.getMinBufferSize(RATE, CHANNEL, ENCODING)
        val record = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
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
            val gate = VoiceGate()
            val buffer = ShortArray(CHUNK)
            while (currentCoroutineContext().isActive) {
                val count = record.read(buffer, 0, CHUNK)
                if (count < 0) throw IOException("マイクから読めない: $count")
                if (gate.pass(buffer.copyOf(count)).any(done)) return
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

        fun textOf(result: String): String =
            Json.parseToJsonElement(result).jsonObject["text"]?.jsonPrimitive?.content.orEmpty()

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
