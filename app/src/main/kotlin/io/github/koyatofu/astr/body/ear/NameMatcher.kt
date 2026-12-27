package io.github.koyatofu.astr.body.ear

/** 名前を聞く耳に聞こえた 1 語。時刻は、耳を開けてからの秒。 */
data class HeardWord(val text: String, val start: Double, val end: Double, val sureness: Double)

/**
 * 聞こえた語の並びに、覚えた呼び方があるか。
 *
 * 前後が静かなら、名前だけを呼んだとみなして、少しあいまいでも応える。
 * 動画の声などに混じっているときは、はっきり聞こえたときだけ応える。
 * 値は、合成した声で試して決めた（docs/design/voice-wake.md）。
 */
internal fun calls(words: List<HeardWord>, samples: Set<String>, heardUntil: Double): Boolean =
    samples.any { sample ->
        val name = sample.split(' ').filter(String::isNotEmpty)
        words.windowed(name.size.coerceAtLeast(1)).withIndex().any { (i, found) ->
            if (found.map { it.text } != name) return@any false
            val before = found.first().start - (words.getOrNull(i - 1)?.end ?: -QUIET_BEFORE)
            val after = (words.getOrNull(i + name.size)?.start ?: heardUntil) - found.last().end
            val alone = before >= QUIET_BEFORE && after >= QUIET_AFTER
            found.all { it.sureness >= if (alone) SURE_ALONE else SURE_AMONG }
        }
    }

private const val QUIET_BEFORE = 0.2
private const val QUIET_AFTER = 0.3
private const val SURE_ALONE = 0.7
private const val SURE_AMONG = 0.95
