package io.github.koyatofu.astr.body.ear

import kotlin.math.sqrt

/**
 * 音がしている間だけ、認識に渡す。静かな間は重い計算をせず、電池を使わない。
 *
 * 話し始めが欠けないように、直前の少しの音も渡す。言い終わりが分かるように、静かになった後も少し渡す。
 */
internal class VoiceGate {
    private val before = ArrayDeque<ShortArray>()
    private var floor = START_FLOOR
    private var left = 0

    /** 認識に渡す音。渡すものがなければ空。 */
    fun pass(chunk: ShortArray): List<ShortArray> {
        val loudness = loudnessOf(chunk)
        val voiced = loudness > maxOf(floor * RISE, LEAST)
        // 周りの静かさに合わせる。下がるのは速く、上がるのはゆっくり
        floor += (loudness - floor) * if (loudness < floor) FALL_RATE else RISE_RATE
        if (voiced) left = TAIL
        if (left > 0) {
            left--
            return (before + listOf(chunk)).also { before.clear() }
        }
        before += chunk
        if (before.size > HEAD) before.removeFirst()
        return emptyList()
    }

    private fun loudnessOf(chunk: ShortArray): Double {
        if (chunk.isEmpty()) return 0.0
        return sqrt(chunk.sumOf { it.toDouble() * it } / chunk.size)
    }

    private companion object {
        const val START_FLOOR = 100.0

        /** 周りの静かさの何倍で、音がしたとみなすか。 */
        const val RISE = 1.8

        /** これより小さい音は、いつも静かとみなす。 */
        const val LEAST = 60.0
        const val FALL_RATE = 0.3
        const val RISE_RATE = 0.01

        /** 1 つが 0.1 秒の音なので、前に 0.5 秒、後に 1.5 秒。 */
        const val HEAD = 5
        const val TAIL = 15
    }
}
