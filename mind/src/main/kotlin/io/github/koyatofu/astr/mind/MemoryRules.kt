package io.github.koyatofu.astr.mind

import java.time.LocalDate

const val MEMORY_LENGTH = 200
private const val TITLE_LENGTH = 30

/** 一度に忘れられる数。確認の窓で読み切れるようにする。 */
private const val MAX_FORGET = 30
private const val NOT_FOUND = "記憶が見つからない"
private const val KNOWN = "もう覚えている"
private const val NOTHING = "消すものがない"

private fun problemOf(text: String): String? = when {
    text.isEmpty() -> "文がない"
    text.length > MEMORY_LENGTH -> "長すぎる。短くまとめる"
    else -> null
}

private fun String?.toTitle() = this?.trim()?.take(TITLE_LENGTH)?.ifEmpty { null }

internal fun Moment.remember(wish: Wish.Remember): Answer {
    val body = wish.text.trim()
    problemOf(body)?.let { return refused(it) }
    if (w.self.memories.any { it.text == body }) return refused(KNOWN)
    val memory = Memory(
        id = newId(),
        category = wish.category,
        text = body,
        learnedAt = now,
        title = wish.title.toTitle(),
        alwaysSent = wish.always
    )
    return done { changeSelf { copy(memories = memories + memory) } }
}

/**
 * 直す。1 つ前の文を残すので、戻せる。確認待ちの記憶を直したら、消すのをやめる。
 *
 * 双子が 1 つの発言への返事の中で 2 回直すと、元の文が残らなくなるので断る。
 * 見出しを渡さずに文を変えたら、合わなくなった見出しを外す。
 */
internal fun Moment.revise(who: Who, wish: Wish.Revise): Answer {
    val body = wish.text.trim()
    problemOf(body)?.let { return refused(it) }
    val all = w.self.memories
    val old = all.find { it.id == wish.id } ?: return refused(NOT_FOUND)
    val sameText = old.text == body
    val moved = old.copy(
        category = wish.category,
        title = wish.title.toTitle() ?: old.title.takeIf { sameText },
        alwaysSent = wish.always ?: old.alwaysSent
    )
    val answering = w.reply?.answering?.takeIf { who == Who.TWIN }
    when {
        sameText && moved == old -> return refused("変わっていない")

        all.any { it.id != wish.id && it.text == body } -> return refused(KNOWN)

        answering != null && !sameText && old.previousText != null &&
            old.learnedAt >= answering.at -> return refused("今の発言への返事で、もう直した")
    }
    val revised = if (sameText) {
        moved
    } else {
        moved.copy(text = body, previousText = old.text, learnedAt = now)
    }
    changeSelf { copy(memories = memories.map { if (it.id == old.id) revised else it }) }
    dropForgetting(old.id)
    return Answer.Done
}

/** 利用者が、画面で消す。議事録は変えない。 */
internal fun Moment.deleteMemory(id: Long): Answer {
    if (w.self.memories.none { it.id == id }) return refused(NOT_FOUND)
    changeSelf { copy(memories = memories.filterNot { it.id == id }) }
    dropForgetting(id)
    return Answer.Done
}

private fun Moment.dropForgetting(id: Long) {
    if (w.forgetting?.memoryIds?.contains(id) == true) change { copy(forgetting = null) }
}

/** すぐには忘れず、中身を見せて確認待ちにする。 */
internal fun Moment.askForget(memoryIds: Set<Long>, lineIds: List<Long>): Answer {
    val count = memoryIds.size + lineIds.size
    val memories = w.self.memories.filter { it.id in memoryIds }
    val rows = linesOf(lineIds)
    when {
        count == 0 -> return refused("忘れるものがない")
        count > MAX_FORGET -> return refused("多すぎる。$MAX_FORGET 件ずつに分ける")
        memories.size != memoryIds.size -> return refused(NOT_FOUND)
        rows.size != lineIds.size -> return refused("議事録の行が見つからない")
    }
    val askedIn = w.reply?.answering?.lineId
    // 頼んだ発言も一緒に忘れるので、見せておく
    val asked = linesOf(listOfNotNull(askedIn?.takeIf { it !in lineIds }))
    val items = memories.map { ForgetItem(it.text, it.learnedAt) } +
        (rows + asked).map { ForgetItem(it.text, it.at, it.speaker) }
    val id = ticket()
    change { copy(forgetting = Forgetting(id, memoryIds, lineIds, askedIn, items, now)) }
    return Answer.NeedsConfirmation("忘れていいか、聞く")
}

private fun Moment.linesOf(ids: List<Long>): List<Line> = w.days.values.flatMap { it.lines }
    .filter { it.id in ids && it.status != LineStatus.PENDING }
    .sortedBy { it.id }

/**
 * 忘れるのを決める。
 *
 * 双子が取り次ぐときは、聞いた後に利用者が答えていて、聞いた返事が最後まで届いていたことを確かめる。
 */
internal fun Moment.confirmForget(who: Who, id: Long?): Answer {
    val asked = w.forgetting ?: return refused(NOTHING)
    if (who == Who.TWIN) {
        val answering = w.reply?.answering?.takeIf { it.heardBefore }
        if (answering == null || answering.at <= asked.askedAt) {
            return refused("まだ利用者の返事がない")
        }
    } else if (asked.id != id) {
        return refused("確認しているものが変わった")
    }
    val left = w.self.memories.filter { it.id in asked.memoryIds }
    change { copy(forgetting = null) }
    if (left.isEmpty() && asked.lineIds.isEmpty()) return refused(NOT_FOUND)
    changeSelf { copy(memories = memories - left.toSet()) }
    forgetLines(asked.lineIds.toSet(), asked.askedIn)
    return Answer.Done
}

internal fun Moment.cancelForget(): Answer {
    if (w.forgetting == null) return refused("やめるものがない")
    return done { change { copy(forgetting = null) } }
}

/** 行をまるごと捨てる。その行を入れた要約も捨てて、残りの行から作り直させる。 */
private fun Moment.forgetLines(ids: Set<Long>, askedIn: Long?) {
    for (day in w.days.values) {
        val gone = ids + day.turnOf(askedIn)
        val lost = day.lines.filter { it.id in gone }
        if (lost.isEmpty()) continue
        val summarized = lost.any { it.id <= (day.summarizedUntil ?: 0) }
        changeDay(day.date) {
            copy(
                lines = lines - lost.toSet(),
                summary = summary.takeUnless { summarized },
                summarizedUntil = summarizedUntil.takeUnless { summarized }
            )
        }
        // まとめている途中の話に入っていたら、その要約も使わない
        w.folding?.let { folding ->
            if (folding.day == day.date) change { copy(folding = null) }
        }
    }
    change { copy(finishedTools = emptyList()) }
}

// 発言と、次の発言が来るまでの返事
private fun Day.turnOf(id: Long?): Set<Long> {
    val start = lines.indexOfFirst { it.id == id && it.speaker == Speaker.USER }
    if (start < 0) return emptySet()
    val rest = lines.drop(start + 1).takeWhile { it.speaker != Speaker.USER }
    return (rest.map { it.id } + lines[start].id).toSet()
}

/** 会話を 1 日分まるごと消す。続いている会話と、返事を待っている会話は消さない。 */
internal fun Moment.deleteDay(date: LocalDate): Answer {
    val day = w.days[date] ?: return refused("会話が見つからない")
    return when {
        date == w.today() -> refused("続いている会話は、日が変わってから消せる")

        day.lines.any { it.status == LineStatus.PENDING } ->
            refused("返事を待っているので、後でもう一度")

        else -> done {
            change {
                copy(
                    days = days - date,
                    shelf = shelf.dropped(dayPage(date)),
                    folding = folding?.takeUnless { it.day == date },
                    openDay = openDay.takeUnless { it == date }
                )
            }
        }
    }
}
