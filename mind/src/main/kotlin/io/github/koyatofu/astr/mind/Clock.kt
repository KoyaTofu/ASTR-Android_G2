package io.github.koyatofu.astr.mind

import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.time.Instant
import kotlin.time.toJavaInstant
import kotlin.time.toKotlinInstant

internal const val DAY_BOUNDARY_HOUR = 4
private val TIME = DateTimeFormatter.ofPattern("H:mm")
private val DATE_TIME = DateTimeFormatter.ofPattern("M/d H:mm")

fun Instant.atZone(zone: ZoneId): ZonedDateTime = toJavaInstant().atZone(zone)

/** 会話日付。午前 4 時を、日の区切りとして数える。 */
fun Instant.toSessionDate(zone: ZoneId): LocalDate = when (this) {
    Instant.DISTANT_PAST -> LocalDate.EPOCH
    else -> atZone(zone).minusHours(DAY_BOUNDARY_HOUR.toLong()).toLocalDate()
}

fun Instant.toMonth(zone: ZoneId): YearMonth = YearMonth.from(atZone(zone))

/** 時刻を短い形にする。今日でなければ、日も付ける。 */
fun Instant.toClockText(now: Instant, zone: ZoneId): String {
    val at = atZone(zone)
    // 出したまま日をまたいでも誤りにならないように、「明日」とは書かない
    val sameDay = at.toLocalDate() == now.atZone(zone).toLocalDate()
    return (if (sameDay) TIME else DATE_TIME).format(at)
}

/** [now] より後で、次にこの時刻になるとき。 */
fun LocalTime.nextAfter(now: Instant, zone: ZoneId): Instant {
    val today = now.atZone(zone).with(this)
    val next = if (today.toInstant() > now.toJavaInstant()) today else today.plusDays(1)
    return next.toInstant().toKotlinInstant()
}
