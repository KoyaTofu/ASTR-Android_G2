package io.github.koyatofu.astr.mind

import java.time.LocalDate
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.serialization.json.JsonArray

/** 1 つの返事で AI に聞く回数の上限。道具の呼び出しが終わらなくなるのを防ぐ。 */
private const val MAX_ROUNDS = 5

/** 「AI につながらない」を出すまでの、続けての失敗の数。 */
const val TROUBLE_LIMIT = 2
private const val NOTHING_TO_RETRY = "送り直すものがない"

private val SENTENCE_LIMIT = 10.seconds
private val REPLY_LIMIT = 60.seconds

/** 調べている間は文が届かないので、長く待つ。 */
private val SEARCH_LIMIT = 30.seconds

/** 道具を文に書いてしまったときに、頼み直す回数。 */
private const val MAX_NUDGES = 2

/** 返事と一緒に残す、もとのページの数。 */
private const val MAX_SOURCES = 5
private val RETRY_GAP = 500.milliseconds
private val FOLD_LIMIT = 60.seconds
private val TROUBLES =
    setOf(Failure.DEADLINE, Failure.UNAVAILABLE, Failure.BROKEN_RESPONSE)
private val RETRIED =
    setOf(Failure.NO_NETWORK, Failure.UNAVAILABLE, Failure.BROKEN_RESPONSE)

// region 利用者から

/** 今日の会話を開く。はじめての設定を終えた直後なら、双子から話し始める。 */
internal fun Moment.openTalk(): Answer {
    if (w.reply != null) return Answer.Done
    change { copy(openDay = today()) }
    if (!w.self.setup.awaitsIntroduction || w.voice.on) return Answer.Done
    // 前から話している人には、あいさつしない
    if (!w.recalled || w.days.values.any { it.lines.isNotEmpty() }) return Answer.Done
    change { copy(notice = null) }
    if (w.self.apiKey == null) {
        change { copy(notice = Notice.NO_API_KEY) }
        return Answer.Done
    }
    if (earProblem() == null) changeVoice { Voice(on = true) }
    return waitForReply(w.today())
}

internal fun Moment.send(text: String): Answer {
    val body = text.trim()
    if (body.isEmpty()) return refused("発言が空")
    change { copy(notice = null) }
    if (w.self.apiKey == null) return noKey()
    change { copy(pace = null) }
    return utter(body, InputKind.TEXT)
}

/** 失敗した返事を、発言を打ち直さずに聞き直す。 */
internal fun Moment.retryLast(): Answer {
    val day = w.openDay ?: return refused(NOTHING_TO_RETRY)
    val last = w.days[day]?.lines?.lastOrNull()
    val failed = last?.speaker == Speaker.TWIN && last.status == LineStatus.FAILED
    if (w.reply != null || !failed) return refused(NOTHING_TO_RETRY)
    change { copy(notice = null) }
    if (w.self.apiKey == null) return noKey()
    changeVoice { copy(listening = null, saying = emptyList(), sayingDue = null) }
    return waitForReply(day)
}

internal fun Moment.noKey(): Answer {
    change { copy(notice = Notice.NO_API_KEY) }
    return refused("API キーがない")
}

/** 発言を議事録に足し、返事を待ち始める。 */
internal fun Moment.utter(text: String, input: InputKind): Answer {
    changeVoice {
        copy(listening = null, saying = emptyList(), sayingDue = null, leaveAfter = false)
    }
    w.reply?.let { supersede(it) }
    val day = w.today()
    change { copy(notice = null, sleepIntent = null, openDay = day) }
    val line = Line(newId(), now, Speaker.USER, input, text)
    changeDay(day) { copy(lines = lines + line) }
    return waitForReply(day)
}

// endregion

// region 返事

private fun Moment.waitForReply(day: LocalDate): Answer {
    val input = if (w.voice.on) InputKind.VOICE else InputKind.TEXT
    val rows = w.days[day]?.lines.orEmpty()
    val asked = rows.lastOrNull { it.speaker == Speaker.USER }
    val before = rows.lastOrNull { it.speaker == Speaker.TWIN && it.id < (asked?.id ?: 0) }
    val line = Line(newId(), now, Speaker.TWIN, input, "", LineStatus.PENDING)
    changeDay(day) { copy(lines = lines + line) }
    changeVoice { copy(muted = false, said = "") }
    val reply = Reply(
        lineId = line.id,
        day = day,
        sentenceDue = now + SENTENCE_LIMIT,
        replyDue = now + REPLY_LIMIT,
        answering = asked?.let { Answering(it.at, before?.status == LineStatus.OK, it.id) }
    )
    change { copy(reply = reply) }
    if (!w.senses.online) {
        fail(Failure.NO_NETWORK)
        return Answer.Done
    }
    think()
    // どこで止められたかは、この頼みに書いて伝えた
    change { copy(cutAfter = null) }
    return Answer.Done
}

/** 頭脳に 1 回聞く。 */
private fun Moment.think() {
    val reply = w.reply ?: return
    val key = w.self.apiKey?.takeIf { w.self.setup.consentedAt != null }
        ?: return fail(Failure.API_KEY_REJECTED)
    val request = reply.request
        ?: w.conversationRequest(w.days[reply.day] ?: Day(reply.day), TOOLS)
    val ask = Ask(ticket(), key, request)
    change {
        copy(
            reply = reply.copy(
                ask = ask,
                request = request,
                retryAt = null,
                roundText = "",
                rest = "",
                calls = emptyList(),
                leaked = false
            )
        )
    }
}

internal fun Moment.thought(id: Long, part: ThoughtPart) {
    // もう頼んでいない考えの続きでも、使った分のお金は数える
    if (part is ThoughtPart.Done) spend(part.tokens)
    if (part is ThoughtPart.Found && part.sources != null) spendSearch()
    when (id) {
        w.reply?.ask?.id -> replyThought(part)
        w.folding?.ask?.id -> foldThought(part)
        w.pondering?.ask?.id -> ponderThought(part)
    }
}

private fun Moment.replyThought(part: ThoughtPart) {
    val reply = w.reply ?: return
    when (part) {
        is ThoughtPart.Delta -> {
            if (reply.leaked) return
            beforeLeak(reply.rest + part.text)?.let { return leak(it) }
            if (part.text.isNotEmpty()) paceWord()
            // 声の返事の出だしだけは、文の終わりを待たずに話し始める
            val opening = w.voice.on && !w.voice.muted && !reply.spoke
            val (sentences, rest) = splitSentences(reply.rest + part.text, opening)
            change {
                copy(reply = reply.copy(roundText = reply.roundText + part.text, rest = rest))
            }
            sentences.forEach(::addSentence)
        }

        is ThoughtPart.ToolCall -> change { copy(reply = reply.copy(calls = reply.calls + part)) }

        ThoughtPart.Searching -> search()

        is ThoughtPart.Found -> change {
            copy(
                reply = reply.copy(
                    swayed = true,
                    found = reply.found + part.sources.orEmpty(),
                    sentenceDue = now + SEARCH_LIMIT
                )
            )
        }

        is ThoughtPart.Cited -> change {
            copy(reply = reply.copy(cited = reply.cited + part.source))
        }

        is ThoughtPart.Done -> endRound(null, part)

        is ThoughtPart.Failed ->
            if (part.failure == Failure.NO_SEARCH) thinkWithoutSearch() else endRound(part.failure)
    }
}

/** 道具を文に書き始めた。その前までの文だけを受け取り、残りは、画面にも声にも記録にも出さない。 */
private fun Moment.leak(before: String) {
    change {
        copy(
            reply = reply?.copy(
                roundText = reply.roundText.removeSuffix(reply.rest) + before,
                rest = before,
                leaked = true
            )
        )
    }
    flushRest()
}

/** 道具が動いていないことを [note] で伝えて、続きを考えてもらう。 */
private fun Moment.nudge(reply: Reply, note: String) {
    if (reply.nudges >= MAX_NUDGES) return fail(Failure.BROKEN_RESPONSE)
    val request = checkNotNull(reply.request)
    val told = listOfNotNull(
        LlmMessage(LlmMessage.Role.ASSISTANT, reply.roundText)
            .takeIf { reply.roundText.isNotBlank() },
        LlmMessage(LlmMessage.Role.USER, note)
    )
    change {
        copy(
            reply = reply.copy(
                nudges = reply.nudges + 1,
                sentenceDue = now + SENTENCE_LIMIT,
                request = request.copy(messages = request.messages + told)
            )
        )
    }
    think()
}

// 「覚えた」と言ったのに、覚える道具を使っていない。1 つの返事で 1 回だけ確かめる
private fun Reply.onlySaysKept() = !recorded && nudges == 0 && saysKept(text)

/** 調べ始めた。黙って待たせないように、まだ何も言っていなければ、ひとこと言う。 */
internal fun Moment.search() {
    flushRest()
    if (w.reply?.spoke == false) addSentence(FallbackLines.LOOKING)
    val reply = w.reply ?: return
    change {
        copy(
            reply = reply.copy(
                looking = true,
                sentenceDue = now + SEARCH_LIMIT,
                replyDue = maxOf(reply.replyDue, now + REPLY_LIMIT)
            )
        )
    }
}

/** 調べものが使えないので、頼みを作り直して、調べずに答えてもらう。 */
private fun Moment.thinkWithoutSearch() {
    // 調べない頼みでも同じ失敗なら、ほかに訳がある
    if (w.searchOff) return endRound(Failure.BROKEN_RESPONSE)
    change { copy(searchOff = true, reply = reply?.copy(request = null, looking = false)) }
    think()
}

private fun Moment.addSentence(sentence: String) {
    val reply = w.reply ?: return
    change {
        copy(
            reply = reply.copy(
                text = reply.text + sentence,
                spoke = reply.spoke || sentence.isNotBlank(),
                looking = reply.looking && sentence.isBlank(),
                sentenceDue = now + SENTENCE_LIMIT
            )
        )
    }
    say(sentence)
}

private fun Moment.flushRest() {
    w.reply?.rest?.ifEmpty { null }?.let {
        change { copy(reply = reply?.copy(rest = "")) }
        addSentence(it)
    }
}

private fun Moment.endRound(failure: Failure?, done: ThoughtPart.Done? = null) {
    flushRest()
    val reply = w.reply ?: return
    val empty = reply.roundText.isBlank() && reply.calls.isEmpty()
    // もう話した後なら、空で終わっても失敗ではない。調べると言っただけなら、まだ答えていない
    val unanswered = !reply.spoke || reply.looking
    val hopeful = if (failure == null) unanswered else failure in RETRIED
    when {
        done?.paused == true -> nextRound(reply, done.raw, emptyList())

        failure == null && reply.leaked && reply.calls.isEmpty() -> nudge(reply, NUDGE)

        empty && hopeful && !reply.retried -> change {
            copy(reply = reply.copy(ask = null, retried = true, retryAt = now + RETRY_GAP))
        }

        failure != null -> fail(failure)

        reply.calls.isEmpty() -> when {
            reply.looking -> fail(Failure.BROKEN_RESPONSE)
            reply.onlySaysKept() -> nudge(reply, NOT_KEPT)
            else -> finishReply()
        }

        else -> useTools(reply, done?.raw)
    }
}

/** 道具を使い、結果を持って次の回へ進む。使うのも心の中なので、途中で割り込まれない。 */
private fun Moment.useTools(before: Reply, raw: JsonArray?) {
    val errands = mutableMapOf<Int, Errand>()
    val results = before.calls.mapIndexed { i, call ->
        if (call.name !in ERRAND_TOOLS) return@mapIndexed ToolResult(call.id, use(call))
        when (val trip = setOut(call, twin)) {
            is Trip.Stay -> ToolResult(call.id, trip.reason)

            is Trip.Out -> {
                errands[i] = trip.errand
                ToolResult(call.id, "")
            }
        }
    }
    if (errands.isNotEmpty()) return awaitErrands(Outing(results, errands, raw))
    val reply = w.reply ?: return
    // もう話し終えていれば、結果を聞かなくてよい道具のために聞き直さない
    val answered = reply.spoke && !reply.looking && !reply.leaked
    if (answered && !reply.onlySaysKept() &&
        reply.calls.all { it.name in LAST_TOOLS }
    ) {
        return finishReply()
    }
    nextRound(reply, raw, results)
}

/** 届いたものと道具の結果を足して、続きを考えてもらう。 */
internal fun Moment.nextRound(reply: Reply, raw: JsonArray?, results: List<ToolResult>) {
    if (reply.round + 1 >= MAX_ROUNDS) {
        // 黙って終わると、頼みが済んだのか分からない
        change { copy(reply = reply.copy(overloaded = true)) }
        addSentence(FallbackLines.OVERLOADED)
        return finishReply()
    }
    val request = checkNotNull(reply.request)
    val told = listOfNotNull(
        LlmMessage(LlmMessage.Role.ASSISTANT, reply.roundText, toolCalls = reply.calls, raw = raw),
        // 一休みの続きを頼むときは、何も足さない
        LlmMessage(LlmMessage.Role.USER, "", toolResults = results).takeIf { results.isNotEmpty() }
    )
    change {
        copy(
            reply = reply.copy(
                round = reply.round + 1,
                request = request.copy(messages = request.messages + told)
            )
        )
    }
    think()
}

private fun Moment.finishReply() {
    val reply = w.reply ?: return
    if (reply.text.isBlank()) return fail(Failure.BROKEN_RESPONSE)
    close(reply, reply.text, LineStatus.OK)
    change {
        copy(
            troubles = 0,
            answeredUntil = reply.lineId,
            // 打ち切った返事では、済ませた操作を伝えていない。次の返事に引き継ぐ
            finishedTools = if (reply.overloaded) finishedTools else emptyList()
        )
    }
    // 画面を見ておらず、声でも伝えていなければ、後から知らせる
    val heard = w.voice.on && !w.voice.muted
    if (reply.swayed && !w.senses.visible && !heard) {
        change { copy(news = News(reply.lineId, reply.text)) }
    }
    finishIntroduction()
}

private fun Moment.fail(failure: Failure) {
    val reply = w.reply ?: return
    change {
        copy(
            troubles = if (failure in TROUBLES) troubles + 1 else troubles,
            notice = Notice.of(failure) ?: notice
        )
    }
    if (reply.text.isBlank()) {
        val line = FallbackLines.lineFor(failure)
        close(reply, line, LineStatus.FAILED, failure)
        say(line)
    } else if (reply.looking || reply.leaked) {
        // 「調べるね」や「覚えるね」と言ったまま、黙って終わらない
        val line = if (reply.leaked) FallbackLines.UNDONE else FallbackLines.NOT_FOUND
        close(reply, reply.text + line, LineStatus.FAILED, failure)
        say(line)
    } else {
        close(reply, reply.text + FallbackLines.CUT_MARK, LineStatus.CUT)
    }
}

// 次の発言が来たので、前の返事をやめる
private fun Moment.supersede(reply: Reply) {
    val failure = Failure.SUPERSEDED
    if (reply.text.isBlank()) {
        close(reply, FallbackLines.lineFor(failure), LineStatus.FAILED, failure)
    } else {
        // まだ答え終えていない話だと分かるように、原因も残す
        close(reply, reply.text + FallbackLines.CUT_MARK, LineStatus.CUT, failure)
    }
}

private fun Moment.close(reply: Reply, text: String, status: LineStatus, failure: Failure? = null) {
    change { copy(reply = null) }
    if (w.days[reply.day]?.lines?.any { it.id == reply.lineId } == true) {
        changeDay(reply.day) {
            copy(
                lines = lines.map {
                    if (it.id != reply.lineId) return@map it
                    it.copy(
                        text = text,
                        status = status,
                        failure = failure,
                        sources = reply.sources()
                    )
                }
            )
        }
    }
    fold(reply.day)
}

/** 画面に出すページ。もとにしたと言われたものがなければ、読んだものを出す。 */
private fun Reply.sources(): List<Source> = if (looking ||
    leaked
) {
    emptyList()
} else {
    (shops + cited.ifEmpty { found }).distinctBy { it.url }.take(MAX_SOURCES)
}

internal fun Moment.passReply() {
    val reply = w.reply ?: return
    when {
        reply.replyDue <= now || reply.sentenceDue <= now -> fail(Failure.DEADLINE)
        reply.retryAt != null && reply.retryAt <= now -> think()
    }
}

// endregion

// region まとめる

/** 古い往復がたまっていたら、まとめ始める。できなくても、そのままの往復を送り続ける。 */
private fun Moment.fold(date: LocalDate) {
    if (w.folding != null || w.self.setup.consentedAt == null) return
    val day = w.days[date] ?: return
    val key = w.self.apiKey ?: return
    val plan = foldPlan(day) ?: return
    val folding = Folding(
        ask = Ask(ticket(), key, summaryRequest(day, plan, w.zone)),
        day = date,
        sources = plan.lines.map { it.id },
        until = plan.until,
        basedOn = day.summarizedUntil,
        due = now + FOLD_LIMIT
    )
    change { copy(folding = folding) }
}

private fun Moment.foldThought(part: ThoughtPart) {
    val folding = w.folding ?: return
    when (part) {
        is ThoughtPart.Delta ->
            change { copy(folding = folding.copy(text = folding.text + part.text)) }

        is ThoughtPart.ToolCall, ThoughtPart.Searching, is ThoughtPart.Found,
        is ThoughtPart.Cited -> Unit

        is ThoughtPart.Failed -> change { copy(folding = null) }

        is ThoughtPart.Done -> {
            change { copy(folding = null) }
            val text = folding.text.trim()
            val day = w.days[folding.day] ?: return
            val known = day.lines.map { it.id }.toSet()
            if (text.isEmpty() || day.summarizedUntil != folding.basedOn) return
            if (!known.containsAll(folding.sources)) return
            changeDay(folding.day) { copy(summary = text, summarizedUntil = folding.until) }
            // 話を忘れて要約を捨てた後は、古い往復がたまっているので、追いつくまで続ける
            fold(folding.day)
        }
    }
}

private fun Moment.ponderThought(part: ThoughtPart) {
    val pondering = w.pondering ?: return
    when (part) {
        is ThoughtPart.Delta ->
            change { copy(pondering = pondering.copy(text = pondering.text + part.text)) }

        is ThoughtPart.ToolCall, ThoughtPart.Searching, is ThoughtPart.Found,
        is ThoughtPart.Cited -> Unit

        is ThoughtPart.Failed -> change { copy(pondering = null) }

        is ThoughtPart.Done -> pondered(pondering)
    }
}

// endregion
