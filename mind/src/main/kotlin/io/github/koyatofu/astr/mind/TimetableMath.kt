package io.github.koyatofu.astr.mind

import java.time.LocalDate
import java.time.ZoneId
import kotlin.time.Instant
import kotlin.time.toKotlinInstant

/** 前後に見る日数。曜日は 1 週間でひと回りする。 */
private const val LOOK_DAYS = 8

/** 例外日が 1 つあるごとに、次の予定が 1 週間先になることがある。 */
private const val WEEK = 7

private class Block(val start: Instant, val end: Instant) {
    operator fun contains(at: Instant) = at >= start && at < end
}

/** 今が聞かない時間の中なら、その終わり。重なるか続くものは、つないだ最後の終わりを返す。 */
fun Timetable.quietEndAt(at: Instant, zone: ZoneId): Instant? {
    val blocks = quietBlocks(at.atZone(zone).toLocalDate().minusDays(1), LOOK_DAYS, zone)
    var end = blocks.filter { at in it }.maxOfOrNull { it.end } ?: return null
    for (block in blocks) {
        if (block.start <= end && block.end > end) end = block.end
    }
    return end
}

/** [after] より後に、次に聞かない時間が始まる時刻。 */
fun Timetable.nextQuietStart(after: Instant, zone: ZoneId): Instant? =
    quietBlocks(after.atZone(zone).toLocalDate(), LOOK_DAYS + WEEK * exceptions.size, zone)
        .firstOrNull { it.start > after }?.start

/** [from] より後、[to] までに始まった聞かない時間があるか。 */
fun Timetable.quietStartedBetween(from: Instant, to: Instant, zone: ZoneId): Boolean {
    if (from >= to) return false
    return (nextQuietStart(from, zone) ?: return false) <= to
}

/** [date] に始まった予定（種類は問わない）が、[at] にまだ続いているか。 */
fun Timetable.startedOnAndRunning(date: LocalDate, at: Instant, zone: ZoneId): Boolean =
    entries.any { date.dayOfWeek in it.days && at in it.blockOf(date, zone) }

// 始まりの早い順
private fun Timetable.quietBlocks(from: LocalDate, days: Int, zone: ZoneId): List<Block> {
    val quiet = entries.filter { it.kind == EntryKind.QUIET }
    if (quiet.isEmpty()) return emptyList()
    return (0L..days).map(from::plusDays)
        .filter { it !in exceptions }
        .flatMap { date ->
            quiet.filter { date.dayOfWeek in it.days }.map { it.blockOf(date, zone) }
        }
        .sortedBy { it.start }
}

private fun Entry.blockOf(date: LocalDate, zone: ZoneId): Block {
    val lastDate = if (end <= start) date.plusDays(1) else date
    return Block(
        date.atTime(start).atZone(zone).toInstant().toKotlinInstant(),
        lastDate.atTime(end).atZone(zone).toInstant().toKotlinInstant()
    )
}
