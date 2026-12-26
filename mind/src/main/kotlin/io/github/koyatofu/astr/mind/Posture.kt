package io.github.koyatofu.astr.mind

import kotlin.time.Instant

/**
 * 体のあるべき形。心は「どうしろ」とは言わず、「こうであるべき」だけを宣言する。
 *
 * 器官は、今の自分とこの形の差を自分で埋める。同じ形を何度受け取っても、何も起きない。
 */
data class Posture(
    /** 耳も口も閉じなければならないか。 */
    val sealed: Boolean = true,
    val ear: Ear = Ear.Closed,
    val mouth: Saying? = null,
    /** すぐ考え、すぐ話せるように、用意しておくか。 */
    val ready: Boolean = false,
    val thinking: Set<Ask> = emptySet(),
    val trial: KeyTrial? = null,
    /** 体に見てきてもらうこと。 */
    val errands: Set<Errand> = emptySet(),
    /** 鳴っているべきタイマー。 */
    val ringing: Set<Long> = emptySet(),
    /** 眠っていても OS に起こしてもらう時刻。 */
    val alarms: Set<Alarm> = emptySet(),
    /** 起きている間に、次に [Event.Tick] を届けてほしい時刻。 */
    val wake: Instant? = null,
    val shelf: Map<String, Page> = emptyMap(),
    val standing: Standing? = null,
    val quietNote: QuietNote? = null,
    val missedNotes: List<Timer> = emptyList(),
    /** 後から知らせる答え。声は出さず、通知だけで伝える。 */
    val news: News? = null
) {
    init {
        // 形そのものが約束を破れないようにする。どんな心の間違いも、ここで止まる
        require(!sealed || ear == Ear.Closed) { "閉じるべきときに、耳が開いている" }
        require(!sealed || mouth == null) { "閉じるべきときに、口が開いている" }
        require(ear == Ear.Closed || standing != null) { "耳を開けているのに、知らせていない" }
    }
}

/** 耳の形。形は 1 つしか取れないので、2 つの耳がマイクを取り合うことはない。 */
sealed interface Ear {
    data object Closed : Ear

    /** 名前だけを待つ。声は端末の中だけで聞き、残さない。 */
    data class ForName(val samples: Set<String>) : Ear

    /** 名前の練習を聞く。 */
    data class Lesson(val session: Long) : Ear

    /** 考えたり話したりしながら、話しかけられるのを待つ。声は端末の中だけで聞き、残さない。 */
    data class Aside(val session: Long) : Ear

    /** 発言を聞く。[outside] なら、声を端末の外に送ってよい。[hints] は、出てきそうな言葉。 */
    data class Open(
        val session: Long,
        val outside: Boolean,
        val hints: List<String> = emptyList()
    ) : Ear
}

/** OS に頼む目覚まし。 */
sealed interface Alarm {
    val at: Instant

    /** 時刻ちょうどに鳴らすタイマー。時刻が来たら [Event.Rang] が届く。 */
    data class Bell(val id: Long, override val at: Instant) : Alarm

    /** 聞かないモードなどを見直す。少し遅れてもよい。 */
    data class Look(override val at: Instant) : Alarm
}

/** 棚に置くページ。番号が同じなら中身も同じなので、[write] は比べない。 */
class Page(val rev: Long, val write: () -> String) {
    override fun equals(other: Any?) = other is Page && other.rev == rev

    override fun hashCode() = rev.hashCode()

    override fun toString() = "Page($rev)"
}

/** 画面の外でも働くための足場（常駐の通知）。耳を開けている間は、必ず見えている。 */
data class Standing(
    val doing: Doing,
    val name: String?,
    /** 画面の外でも、聞かれたら場所を見られるようにしておくか。 */
    val place: Boolean = false
)

enum class Doing { WAITING, LISTENING, THINKING, SEARCHING, SPEAKING, LEARNING }

/** 聞かないモード中の通知。[until] が null なら、解除するまで。 */
data class QuietNote(val until: Instant?, val releasable: Boolean)

/** 世界から、体のあるべき形を決める。 */
fun postureOf(world: World): Posture = with(world) {
    if (!born) return Posture()
    val ear = earOf(this)
    Posture(
        sealed = sealed,
        ear = ear,
        mouth = voice.saying.firstOrNull(),
        ready = voice.on,
        thinking = listOfNotNull(reply?.ask, folding?.ask, pondering?.ask).toSet(),
        trial = keyTrial,
        errands = reply?.outing?.errands?.values.orEmpty().toSet(),
        ringing = rangAt.keys,
        alarms = alarmsOf(this),
        wake = nextMoment(this),
        shelf = shelf.pagesOf(this),
        standing = standingOf(this, ear),
        quietNote = quietNoteOf(this),
        missedNotes = missed,
        news = news
    )
}

private fun earOf(world: World): Ear = with(world) {
    val listening = voice.listening
    when {
        sealed || !senses.micAllowed -> Ear.Closed

        lesson != null -> Ear.Lesson(lesson.session)

        listening != null && listening.openAt <= at ->
            Ear.Open(
                listening.session,
                self.voiceOutside == VoiceOutside.ALLOWED,
                listening.hints
            )

        voice.aside != null && senses.nameEar -> Ear.Aside(voice.aside)

        voice.on || voice.saying.isNotEmpty() -> Ear.Closed

        waitsForName(this) && (senses.visible || senses.rooted) -> Ear.ForName(self.name.samples)

        else -> Ear.Closed
    }
}

/** 名前を呼ばれるのを待ちたいか。足場がまだなくても true になる。 */
internal fun waitsForName(world: World): Boolean = with(world) {
    !sealed && self.name.listening && self.name.known && senses.nameEar && senses.micAllowed
}

private fun standingOf(world: World, ear: Ear): Standing? = with(world) {
    val doing = when {
        ear is Ear.Lesson -> Doing.LEARNING

        voice.on -> when (activity) {
            Activity.SPEAKING -> Doing.SPEAKING
            Activity.THINKING -> Doing.THINKING
            Activity.SEARCHING -> Doing.SEARCHING
            else -> Doing.LISTENING
        }

        waitsForName(this) -> Doing.WAITING

        else -> return null
    }
    Standing(doing, self.twin.name, place = senses.place != PlaceAccess.NONE)
}

private fun quietNoteOf(world: World): QuietNote? = with(world) {
    if (mode != Mode.QUIET) return null
    val end = self.timetable.quietEndAt(at, zone)
    QuietNote(end ?: self.quiet.until, releasable = end == null)
}

private fun alarmsOf(world: World): Set<Alarm> = with(world) {
    val bells = self.timers.filter { it.id !in rangAt }.map { Alarm.Bell(it.id, it.dueAt) }
    (bells + listOfNotNull(nextLook(this)?.let(Alarm::Look))).toSet()
}
