package io.github.koyatofu.astr.mind

import java.time.LocalDate
import java.time.ZoneId
import kotlin.time.Duration
import kotlin.time.Instant
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** 心に届く出来事。過去に起きたことだけを表し、「こうしろ」という命令は入れない。 */
sealed interface Event {
    /** 目覚めた。[self] は棚にあった自分で、読めなければ [selfLost]。 */
    data class Born(
        val zone: ZoneId,
        val senses: Senses,
        val self: String?,
        val selfLost: Boolean = false,
        val pages: Map<String, String> = emptyMap()
    ) : Event

    /** 残りのページを思い出した。 */
    data class Recalled(val pages: Map<String, String>) : Event

    /** 時がたった。[Posture.wake] に頼んだ時刻が来ると届く。 */
    data object Tick : Event

    /** 目覚ましに頼んだ、タイマー [id] の時刻が来た。 */
    data class Rang(val id: Long) : Event

    /** 周りの様子が変わった。 */
    data class Sensed(val change: (Senses) -> Senses) : Event

    data class ZoneMoved(val zone: ZoneId) : Event

    /** 呼ばれた。どこから呼ばれても、同じ 1 つの出来事になる。 */
    data class Called(val by: Door) : Event

    /** 利用者が望んだ。 */
    data class Wished(val wish: Wish) : Event

    /** 耳に届いたこと。[session] は、姿勢で開けた耳の番号。 */
    data class Heard(val session: Long, val what: Sound) : Event

    /** 口が [id] の声を出し始めた。 */
    data class Began(val id: Long) : Event

    /** 口が [id] を言い終えた。[ok] が false なら、声が出せなかった。 */
    data class Said(val id: Long, val ok: Boolean) : Event

    /** 考えの途中や終わり。[id] は、姿勢で頼んだ考えの番号。 */
    data class Thought(val id: Long, val part: ThoughtPart) : Event

    /** 用足し [id] から戻った。 */
    data class Returned(val id: Long, val finding: Finding) : Event

    /** API キーを確かめ終えた。使えれば [failure] は null。 */
    data class KeyTried(val id: Long, val failure: Failure?) : Event

    /** 棚に置けた、または置けなかった。 */
    data class Shelved(val key: String, val rev: Long, val ok: Boolean) : Event
}

/** 呼び出し口。増やすときは、体に入口を 1 つ足し、ここに名前を足すだけでよい。 */
enum class Door {
    SCREEN,

    /** 名前で呼ばれた。 */
    NAME,
    NOTIFICATION,
    TILE,

    /** 電源ボタンの長押しなど、既定のアシスタントとして。 */
    ASSISTANT
}

/** 体が感じている、周りの様子。 */
data class Senses(
    val online: Boolean = false,
    val micAllowed: Boolean = false,
    val exactAlarmAllowed: Boolean = false,
    /** ASTR の画面が見えているか。 */
    val visible: Boolean = false,
    /** 画面が見えていなくても耳を使える、常駐の足場に立てているか。 */
    val rooted: Boolean = false,
    val hearing: Hearing = Hearing.UNKNOWN,
    /** 名前を聞き分ける耳が使えるか。 */
    val nameEar: Boolean = false,
    val place: PlaceAccess = PlaceAccess.NONE
)

/** 声を文字にする力。 */
enum class Hearing { UNKNOWN, INSIDE, OUTSIDE_ONLY, NONE }

/** 耳に届いたこと。 */
sealed interface Sound {
    data class Partial(val text: String) : Sound

    /** [waited] は、声がやんでから、言い終わったと分かるまでの長さ。分からなければ null。 */
    data class Utterance(val text: String, val waited: Duration? = null) : Sound

    /**
     * 双子が考えたり話したりしている横で聞こえた、いちばん新しい言葉。語は空白で区切る。
     *
     * 周りの音より大きいものだけが届く。双子自身の声も混じる。
     */
    data class Overheard(val text: String) : Sound

    /** 何も聞き取れずに終わった。 */
    data object Silence : Sound

    data class Trouble(val problem: EarProblem) : Sound

    /** 名前を呼ばれた。 */
    data object Name : Sound

    /** 名前の練習で、こう聞こえた。 */
    data class Sample(val text: String) : Sound
}

enum class EarProblem {
    PERMISSION,
    QUIET,

    /** 端末の中だけでは文字にできず、声を外に送ってよいと言われていない。 */
    LEAVES_DEVICE,
    UNAVAILABLE
}

/** 考えの流れで届くもの。最後は必ず [Done] か [Failed]。 */
sealed interface ThoughtPart {
    data class Delta(val text: String) : ThoughtPart

    data class ToolCall(val id: String, val name: String, val input: JsonObject) : ThoughtPart

    /** インターネットで調べ始めた。 */
    data object Searching : ThoughtPart

    /** 調べた結果を読んだ。[sources] が null なら、調べられなかった。 */
    data class Found(val sources: List<Source>?) : ThoughtPart

    /** 今の文は、[source] をもとにしている。 */
    data class Cited(val source: Source) : ThoughtPart

    /**
     * 考え終えた。[raw] は、続きを頼むときにそのまま返すもの。調べたときだけある。
     *
     * [paused] なら、長くなったので一休みしている。[raw] を返せば、続きから考える。
     */
    data class Done(val tokens: Tokens, val raw: JsonArray? = null, val paused: Boolean = false) :
        ThoughtPart

    data class Failed(val failure: Failure) : ThoughtPart
}

data class Tokens(
    val input: Long = 0,
    val output: Long = 0,
    val cacheWrite: Long = 0,
    val cacheRead: Long = 0
)

/** だれの望みか。できることは [Law] で決まる。 */
enum class Who {
    USER,
    TWIN,

    /** 外のページを読んだ後の双子。読んだ文に操られているかもしれない。 */
    SWAYED
}

/** 望み。画面のボタンも、双子（AI）の道具も、同じ望みになる。 */
sealed interface Wish {
    // 会話
    data object OpenTalk : Wish
    data class Send(val text: String) : Wish
    data object StopSpeaking : Wish
    data object EndVoice : Wish
    data object Retry : Wish
    data class Draft(val present: Boolean) : Wish
    data object DismissNotice : Wish
    data class DeleteDay(val date: LocalDate) : Wish

    /** 声の発言の中の、同じ読みの別の言葉に化けた [heard] を [meant] に直す。 */
    data class FixHearing(val heard: String, val meant: String, val reading: String) : Wish

    // 聞かないモード
    data class BeQuiet(val until: Instant?) : Wish

    /** [thenTalk] なら、解除できたらすぐ話し始める。 */
    data class Release(val confirmed: Boolean, val thenTalk: Boolean = false) : Wish

    // タイマーと時間割
    data class StartTimer(val length: Duration, val label: String?) : Wish
    data class StopTimer(val id: Long?) : Wish
    data class SaveEntry(val entry: Entry) : Wish
    data class DeleteEntry(val id: Long) : Wish
    data class AddException(val date: LocalDate) : Wish
    data class RemoveException(val date: LocalDate) : Wish

    // 記憶
    data class Remember(
        val category: MemoryCategory,
        val text: String,
        val title: String? = null,
        val always: Boolean = false
    ) : Wish

    data class Revise(
        val id: Long,
        val category: MemoryCategory,
        val text: String,
        val title: String? = null,
        val always: Boolean? = null
    ) : Wish

    data class DeleteMemory(val id: Long) : Wish
    data class AskForget(val memoryIds: Set<Long>, val lineIds: List<Long>) : Wish

    /** [id] は画面に出している確認の番号。双子が決めるときは null。 */
    data class ConfirmForget(val id: Long?) : Wish
    data object CancelForget : Wish

    // 双子と設定
    data object Consent : Wish
    data object FinishSetup : Wish
    data class SetTwin(val name: String, val color: TwinColor, val shape: TwinShape) : Wish
    data class SetSpeech(
        val politeness: Politeness? = null,
        val dialect: String? = null,
        val callMe: String? = null,
        val replyNote: String? = null
    ) : Wish

    data class AnswerPersonality(val answers: PersonalityAnswers) : Wish
    data class SaveKey(val key: ApiKey) : Wish
    data object ClearKey : Wish
    data object CheckKey : Wish
    data class SaveShopKey(val key: ApiKey) : Wish
    data object ClearShopKey : Wish
    data class SetBudget(val yen: Int) : Wish
    data class SetRate(val rate: Int) : Wish
    data object DismissBudget : Wish
    data class SetVoiceOutside(val allowed: Boolean) : Wish

    // 名前で呼ぶ
    data object LearnName : Wish
    data object StopLearning : Wish
    data class ListenForName(val on: Boolean) : Wish
    data object ForgetName : Wish
}

/** 望みへの答え。 */
sealed interface Answer {
    data object Done : Answer

    data class Refused(val reason: String) : Answer

    data class NeedsConfirmation(val question: String) : Answer
}
