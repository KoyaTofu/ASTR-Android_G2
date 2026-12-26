package io.github.koyatofu.astr.mind

private const val ENDS = "。！？!?\n"

/** 「、」で区切ってよい、出だしの長さ。短すぎると、ぶつ切りに聞こえる。 */
private const val OPENING_LENGTH = 5
private const val CLOSERS = "」』）)】"

/**
 * AI が道具を呼ぶつもりで、返事の文に書いてしまった印の出だし。
 *
 * 考えさせずに早く答えさせると、まれに起きる。道具は動いておらず、読んで聞かせる中身でもない。
 */
private val LEAK = Regex(
    "</?(antml:)?(function_calls|function_results|invoke|parameter|" +
        "tool_use|tool_call|tool_result|thinking)\\b"
)

/** 印が混じっていたら、その前までの文。混じっていなければ null。 */
internal fun beforeLeak(text: String): String? =
    LEAK.find(text)?.let { text.substring(0, it.range.first).trimEnd() }

private val KEPT = Regex(
    "覚え(た(よ|から|ので|わ|。|！|!|$)|ました|(てお|と)(くね|くよ|く。|く！|きます|いた))"
)

/** 「覚えた」と言い切っているか。「覚えた？」のような問いかけは入れない。 */
internal fun saysKept(text: String): Boolean = KEPT.containsMatchIn(text)

/** 文の中のリンク。画面も、同じ見分け方で押せるようにする。 */
val WEB_LINK = Regex("https?://[A-Za-z0-9_./?=&%#~:+@!$,;*-]*[A-Za-z0-9_/=&%#~+-]")
private val APP_NAME = Regex("(?<![A-Za-z])ASTR(?![A-Za-z])")
private val MARKS = Regex("[*_`#>|]+|^\\s*[-・]\\s+")

/**
 * 届いた文字を、区切れた文と、まだ文になっていない残りに分ける。つなげると元の文字になる。
 *
 * [opening] なら、最初の 1 つだけは「、」でも区切る。早く声を出すため。
 * 終わりの印の後に閉じ括弧が続くことがあるので、1 文字先を見る。
 */
internal fun splitSentences(text: String, opening: Boolean = false): Pair<List<String>, String> {
    val sentences = mutableListOf<String>()
    var start = 0
    for (i in 1 until text.length) {
        val ended = text[i - 1] in ENDS || (text[i - 1] in CLOSERS && closes(text, i))
        val goesOn = inLink(text, i) || text[i] in ENDS || text[i] in CLOSERS
        val breath = opening && sentences.isEmpty() && i >= OPENING_LENGTH && text[i - 1] == '、'
        if ((ended || breath) && !goesOn && i > start) {
            sentences += text.substring(start, i)
            start = i
        }
    }
    return sentences to text.substring(start)
}

// 半角の「?」や「!」のすぐ後に半角の文字が続くのは、URL などの途中
private fun inLink(text: String, next: Int) = text[next - 1] in "!?" && text[next] in '!'..'~'

// 閉じ括弧の前が文の終わりか（「〜です。」 の形）
private fun closes(text: String, end: Int): Boolean {
    val before = text.substring(0, end).trimEnd { it in CLOSERS }
    return before.isNotEmpty() && before.last() in ENDS
}

/** 声に出す形。記号は読まず、読むものがなければ null。 */
internal fun spokenForm(sentence: String): String? = sentence
    .replace(WEB_LINK, "リンク")
    .replace(APP_NAME, "アスター")
    .replace(MARKS, "")
    .trim()
    .takeIf { text -> text.any(Char::isLetterOrDigit) }
