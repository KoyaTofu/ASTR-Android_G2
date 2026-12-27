package io.github.koyatofu.astr.mind

import java.time.LocalDate
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/**
 * 心。世界と出来事と時刻から、次の世界を決める。
 *
 * 同じものを渡せば必ず同じ答えになる。時計も、ネットも、マイクも、ここからは見えない。
 */
fun live(world: World, event: Event, now: Instant): World = Moment(world, now).run {
    if (!w.born && event !is Event.Born) return@run w
    // どの出来事でも、まず過ぎた時間の分を片付ける。時計のための特別な道は作らない
    if (event !is Event.Born) passTime()
    receive(event)
    settle()
    w
}

/** 1 つの出来事を考える間だけの、書きかけの世界。[live] の外には出ない。 */
internal class Moment(world: World, val now: Instant) {
    var w = world.copy(at = now)
        private set

    fun change(body: World.() -> World) {
        w = w.body()
    }

    /** 残る自分を変える。棚に置き直してもらう。 */
    fun changeSelf(body: Self.() -> Self) {
        val next = w.self.body()
        if (next != w.self) change { copy(self = next, shelf = shelf.touched(SELF_PAGE)) }
    }

    /** 書き直さなくてよい自分の控えだけを進める。 */
    fun noteSelf(body: Self.() -> Self) = change { copy(self = self.body()) }

    fun changeDay(date: LocalDate, body: Day.() -> Day) {
        val day = (w.days[date] ?: Day(date)).body()
        change { copy(days = days + (date to day), shelf = shelf.touched(dayPage(date))) }
    }

    fun changeVoice(body: Voice.() -> Voice) = change { copy(voice = voice.body()) }

    fun ticket(): Long {
        change { copy(ticket = ticket + 1) }
        return w.ticket
    }

    /** 残るものに付ける番号。眠って起きても重ならない。 */
    fun newId(): Long {
        val id = w.self.nextId
        changeSelf { copy(nextId = id + 1) }
        return id
    }
}

private fun Moment.receive(event: Event) {
    when (event) {
        is Event.Born -> wakeUp(event)

        is Event.Recalled -> recall(event.pages)

        // 過ぎた時間の分は、もう片付けてある
        Event.Tick, is Event.Rang -> Unit

        is Event.Sensed -> change {
            val next = event.change(senses)
            val placed = next.place != PlaceAccess.NONE
            copy(
                senses = next,
                news = news.takeUnless { next.visible },
                notice = notice.takeUnless { it == Notice.PLACE_PERMISSION && placed }
            )
        }

        is Event.ZoneMoved -> change { copy(zone = event.zone) }

        is Event.Called -> called(event.by)

        is Event.Wished -> {
            val answer = grant(Who.USER, event.wish)
            val seq = ticket()
            change { copy(answered = Answered(seq, event.wish, answer)) }
        }

        is Event.Heard -> heard(event.session, event.what)

        is Event.Began -> began(event.id)

        is Event.Said -> said(event.id, event.ok)

        is Event.Thought -> thought(event.id, event.part)

        is Event.Returned -> returned(event.id, event.finding)

        is Event.KeyTried -> keyTried(event.id, event.failure)

        is Event.Shelved -> shelved(event)
    }
}

/** 過ぎた時間の分を片付ける。眠っていて遅れても、ここで追いつく。 */
private fun Moment.passTime() {
    passQuiet()
    passTimers()
    passReply()
    passVoice()
    passKey()
    w.folding?.let { if (it.due <= now) change { copy(folding = null) } }
    w.pondering?.let { if (it.due <= now) change { copy(pondering = null) } }
    w.lesson?.let { if (it.due <= now) change { copy(lesson = null) } }
    w.forgetting?.let {
        // 間に合った答えを双子が取り次いでいる間は、待つ
        val answered = w.reply?.answering?.at?.let { at -> at - it.askedAt <= FORGET_LIMIT }
        if (now - it.askedAt > FORGET_LIMIT && answered != true) {
            change { copy(forgetting = null) }
        }
    }
}

/** 出来事を受けた後に、世界のつじつまを合わせる。 */
private fun Moment.settle() {
    passQuiet()
    passTimers()
    if (w.sealed) hush()
    settleVoice()
    ponder()
}

/** 次に何かが起きる時刻。 */
internal fun nextMoment(world: World): Instant? = with(world) {
    listOfNotNull(
        nextLook(this),
        self.timers.filter { it.id !in rangAt }.minOfOrNull { it.dueAt },
        rangAt.values.minOrNull()?.plus(RING_LENGTH),
        reply?.replyDue,
        reply?.sentenceDue,
        reply?.retryAt,
        voice.listening?.openAt,
        voice.listening?.silenceAt,
        voice.listening?.stuckAt,
        voice.listening?.opening?.due,
        voice.sayingDue,
        releasing?.due,
        folding?.due,
        pondering?.due,
        lesson?.due,
        keyTrial?.due,
        // ちょうどの時刻では、まだ間に合う
        forgetting?.askedAt?.plus(FORGET_LIMIT + 1.seconds)
    ).filter { it > at }.minOrNull()
}

internal val RING_LENGTH = 5.minutes
internal val FORGET_LIMIT = 2.minutes

// region 目覚め

private fun Moment.wakeUp(event: Event.Born) {
    if (w.born) return
    val self = event.self?.let(::readSelf)
    val lost = event.selfLost || (event.self != null && self == null)
    change {
        copy(
            zone = event.zone,
            senses = event.senses,
            born = true,
            self = self ?: Self(),
            shelf = if (self != null) shelf.touched(SELF_PAGE) else shelf
        )
    }
    if (lost) {
        // 聞かないモードだったかもしれないので、解除するまで閉じておく
        changeSelf { copy(quiet = Quiet(on = true, syncedAt = now)) }
        change { copy(notice = Notice.SELF_LOST) }
    }
    remember(event.pages)
    passTime()
}

private fun Moment.recall(pages: Map<String, String>) {
    remember(pages)
    change { copy(recalled = true) }
}

private fun Moment.remember(pages: Map<String, String>) {
    pages.values.mapNotNull(::readDay).filter { it.date !in w.days }.forEach { day ->
        change {
            copy(days = days + (day.date to day), shelf = shelf.touched(dayPage(day.date)))
        }
        val failure = Failure.INTERRUPTED
        if (day.lines.any { it.status == LineStatus.PENDING }) {
            changeDay(day.date) {
                copy(
                    lines = lines.map {
                        if (it.status != LineStatus.PENDING) return@map it
                        it.copy(
                            text = FallbackLines.lineFor(failure),
                            status = LineStatus.FAILED,
                            failure = failure
                        )
                    }
                )
            }
        }
        // 番号の控えより新しい行があっても、番号が重ならないようにする
        val last = day.lines.maxOfOrNull { it.id } ?: 0
        if (last >= w.self.nextId) changeSelf { copy(nextId = last + 1) }
    }
}

// endregion

private fun Moment.shelved(event: Event.Shelved) {
    if (!event.ok) change { copy(notice = Notice.STORAGE_FAILED) }
    if (event.key == SELF_PAGE) releaseShelved(event)
}
