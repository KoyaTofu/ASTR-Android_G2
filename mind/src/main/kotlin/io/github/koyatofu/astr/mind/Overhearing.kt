package io.github.koyatofu.astr.mind

/** 話しかけられたとみなす、自分の言葉ではない文字の数。 */
private const val LEAST = 3

/** 聞こえたもののうち、自分の言葉ではないものの割合。これより低ければ、自分の声の聞き違いとみなす。 */
private const val SHARE = 0.6

/** これより長い語は、1 つだけで自分の言葉だと分かる。 */
private const val LONG = 3

/** 相づち。これだけなら、止まらずに話し続ける。 */
private val NODS = setOf(
    "うん", "はい", "ええ", "へえ", "へー", "ほう", "そう", "なるほど", "おー", "ふーん",
    "そうなんだ", "なるほどね", "確かに", "そうだね", "そうそう", "いいね", "ね", "ねー", "あー", "えー"
)

/**
 * 横で聞こえた言葉が、双子に話しかけたものなら、その言葉を返す。
 *
 * [own] は、双子が今言っていることと、少し前に言ったこと。スピーカーから出た自分の声に、返事をしないようにする。
 */
internal fun spokenTo(heard: String, own: String): String? {
    val words = heard.split(' ').filter(String::isNotEmpty)
    val text = words.joinToString("")
    if (text in NODS) return null
    val strange = words.filterIndexed { i, _ -> !isOwn(words, i, own) }.sumOf { it.length }
    return text.takeIf { strange >= LEAST && strange >= text.length * SHARE }
}

// 「それ」「今」のような短い語はどこにでも出るので、隣の語とつながっているときだけ、自分の言葉とみなす
private fun isOwn(words: List<String>, at: Int, own: String): Boolean {
    val word = words[at]
    return when {
        word !in own -> false

        word.length >= LONG || words.size == 1 -> true

        else -> listOfNotNull(
            words.getOrNull(at - 1)?.let { it + word },
            words.getOrNull(at + 1)?.let { word + it }
        ).any { it in own }
    }
}

/** 耳に渡す、出てきそうな言葉の数。 */
private const val HINTS = 50
private const val RECENT = 20
private val KATAKANA = Regex("[ァ-ヴー]{3,}")

/** 名前や、話に出ているカタカナの言葉。「リズム」が「理住む」に化けるのを減らす。 */
internal fun World.hints(): List<String> {
    val names =
        listOfNotNull(self.twin.name, self.twin.callMe) + self.timers.mapNotNull { it.label }
    val talk = days[openDay]?.lines.orEmpty().takeLast(RECENT).asReversed().map { it.text }
    val words = (talk + self.memories.map { "${it.heading} ${it.text}" })
        .flatMap { text -> KATAKANA.findAll(text).map { it.value } }
    return (names + words).distinct().take(HINTS)
}
