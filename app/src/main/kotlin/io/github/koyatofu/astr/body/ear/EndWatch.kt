package io.github.koyatofu.astr.body.ear

import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * 言い終わりに、早く気づく。
 *
 * 文字が増えなくなり、声の大きさも下がったまま [LIMIT] たったら、言い終わったとみなす。
 * 周りがうるさくて静けさが分からないときは何も言わず、OS の判定に任せる。
 */
internal class EndWatch {
    private var text = ""
    private var wordAt: Duration? = null
    private var loudAt: Duration? = null
    private var low = Float.MAX_VALUE
    private var high = -Float.MAX_VALUE

    fun word(text: String, now: Duration) {
        if (text == this.text) return
        this.text = text
        wordAt = now
    }

    fun loudness(level: Float, now: Duration) {
        low = minOf(low, level)
        high = maxOf(high, level)
        if (level > low + (high - low) * LOUD) loudAt = now
    }

    /** 声がやんでからの長さ。声の大きさが分からない機種では null。 */
    fun quietFor(now: Duration): Duration? = loudAt?.let { now - it }

    fun ended(now: Duration): Boolean {
        val word = wordAt ?: return false
        val quiet = quietFor(now) ?: return false
        return high - low >= CLEAR && quiet >= LIMIT && now - word >= LIMIT
    }

    private companion object {
        /** 短くすると、考えながら話す途中で切ってしまう。 */
        val LIMIT = 900.milliseconds

        /** いちばん静かな所と大きな所の間の、どこから声とみなすか。 */
        const val LOUD = 0.4f

        /** 声と静けさを見分けられるとみなす、大きさの差（dB）。 */
        const val CLEAR = 4f
    }
}
