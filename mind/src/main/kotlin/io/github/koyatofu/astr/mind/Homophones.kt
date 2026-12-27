package io.github.koyatofu.astr.mind

/** 直せる言葉の長さ。長い文を丸ごと書き換えられないようにする。 */
private const val WORD_LENGTH = 20

/** 漢字 1 字や数字 1 字の読みの長さ。 */
private const val KANJI_READING = 5

/** 直す先にする、さかのぼってよい発言の数。 */
private const val REACH = 3

/**
 * 声の発言の誤字を直す。双子が頼むので、読みが同じで、聞こえた字が本当にあるときだけ直す。
 *
 * 聞こえたままの文は、[Line.heard] に残す。
 */
internal fun Moment.fixHearing(fix: Wish.FixHearing): Answer {
    val same = readsAs(fix.heard, fix.reading) && readsAs(fix.meant, fix.reading)
    if (fix.heard == fix.meant || !same) return refused("読みが違う")
    val reply = w.reply ?: return refused("返事の中でだけ直せる")
    val line = w.days[reply.day]?.lines.orEmpty()
        .filter { it.speaker == Speaker.USER && it.id <= (reply.answering?.lineId ?: 0) }
        .takeLast(REACH)
        .lastOrNull { it.input == InputKind.VOICE && fix.heard in it.text }
        ?: return refused("その字の入った、声の発言がない")
    val fixed = line.copy(
        text = line.text.replace(fix.heard, fix.meant),
        heard = line.heard ?: line.text
    )
    changeDay(reply.day) { copy(lines = lines.map { if (it.id == line.id) fixed else it }) }
    return Answer.Done
}

/**
 * [word] を [reading] と読めるか。かなはそのとおりに、漢字と数字と英字は何文字かのかなとして照らす。
 *
 * 漢字の辞書は持たないので、漢字だけの言葉では、読みの長さしか確かめられない。
 */
internal fun readsAs(word: String, reading: String): Boolean {
    val sound = reading.map(::toSound)
    if (word.isBlank() || word.length > WORD_LENGTH || sound.size > WORD_LENGTH * 2) return false
    if (sound.any { it !in 'ぁ'..'ゖ' && it != 'ー' }) return false
    // [word] の頭から 1 字ずつ進め、読みのどこまで来られるかを持って回る
    val ends = word.fold(setOf(0)) { places, letter ->
        val kana = toSound(letter)
        when {
            kana in 'ぁ'..'ゖ' || kana == 'ー' -> places.filter {
                val next = sound.getOrNull(it)
                next == kana || (next != null && 'ー' in setOf(kana, next))
            }.map { it + 1 }.toSet()

            letter.isLetterOrDigit() || letter == '々' ->
                places.flatMap { it + 1..it + KANJI_READING }.toSet()

            // 記号は読まない
            else -> places
        }
    }
    return sound.size in ends
}

/** カタカナをひらがなにし、同じ音の書き方をそろえる。 */
private fun toSound(letter: Char): Char =
    when (val kana = if (letter in 'ァ'..'ヶ') letter - ('ァ' - 'ぁ') else letter) {
        'ぢ' -> 'じ'
        'づ' -> 'ず'
        'を' -> 'お'
        else -> kana
    }
