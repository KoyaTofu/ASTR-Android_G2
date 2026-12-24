package io.github.koyatofu.astr.mind

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.time.Duration
import kotlin.time.Instant

/**
 * 心が持つ世界のすべて。変えられない値で、[live] だけが次の世界を作る。
 *
 * 残すものは [self] と [days]、残りは眠ると消える。
 */
data class World(
    /** 最後に出来事があった時刻。 */
    val at: Instant = Instant.DISTANT_PAST,
    val zone: ZoneId = ZoneOffset.UTC,
    /** 目覚めたか。目覚めるまでは何も分からないので、耳も口も閉じる。 */
    val born: Boolean = false,
    /** 残りのページも思い出したか。 */
    val recalled: Boolean = false,
    val senses: Senses = Senses(),
    val self: Self = Self(),
    val days: Map<LocalDate, Day> = emptyMap(),
    val shelf: ShelfBook = ShelfBook(),
    /** 番号の元。耳、口、考えに頼むたびに進む。 */
    val ticket: Long = 0,

    val voice: Voice = Voice(),
    val openDay: LocalDate? = null,
    val reply: Reply? = null,
    /** 声の返事が出るまでに、どこで何秒かかったか。いちばん新しいもの。 */
    val pace: Pace? = null,
    /** 前の返事を話の途中で止められたとき、どこまで声に出していたか。次に考えてもらうときに伝える。 */
    val cutAfter: String? = null,
    val notice: Notice? = null,
    val troubles: Int = 0,
    val draft: Boolean = false,
    val sleepIntent: Boolean? = null,
    /** 最後まで届かなかった返事の中で、もう済ませた操作。 */
    val finishedTools: List<String> = emptyList(),
    /** 最後まで届いた返事の番号。ここまでの発言には、もう答えた。 */
    val answeredUntil: Long? = null,

    /** 調べものが使えないと分かった。アプリを開き直すまで、頼まない。 */
    val searchOff: Boolean = false,
    /** 画面も声も届かない間に出た、調べものの答え。画面を見たら消える。 */
    val news: News? = null,

    val folding: Folding? = null,
    val pondering: Pondering? = null,
    val ponderedFor: PersonalityAnswers? = null,

    val releasing: Releasing? = null,
    /** 鳴り始めた時刻。タイマーごとに 5 分を数える。 */
    val rangAt: Map<Long, Instant> = emptyMap(),
    val missed: List<Timer> = emptyList(),
    val needsExactAlarm: Boolean = false,

    val forgetting: Forgetting? = null,
    val keyTrial: KeyTrial? = null,
    val keyStatus: KeyStatus = KeyStatus.NotChecked,
    /** 入れたお店探しの API キーを、確かめた結果。 */
    val shopKeyStatus: KeyStatus = KeyStatus.NotChecked,
    val budgetNotice: BudgetNotice? = null,
    val lesson: Lesson? = null,
    /** 利用者の最後の望みと、その答え。 */
    val answered: Answered? = null
) {
    /** 聞かないモードか。分からない間も [Mode.UNKNOWN] として閉じておく。 */
    val mode: Mode
        get() = when {
            !born -> Mode.UNKNOWN
            self.quiet.on || releasing != null -> Mode.QUIET
            else -> Mode.NORMAL
        }

    val sealed: Boolean get() = mode != Mode.NORMAL

    val activity: Activity
        get() = when {
            voice.saying.isNotEmpty() -> Activity.SPEAKING
            voice.listening != null -> Activity.LISTENING
            reply?.looking == true -> Activity.SEARCHING
            reply != null -> Activity.THINKING
            else -> Activity.IDLE
        }

    fun ringing(): List<Timer> = self.timers.filter { it.id in rangAt }

    /** 日の区切り（午前 4 時）で数えた今日。 */
    fun today(): LocalDate = at.toSessionDate(zone)
}

enum class Mode { UNKNOWN, NORMAL, QUIET }

/** 双子が今何をしているか。 */
enum class Activity { IDLE, LISTENING, THINKING, SEARCHING, SPEAKING }

/** 声の会話。 */
data class Voice(
    /** 声の会話中か。聞く、考える、話すを繰り返している間は、ずっと true。 */
    val on: Boolean = false,
    val listening: Listening? = null,
    /** 考えたり話したりしながら聞いている耳の番号。 */
    val aside: Long? = null,
    /** この返事で、もう声に出した言葉。 */
    val said: String = "",
    /** 言うことの列。先頭を今言っている。 */
    val saying: List<Saying> = emptyList(),
    val sayingDue: Instant? = null,
    /** 声を止めた返事の続きは、文字だけ受け取る。 */
    val muted: Boolean = false,
    /** あいさつを言い終えたら、声の会話を終える。 */
    val leaveAfter: Boolean = false
)

/** 聞いている 1 回分。[openAt] までは、前の耳が片付くのを待つ。 */
data class Listening(
    val session: Long,
    val openAt: Instant,
    val hearing: String? = null,
    /** 無言のまま、声の会話を終える時刻。 */
    val silenceAt: Instant? = null,
    /** 話し始めたのに、耳が黙り込んだとみなす時刻。 */
    val stuckAt: Instant? = null,
    /** 割り込まれたときの、出だしの言葉。この耳が開く前に聞こえたもの。 */
    val opening: Opening? = null,
    /** 出てきそうな言葉。同じ読みの別の言葉に化けないように、耳に渡す。 */
    val hints: List<String> = emptyList()
)

/** 割り込みの出だし。[due] までに続きが聞こえなければ、これだけで 1 つの発言とみなす。 */
data class Opening(val text: String, val due: Instant)

/**
 * 声の返事が出るまでにかかった時間。遅いときに、どこで待っているかを見分けるためのもの。
 *
 * [askedAt] に聞き取りが終わり、[wordAt] に最初の文字が届き、[voiceAt] に声が出た。
 */
data class Pace(
    val waited: Duration?,
    val askedAt: Instant,
    val wordAt: Instant? = null,
    val sayingId: Long? = null,
    val voiceAt: Instant? = null
)

/** 言うこと。[text] が null なら、呼ばれたことに気づいた合図の音。 */
data class Saying(val id: Long, val text: String?)

/** 待っている返事。 */
data class Reply(
    val lineId: Long,
    val day: LocalDate,
    val text: String = "",
    val ask: Ask? = null,
    val sentenceDue: Instant,
    val replyDue: Instant,
    val round: Int = 0,
    /** この回に届いた文字と、まだ文になっていない残り。 */
    val roundText: String = "",
    val rest: String = "",
    val calls: List<ThoughtPart.ToolCall> = emptyList(),
    val spoke: Boolean = false,
    val overloaded: Boolean = false,
    val retried: Boolean = false,
    val retryAt: Instant? = null,
    val request: LlmRequest? = null,
    val answering: Answering? = null,
    /** この回に、道具を文に書いてしまった。続きは捨てて、頼み直す。 */
    val leaked: Boolean = false,
    val nudges: Int = 0,
    /** この返事の中で、覚える道具を使った。 */
    val recorded: Boolean = false,
    /** 調べ始めてから、まだ答えの文が出ていない。 */
    val looking: Boolean = false,
    /** 外のページを読んだ。ここから先は、双子の望みを [Who.SWAYED] のものとして扱う。 */
    val swayed: Boolean = false,
    /** 読んだページと、答えのもとにしたページ。 */
    val found: List<Source> = emptyList(),
    val cited: List<Source> = emptyList(),
    /** 用足しに出ている間だけある。この間は、頭脳は休んでいる。 */
    val outing: Outing? = null,
    val trips: Int = 0,
    /** 見つけた店の、地図のページ。 */
    val shops: List<Source> = emptyList()
)

/** 後から知らせる答え。 */
data class News(val lineId: Long, val text: String)

/**
 * 双子が今答えている、利用者の発言。
 *
 * [heardBefore] が false なら、前の返事が届き切っていないので、そこで聞いたことへの答えとはみなさない。
 */
data class Answering(val at: Instant, val heardBefore: Boolean, val lineId: Long)

/** 考えの頼み。番号が同じなら同じ頼みなので、中身は比べない。 */
class Ask(val id: Long, val key: ApiKey, val request: LlmRequest) {
    override fun equals(other: Any?) = other is Ask && other.id == id

    override fun hashCode() = id.hashCode()

    override fun toString() = "Ask($id)"
}

/** 古い会話をまとめている途中。 */
data class Folding(
    val ask: Ask,
    val day: LocalDate,
    val sources: List<Long>,
    val until: Long,
    val basedOn: Long?,
    val text: String = "",
    val due: Instant
)

/** 性格の土台を考えている途中。 */
data class Pondering(
    val ask: Ask,
    val answers: PersonalityAnswers,
    val text: String = "",
    val due: Instant
)

/** 聞かないモードの解除を、棚に残そうとしている途中。残せるまで耳は開けない。 */
data class Releasing(
    val rev: Long,
    val before: Quiet,
    val due: Instant,
    val thenTalk: Boolean = false
)

/** 忘れていいかを、利用者に聞いている途中のもの。 */
data class Forgetting(
    val id: Long,
    val memoryIds: Set<Long>,
    val lineIds: List<Long>,
    /** 「忘れて」と頼んだ発言。その発言と返事も一緒に忘れる。 */
    val askedIn: Long?,
    val items: List<ForgetItem>,
    val askedAt: Instant
)

/** 忘れていいかを聞くときに見せる 1 件。[speaker] が null なら、覚えていること。 */
data class ForgetItem(val text: String, val at: Instant, val speaker: Speaker? = null)

/** API キーを確かめている途中。[saves] なら、使えたら保存する。 */
data class KeyTrial(
    val id: Long,
    val key: ApiKey,
    val saves: Boolean,
    val due: Instant,
    val use: KeyUse = KeyUse.CLAUDE
)

/** 何のための API キーか。 */
enum class KeyUse { CLAUDE, SHOPS }

sealed interface KeyStatus {
    data object NotChecked : KeyStatus

    data object Usable : KeyStatus

    data class Unusable(val cause: Failure) : KeyStatus
}

/** 名前の練習。[samples] は、今までに聞こえたもの。 */
data class Lesson(val session: Long, val samples: List<String>, val due: Instant)

/** [seq] は、同じ望みが続いても見分けられるように毎回変わる。 */
data class Answered(val seq: Long, val wish: Wish, val answer: Answer)

/** 会話を続けるために、利用者に知らせること。文言は画面が決める。 */
enum class Notice {
    NO_API_KEY,
    MIC_PERMISSION,
    QUIET,
    MIC_UNAVAILABLE,
    VOICE_LEAVES_DEVICE,
    VOICE_OUTPUT_FAILED,
    API_KEY_REJECTED,
    NO_CREDIT,
    SPEND_LIMIT,
    STORAGE_FAILED,
    PLACE_PERMISSION,
    NO_SHOP_KEY,
    SHOP_KEY_REJECTED,

    /** 棚の中身が読めず、聞かないモードで始めた。 */
    SELF_LOST;

    companion object {
        fun of(problem: EarProblem): Notice = when (problem) {
            EarProblem.PERMISSION -> MIC_PERMISSION
            EarProblem.QUIET -> QUIET
            EarProblem.LEAVES_DEVICE -> VOICE_LEAVES_DEVICE
            EarProblem.UNAVAILABLE -> MIC_UNAVAILABLE
        }

        /** 1 回目からすぐ案内する失敗なら、その案内。 */
        fun of(failure: Failure): Notice? = when (failure) {
            Failure.API_KEY_REJECTED -> API_KEY_REJECTED
            Failure.NO_CREDIT -> NO_CREDIT
            Failure.SPEND_LIMIT -> SPEND_LIMIT
            else -> null
        }
    }
}
