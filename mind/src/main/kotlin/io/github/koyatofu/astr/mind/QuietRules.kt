package io.github.koyatofu.astr.mind

import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** 時計の細かい合わせ直しは、戻されたとみなさない。 */
private val CLOCK_SLACK = 1.minutes

/** 解除を棚に残すのを待つ時間。過ぎたら、閉じたままにする。 */
private val SHELF_LIMIT = 2.seconds

/**
 * 聞かないモードを今の時刻に合わせる。
 *
 * 閉じるのはすぐ。開けるのは、棚に残せたと分かってから（[releaseShelved]）。
 */
internal fun Moment.passQuiet() {
    w.releasing?.let {
        if (it.due > now) return
        cancelRelease(it)
        return
    }
    val quiet = w.self.quiet
    val table = w.self.timetable
    val synced = quiet.syncedAt ?: now
    // 時計が戻された。前に解除した印が、別の聞かない時間に効かないようにする
    val turnedBack = now < synced - CLOCK_SLACK
    val released = quiet.releasedUntil?.takeIf { !quiet.on && it > now && !turnedBack }
    val from = maxOf(synced, quiet.releasedUntil?.takeIf { !turnedBack } ?: synced)
    val quietTime = (released == null && table.quietEndAt(now, w.zone) != null) ||
        table.quietStartedBetween(from, now, w.zone)
    when {
        quietTime -> close(until = null)

        quiet.on && (quiet.until == null || quiet.until > now) ->
            noteSelf { copy(quiet = quiet.copy(syncedAt = now)) }

        quiet.on -> open(Quiet(syncedAt = now), thenTalk = false)

        else -> noteSelf {
            copy(quiet = Quiet(syncedAt = now, releasedUntil = released))
        }
    }
}

private fun Moment.close(until: Instant?) {
    val next = Quiet(on = true, until = until, syncedAt = now)
    if (w.self.quiet.copy(syncedAt = now) == next) {
        noteSelf { copy(quiet = next) }
    } else {
        changeSelf { copy(quiet = next) }
    }
}

private fun Moment.open(next: Quiet, thenTalk: Boolean) {
    val before = w.self.quiet
    changeSelf { copy(quiet = next) }
    change {
        copy(
            releasing = Releasing(
                rev = shelf.revs.getValue(SELF_PAGE),
                before = before,
                due = now + SHELF_LIMIT,
                thenTalk = thenTalk
            )
        )
    }
}

/** 解除が棚に残ったので、ここではじめて耳を開けてよくなる。 */
internal fun Moment.releaseShelved(event: Event.Shelved) {
    val releasing = w.releasing ?: return
    if (event.rev < releasing.rev) return
    if (!event.ok) return cancelRelease(releasing)
    change { copy(releasing = null) }
    if (releasing.thenTalk) startVoice(Door.SCREEN)
}

// 残せなかったら、閉じたままに戻す。終わる時刻を過ぎていても、少し後でもう一度試す
private fun Moment.cancelRelease(releasing: Releasing) {
    val until = releasing.before.until?.let { maxOf(it, now + 1.minutes) }
    change { copy(releasing = null, notice = Notice.STORAGE_FAILED) }
    changeSelf { copy(quiet = releasing.before.copy(until = until, syncedAt = now)) }
}

internal fun Moment.beQuiet(until: Instant?): Answer {
    if (until != null && until <= now) return refused("終わる時刻が過ぎている")
    change { copy(releasing = null) }
    // 時間割の聞かない時間に関わるときは、自動で終わらせない
    val scheduled = w.self.timetable.quietEndAt(now, w.zone) != null
    close(if (scheduled) null else until)
    return Answer.Done
}

/** 時間割の聞かない時間の中なら、[confirmed] のときだけ解除する。次の聞かない時間からは、また始まる。 */
internal fun Moment.release(confirmed: Boolean, thenTalk: Boolean): Answer {
    if (w.mode == Mode.NORMAL) return refused("聞かないモードでない")
    if (w.releasing != null) return Answer.Done
    val end = w.self.timetable.quietEndAt(now, w.zone)
    if (end != null && !confirmed) {
        return Answer.NeedsConfirmation("時間割の聞かない時間の中")
    }
    open(Quiet(syncedAt = now, releasedUntil = end), thenTalk)
    return Answer.Done
}

/** 聞かないモードを次に見直す時刻。 */
internal fun nextLook(world: World): Instant? = with(world) {
    val table = self.timetable
    val released = self.quiet.releasedUntil?.takeIf { it > at }
    val start = when {
        released == null -> table.nextQuietStart(at, zone)

        // 途中で解除した時間は飛ばす。その後に続く予定が足されていれば、終わりの時刻から始まる
        table.quietEndAt(released, zone) != null -> released

        else -> table.nextQuietStart(released, zone)
    }
    listOfNotNull(start, self.quiet.until?.takeIf { self.quiet.on }).minOrNull()
}

/** 聞かないモードになったら、聞くのも話すのもすぐやめる。 */
internal fun Moment.hush() {
    if (w.voice.on) leaveVoice(Notice.QUIET)
    changeVoice { copy(saying = emptyList(), sayingDue = null, listening = null) }
    change { copy(lesson = null) }
}
