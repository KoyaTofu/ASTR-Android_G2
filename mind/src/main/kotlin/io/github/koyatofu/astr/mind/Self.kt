package io.github.koyatofu.astr.mind

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import kotlin.time.Instant
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** 眠っても残る自分。棚の 1 ページ（[SELF_PAGE]）に、まとめて暗号で置く。 */
@Serializable
data class Self(
    val nextId: Long = 1,
    val twin: Twin = Twin(),
    val setup: Setup = Setup(),
    val apiKey: ApiKey? = null,
    /** お店探し（Google の Places API）の API キー。 */
    val shopKey: ApiKey? = null,
    val voiceOutside: VoiceOutside = VoiceOutside.NOT_ASKED,
    val name: SpokenName = SpokenName(),
    val timetable: Timetable = Timetable(),
    val quiet: Quiet = Quiet(),
    val timers: List<Timer> = emptyList(),
    val memories: List<Memory> = emptyList(),
    val money: Money = Money()
)

/** 利用者が用意した API キー。ログや例外の文に出ないよう、文字にしても中身を出さない。 */
@JvmInline
@Serializable
value class ApiKey(val value: String) {
    val tail: String get() = value.takeLast(4)

    override fun toString() = "ApiKey(****)"
}

/** 双子の名前、話し方、性格。決めていないものは null か [Politeness.NONE]。 */
@Serializable
data class Twin(
    val name: String? = null,
    val color: TwinColor = TwinColor.WHITE,
    val shape: TwinShape = TwinShape.CIRCLE,
    val politeness: Politeness = Politeness.NONE,
    val dialect: String? = null,
    /** 双子が利用者を呼ぶ呼び方。 */
    val callMe: String? = null,
    /** 返し方の好み。1 つの文で持つ。 */
    val replyNote: String? = null,
    val answers: PersonalityAnswers = PersonalityAnswers(),
    /** 性格の土台。[answers] を変えたら null に戻す。 */
    val personality: String? = null
)

/** 性格の 3 つの質問への答え。0〜2 の選択肢の番号で、答えていなければ null。 */
@Serializable
data class PersonalityAnswers(
    val worry: Int? = null,
    val tempo: Int? = null,
    val disagreement: Int? = null
) {
    val all: List<Int?> get() = listOf(worry, tempo, disagreement)
    val isEmpty: Boolean get() = all.all { it == null }
}

enum class TwinColor { WHITE, BLUE, GREEN, YELLOW, PINK, PURPLE }

enum class TwinShape { CIRCLE, SQUARE, DIAMOND, LEAF }

/** 口調。 */
enum class Politeness {
    /** 決めない。 */
    NONE,
    POLITE,

    /** タメ口。 */
    CASUAL
}

/** はじめての設定の進み具合。 */
@Serializable
data class Setup(
    val consentedAt: Instant? = null,
    val doneAt: Instant? = null,
    val introducedAt: Instant? = null
) {
    /** 設定を終えていて、最初のあいさつがまだ。 */
    val awaitsIntroduction: Boolean get() = doneAt != null && introducedAt == null
}

/** 端末の中だけで声を文字にできないとき、声を端末の外に送ってよいか。 */
enum class VoiceOutside { NOT_ASKED, ALLOWED, DENIED }

/**
 * 名前で呼ぶための覚え書き。
 *
 * [samples] は、利用者が名前を呼んだ声が、端末の中の耳にどう聞こえたか。声そのものは残さない。
 * つづりから読みを当てるのではなく、本人の呼び方をそのまま覚えるので、どんな名前でも使える。
 */
@Serializable
data class SpokenName(val listening: Boolean = false, val samples: Set<String> = emptySet()) {
    val known: Boolean get() = samples.isNotEmpty()
}

/** 時間割。予定と、予定を休みにする日。 */
@Serializable
data class Timetable(
    val entries: List<Entry> = emptyList(),
    val exceptions: Set<
        @Serializable(DateText::class)
        LocalDate
        > = emptySet()
)

/** 時間割の予定。[end] が [start] 以前なら、次の日の時刻。曜日は、始まる日で数える。 */
@Serializable
data class Entry(
    val id: Long? = null,
    val kind: EntryKind,
    val days: Set<DayOfWeek>,
    @Serializable(TimeText::class) val start: LocalTime,
    @Serializable(TimeText::class) val end: LocalTime
)

enum class EntryKind {
    /** 聞かない時間。 */
    QUIET,

    /** 寝る時間。 */
    SLEEP
}

/** 聞かないモードの控え。[until] が null なら、解除するまで続く。 */
@Serializable
data class Quiet(
    val on: Boolean = false,
    val until: Instant? = null,
    /** 時間割の聞かない時間を途中で解除したとき、その時間の終わり。それまでは始め直さない。 */
    val releasedUntil: Instant? = null,
    /** この控えが正しいと確かめた時刻。ここから後に始まった予定は、見逃したものとして取り戻す。 */
    val syncedAt: Instant? = null
)

/** 動いているタイマー。 */
@Serializable
data class Timer(val id: Long, val label: String?, val dueAt: Instant)

/** 覚えていることの分類。 */
enum class MemoryCategory { BASIC, PREFERENCE, STYLE, RELATION, GOAL, RHYTHM, OTHER }

/** 覚えていることの 1 件。 */
@Serializable
data class Memory(
    val id: Long,
    val category: MemoryCategory,
    val text: String,
    /** 直す前の文。直したことがなければ null。 */
    val previousText: String? = null,
    val learnedAt: Instant,
    val title: String? = null,
    /** AI にいつも中身を送るもの。 */
    val alwaysSent: Boolean = false
) {
    val heading: String get() = title ?: text.take(HEADING_LENGTH)

    private companion object {
        const val HEADING_LENGTH = 20
    }
}

/** お金の目安と、月ごとの使用量。 */
@Serializable
data class Money(
    val budgetYen: Int = 500,
    val usdJpyRate: Int = 150,
    val months: Map<String, Spent> = emptyMap(),
    /** 最後に知らせた月。割合ごとに持つ。 */
    val told: Map<BudgetNotice, String> = emptyMap()
) {
    fun spentIn(month: YearMonth): Spent = months[month.toString()] ?: Spent()

    /** 円は、ドル円レートで換算した目安。端数は四捨五入。 */
    fun yenIn(month: YearMonth): Long = (spentIn(month).microUsd * usdJpyRate + MICRO / 2) / MICRO

    private companion object {
        const val MICRO = 1_000_000L
    }
}

/** ひと月に AI を呼んだ回数と費用（100 万分の 1 ドル）。 */
@Serializable
data class Spent(val calls: Int = 0, val microUsd: Long = 0)

/** 目安額の知らせ。[percent] に届いたら、月に 1 回だけ出す。 */
enum class BudgetNotice(val percent: Int) {
    NEAR(80),
    FULL(100)
}

/** 会話日 1 日分の会話。棚では 1 日が 1 ページ。 */
@Serializable
data class Day(
    @Serializable(DateText::class) val date: LocalDate,
    val lines: List<Line> = emptyList(),
    val summary: String? = null,
    /** ここまでの行は [summary] に入っている。 */
    val summarizedUntil: Long? = null
)

/** 議事録の 1 行。発言 1 つ、または返事 1 つ。 */
@Serializable
data class Line(
    val id: Long,
    val at: Instant,
    val speaker: Speaker,
    val input: InputKind,
    val text: String,
    val status: LineStatus = LineStatus.OK,
    val failure: Failure? = null,
    /** 同じ読みの字に直す前の、聞こえたままの文。直していなければ null。 */
    val heard: String? = null,
    /** 調べて答えたときの、もとにしたページ。 */
    val sources: List<Source> = emptyList()
)

/** 調べたページ。[url] は http か https だけ。 */
@Serializable
data class Source(val title: String, val url: String) {
    /** ページのある場所。見出しは、書いた人が何とでも書ける。 */
    val site: String get() = url.substringAfter("://").substringBefore('/').removePrefix("www.")
}

enum class Speaker { USER, TWIN }

/** 声か文字か。返事では、声の会話中だったか。 */
enum class InputKind { VOICE, TEXT }

enum class LineStatus {
    /** 返事待ち。目覚めたときに残っていたら失敗で閉じる。 */
    PENDING,
    OK,

    /** 途中で切れた。 */
    CUT,
    FAILED
}

/** 返事に失敗した原因。 */
enum class Failure {
    NO_NETWORK,
    DEADLINE,

    /** AI の混雑、AI 側の不具合。 */
    UNAVAILABLE,
    API_KEY_REJECTED,
    NO_CREDIT,
    SPEND_LIMIT,
    BROKEN_RESPONSE,

    /** 返事を待つ間にアプリが終わった。 */
    INTERRUPTED,

    /** 返事が届く前に、次の発言が来た。 */
    SUPERSEDED,

    /** API キーの持ち主の設定で、調べものが止められている。 */
    NO_SEARCH
}

internal object DateText : AsText<LocalDate>("Date", LocalDate::parse)

internal object TimeText : AsText<LocalTime>("Time", LocalTime::parse)

internal open class AsText<T : Any>(name: String, private val parse: (String) -> T) :
    KSerializer<T> {
    override val descriptor = PrimitiveSerialDescriptor("astr.$name", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: T) = encoder.encodeString(value.toString())

    override fun deserialize(decoder: Decoder): T = parse(decoder.decodeString())
}
