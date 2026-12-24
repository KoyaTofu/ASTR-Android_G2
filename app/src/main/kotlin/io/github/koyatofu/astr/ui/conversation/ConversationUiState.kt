package io.github.koyatofu.astr.ui.conversation

import io.github.koyatofu.astr.mind.Activity
import io.github.koyatofu.astr.mind.BudgetNotice
import io.github.koyatofu.astr.mind.Day
import io.github.koyatofu.astr.mind.Failure
import io.github.koyatofu.astr.mind.Forgetting
import io.github.koyatofu.astr.mind.KeyStatus
import io.github.koyatofu.astr.mind.Line
import io.github.koyatofu.astr.mind.LineStatus
import io.github.koyatofu.astr.mind.Mode
import io.github.koyatofu.astr.mind.Notice
import io.github.koyatofu.astr.mind.Source
import io.github.koyatofu.astr.mind.Speaker
import io.github.koyatofu.astr.mind.TROUBLE_LIMIT
import io.github.koyatofu.astr.mind.Timer
import io.github.koyatofu.astr.mind.Twin
import io.github.koyatofu.astr.mind.World
import io.github.koyatofu.astr.mind.quietEndAt
import io.github.koyatofu.astr.mind.toClockText
import java.time.LocalDate
import java.util.Locale
import kotlin.time.Duration
import kotlin.time.Instant

/** API キーを確かめた結果の出し方。[REJECTED] のほかは、少したつと消える。 */
enum class KeyLine { CHECKING, USABLE, UNCHECKED, REJECTED }

/** 会話の画面の状態。 */
data class ConversationUiState(
    val activity: Activity = Activity.IDLE,
    /** 声の会話中か。 */
    val inVoice: Boolean = false,
    /** 聞き取っている途中の文字。 */
    val hearing: String? = null,
    val notice: Notice? = null,
    /** 続けて返事をもらえていない。 */
    val aiTrouble: Boolean = false,
    /** 名前と象徴を出すための、双子の設定。 */
    val twin: Twin = Twin(),
    /** マイクが開いている。名前を待っている間も含む。 */
    val microphoneInUse: Boolean = false,
    val budgetNotice: BudgetNotice? = null,
    /** 聞かないモード中の案内。 */
    val quiet: QuietBanner? = null,
    /** 聞かないモードを解除していいかを聞いている。 */
    val quietAsk: QuietAsk? = null,
    /** 保存してある API キーを確かめた結果。出すものがなければ null。 */
    val keyLine: KeyLine? = null,
    /** 声を端末の外に送ってよいかを聞いている。 */
    val askingVoice: Boolean = false,
    val timers: List<TimerRow> = emptyList(),
    /** 消していいかを聞いている記憶。 */
    val pendingForget: Forgetting? = null,
    /** ボタンが断られたときの言葉。 */
    val problem: String? = null,
    /** 「アラームとリマインダー」の権限を付けてもらう案内を出す。 */
    val needsExactAlarm: Boolean = false,
    /** 送っている最中。続けて押しても、2 回送らない。 */
    val sending: Boolean = false,
    /** 送れた文字。画面は、入力欄がこれと同じなら空にして、知らせる。 */
    val sentText: String? = null,
    val rows: List<ChatRow> = emptyList()
)

/** 会話の並びの 1 行。[key] は、並びの中で重ならない。 */
sealed interface ChatRow {
    val key: String

    /** 会話の日の変わり目。[date] が null なら、今日の始まり。 */
    data class DayStart(val date: LocalDate?) : ChatRow {
        override val key = "day:$date"
    }

    data class Talk(val bubble: Bubble) : ChatRow {
        override val key = "talk:${bubble.id}"
    }
}

/** 聞かないモード中の案内。[until] が null なら、解除するまで。[byTimetable] なら時間割の聞かない時間の中。 */
data class QuietBanner(val until: String?, val byTimetable: Boolean)

/** 解除の確認を出すきっかけ。 */
enum class QuietAsk {
    /** 時間割の聞かない時間の中で「解除」を押した。 */
    RELEASE,

    /** 聞かないモード中に「話す」を押した。解除したら話し始める。 */
    TALK
}

/** 動いているタイマー。[remaining] は残り時間で、鳴っていれば null。 */
data class TimerRow(val id: Long, val label: String?, val remaining: String?)

/** 吹き出し 1 つ。[text] が空なら、返事を待っている。 */
data class Bubble(
    val id: Long,
    val speaker: Speaker,
    val text: String,
    val canRetry: Boolean,
    val sources: List<Source> = emptyList()
)

/** 今日より前のやりとりを、さかのぼって見せる行の数。10 往復分。 */
private const val EARLIER_LINES = 20

/** 今日の会話と、その前のやりとりを並べる。前のやりとりがあるときだけ、日の変わり目を入れる。 */
internal fun World.chatRows(): List<ChatRow> {
    val today = openDay ?: today()
    val now = days[today]?.lines.orEmpty()
    val earlier = days.values.filter { it.date < today }.sortedBy(Day::date)
        .flatMap { day -> day.lines.map { day.date to it } }
        .filter { (_, line) -> line.status != LineStatus.PENDING }
        .takeLast(EARLIER_LINES)
    return buildList {
        earlier.groupBy({ it.first }, { it.second }).forEach { (date, lines) ->
            add(ChatRow.DayStart(date))
            lines.forEach { add(ChatRow.Talk(it.toBubble(it.text, canRetry = false))) }
        }
        if (isNotEmpty()) add(ChatRow.DayStart(null))
        now.forEach { line ->
            val text = reply?.takeIf { it.lineId == line.id }?.text ?: line.text
            val failed = line.status == LineStatus.FAILED && reply == null
            add(ChatRow.Talk(line.toBubble(text, canRetry = failed && line == now.last())))
        }
    }
}

private fun Line.toBubble(text: String, canRetry: Boolean) =
    Bubble(id, speaker, text, canRetry, sources)

internal fun World.quietBanner(): QuietBanner? {
    if (mode != Mode.QUIET) return null
    val end = self.timetable.quietEndAt(at, zone)
    return QuietBanner((end ?: self.quiet.until)?.toClockText(at, zone), byTimetable = end != null)
}

internal fun World.keyLine(): KeyLine? = when (val status = keyStatus) {
    // 入れ直しているキーの結果は、設定の画面で見せる
    KeyStatus.NotChecked -> KeyLine.CHECKING.takeIf { keyTrial?.saves == false }

    KeyStatus.Usable -> KeyLine.USABLE

    is KeyStatus.Unusable -> when {
        self.apiKey == null -> null
        status.cause == Failure.API_KEY_REJECTED -> KeyLine.REJECTED
        else -> KeyLine.UNCHECKED
    }
}

internal fun World.aiTrouble() = troubles >= TROUBLE_LIMIT

internal fun Timer.toRow(now: Instant, ringing: Boolean): TimerRow {
    val left = (dueAt - now).coerceAtLeast(Duration.ZERO)
    val remaining = left.toComponents { hours, minutes, seconds, _ ->
        val rest = "%02d:%02d".format(Locale.ROOT, minutes, seconds)
        if (hours > 0) "$hours:$rest" else rest
    }
    return TimerRow(id, label, remaining.takeIf { !ringing })
}
