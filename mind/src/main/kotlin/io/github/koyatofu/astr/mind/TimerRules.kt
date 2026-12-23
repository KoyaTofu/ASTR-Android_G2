package io.github.koyatofu.astr.mind

import java.time.LocalDate
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

private const val LABEL_LENGTH = 20
private const val ENTRY_NOT_FOUND = "予定が見つからない"

/** 時刻が来たものを鳴らし、5 分たったものをやめる。鳴らせないまま 5 分過ぎたものは、過ぎたと知らせる。 */
internal fun Moment.passTimers() {
    val due = w.self.timers.filter { it.dueAt <= now }
    if (due.isEmpty()) return
    val (over, ringing) = due.partition {
        val since = w.rangAt[it.id] ?: it.dueAt
        now - since >= RING_LENGTH
    }
    change {
        copy(
            rangAt = ringing.associate { it.id to (rangAt[it.id] ?: now) },
            missed = missed + over
        )
    }
    if (over.isNotEmpty()) changeSelf { copy(timers = timers - over.toSet()) }
}

internal fun Moment.startTimer(length: Duration, label: String?): Answer {
    if (length < 1.seconds) return refused("長さがおかしい")
    if (!w.senses.exactAlarmAllowed) {
        change { copy(needsExactAlarm = true) }
        return refused("正確な時刻に鳴らす権限がない")
    }
    val name = label?.trim()?.take(LABEL_LENGTH)?.ifEmpty { null }
    val timer = Timer(newId(), name, now + length)
    changeSelf { copy(timers = timers + timer) }
    change { copy(needsExactAlarm = false) }
    return Answer.Done
}

/** [id] が null なら、鳴っているものを全部止める。 */
internal fun Moment.stopTimer(id: Long?): Answer {
    val targets = if (id == null) w.ringing() else w.self.timers.filter { it.id == id }
    if (targets.isEmpty()) {
        return refused(if (id == null) "鳴っているタイマーがない" else "タイマーが見つからない")
    }
    changeSelf { copy(timers = timers - targets.toSet()) }
    change { copy(rangAt = rangAt - targets.map { it.id }.toSet()) }
    return Answer.Done
}

internal fun Moment.dismissMissed(id: Long) =
    change { copy(missed = missed.filterNot { it.id == id }) }

// region 時間割

private fun Moment.changeTable(body: Timetable.() -> Timetable): Answer = done {
    changeSelf { copy(timetable = timetable.body()) }
}

/** 番号がなければ足し、あれば置き換える。 */
internal fun Moment.saveEntry(entry: Entry): Answer {
    val entries = w.self.timetable.entries
    return when {
        entry.days.isEmpty() -> refused("曜日がない")

        entry.start == entry.end -> refused("始まりと終わりが同じ")

        entries.any { it.id != entry.id && it.copy(id = entry.id) == entry } ->
            refused("同じ予定がある")

        entry.id != null && entries.none { it.id == entry.id } -> refused(ENTRY_NOT_FOUND)

        else -> {
            val saved = entry.copy(id = entry.id ?: newId())
            changeTable {
                copy(
                    entries = (this.entries.filterNot { it.id == saved.id } + saved)
                        .sortedWith(compareBy({ it.start }, { it.id }))
                )
            }
        }
    }
}

internal fun Moment.deleteEntry(id: Long): Answer {
    if (w.self.timetable.entries.none { it.id == id }) return refused(ENTRY_NOT_FOUND)
    return changeTable { copy(entries = entries.filterNot { it.id == id }) }
}

/** 予定を休みにする日を足す。昨日始まった予定が続いている間は、昨日も選べる。 */
internal fun Moment.addException(date: LocalDate): Answer {
    val table = w.self.timetable
    val yesterday = now.atZone(w.zone).toLocalDate().minusDays(1)
    val running = date == yesterday && table.startedOnAndRunning(date, now, w.zone)
    return when {
        date in table.exceptions -> refused("もう例外日")

        date <= yesterday && !running -> refused("過ぎた日")

        else -> changeTable {
            copy(exceptions = exceptions.filter { it >= yesterday }.toSet() + date)
        }
    }
}

internal fun Moment.removeException(date: LocalDate): Answer {
    if (date !in w.self.timetable.exceptions) return refused("例外日ではない")
    return changeTable { copy(exceptions = exceptions - date) }
}

// endregion
