package io.github.koyatofu.astr.body.ear

import kotlin.math.pow

/**
 * 双子が話している横で、周りより大きい声の言葉だけを拾う。
 *
 * スピーカーから戻ってくる双子の声や、動画の音の大きさを、いつも覚え直している。それよりずっと大きい声だけを通す。
 * 大きさは会話をまたいで覚えておく。双子が話し始めるたびに、その声に驚かないように。
 * 値は、合成した声で試して決めた（docs/design/voice-wake.md）。
 */
internal class SideWatch {
    private val levels = ArrayDeque<Double>()
    private var usual = 0.0
    private var learned = 0
    private var loudFor = 0

    /** 少し前までに聞こえていた語。新しい語だけを取り出すために覚えておく。 */
    private val before = ArrayDeque<Heard>()

    private class Heard(val words: List<String>, val ended: Boolean)

    /** マイクを開け直した。周りの大きさは覚えたまま、聞きかけの言葉だけを忘れる。 */
    fun restart() {
        levels.clear()
        before.clear()
        loudFor = 0
    }

    /**
     * 0.1 秒ごとに呼ぶ。[text] は、前の区切りから今までに聞こえた言葉。[ended] なら、ここで区切れた。
     *
     * 大きな声が続いていれば、いちばん新しい言葉を返す。
     */
    fun hear(loudness: Double, text: String, ended: Boolean): String? {
        learn(loudness)
        val fresh = freshOf(text.split(' ').filter(String::isNotEmpty), ended)
        val loud = levels.takeLast(LOUD_WITHIN).max() >= RISE * maxOf(usual, LEAST)
        loudFor = if (loud && fresh.isNotEmpty()) loudFor + 1 else 0
        return fresh.joinToString(" ").takeIf { loudFor >= STEADY && learned >= LEARNING }
    }

    private fun learn(loudness: Double) {
        levels += loudness
        if (levels.size > REMEMBERED) levels.removeFirst()
        learned++
        // 今の声は、まだ「いつもの大きさ」に入れない
        val past = levels.dropLast(NOT_YET).sorted()
        val high = past.getOrElse((past.size * HIGH).toInt()) { 0.0 }
        usual = maxOf(high, usual * FADE)
    }

    private fun freshOf(words: List<String>, ended: Boolean): List<String> {
        val old = when {
            before.any { it.ended } -> emptyList()
            before.size < FRESH -> emptyList()
            else -> before.first().words
        }
        before += Heard(words, ended)
        if (before.size > FRESH) before.removeFirst()
        return words.drop(old.zip(words).takeWhile { (a, b) -> a == b }.size)
    }

    // 1 つが 0.1 秒の音
    private companion object {
        const val REMEMBERED = 30
        const val NOT_YET = 7
        const val LOUD_WITHIN = 14
        const val FRESH = 12
        const val STEADY = 3

        /** はじめて聞くときは、この間は周りの大きさを覚えるだけにする。 */
        const val LEARNING = 40

        /** いつもの大きさの何倍で、話しかけられたとみなすか。 */
        const val RISE = 2.0

        /** 静かな部屋でも、これより小さい音をいつもの大きさとはみなさない。 */
        const val LEAST = 60.0

        /** いつもの大きさは、よく出る大きい方で見る。 */
        const val HIGH = 0.9

        /** 音がやんだら、20 秒で半分まで忘れる。 */
        val FADE = 0.5.pow(0.1 / 20)
    }
}
