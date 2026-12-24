package io.github.koyatofu.astr.mind

import java.time.LocalDate
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** 1 つの返事で AI に聞く回数の上限。道具の呼び出しが終わらなくなるのを防ぐ。 */
private const val MAX_ROUNDS = 5

/** 「AI につながらない」を出すまでの、続けての失敗の数。 */
const val TROUBLE_LIMIT = 2
private const val NOTHING_TO_RETRY = "送り直すものがない"

private val SENTENCE_LIMIT = 10.seconds
private val REPLY_LIMIT = 60.seconds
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
                calls = emptyList()
            )
        )
    }
}

internal fun Moment.thought(id: Long, part: ThoughtPart) {
    // もう頼んでいない考えの続きでも、使った分のお金は数える
    if (part is ThoughtPart.Done) spend(part.tokens)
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

        is ThoughtPart.Done -> endRound(null)

        is ThoughtPart.Failed -> endRound(part.failure)
    }
}

private fun Moment.addSentence(sentence: String) {
    val reply = w.reply ?: return
    change {
        copy(
            reply = reply.copy(
                text = reply.text + sentence,
                spoke = reply.spoke || sentence.isNotBlank(),
                sentenceDue = now + SENTENCE_LIMIT
            )
        )
    }
    say(sentence)
}

private fun Moment.endRound(failure: Failure?) {
    w.reply?.rest?.ifEmpty { null }?.let {
        change { copy(reply = reply?.copy(rest = "")) }
        addSentence(it)
    }
    val reply = w.reply ?: return
    val empty = reply.roundText.isBlank() && reply.calls.isEmpty()
    // もう話した後なら、空で終わっても失敗ではない
    val hopeful = if (failure == null) !reply.spoke else failure in RETRIED
    when {
        empty && hopeful && !reply.retried -> change {
            copy(reply = reply.copy(ask = null, retried = true, retryAt = now + RETRY_GAP))
        }

        failure != null -> fail(failure)

        reply.calls.isEmpty() -> finishReply()

        else -> useTools(reply)
    }
}

/** 道具を使い、結果を持って次の回へ進む。使うのも心の中なので、途中で割り込まれない。 */
private fun Moment.useTools(before: Reply) {
    val results = before.calls.map { call -> ToolResult(call.id, use(call)) }
    val reply = w.reply ?: return
    // もう話し終えていれば、結果を聞かなくてよい道具のために聞き直さない
    if (reply.spoke && reply.calls.all { it.name in LAST_TOOLS }) return finishReply()
    if (reply.round + 1 >= MAX_ROUNDS) {
        // 黙って終わると、頼みが済んだのか分からない
        change { copy(reply = reply.copy(overloaded = true)) }
        addSentence(FallbackLines.OVERLOADED)
        return finishReply()
    }
    val request = checkNotNull(reply.request)
    val told = listOf(
        LlmMessage(LlmMessage.Role.ASSISTANT, reply.roundText, toolCalls = reply.calls),
        LlmMessage(LlmMessage.Role.USER, "", toolResults = results)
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
                    it.copy(text = text, status = status, failure = failure)
                }
            )
        }
    }
    fold(reply.day)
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

        is ThoughtPart.ToolCall -> Unit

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

        is ThoughtPart.ToolCall -> Unit

        is ThoughtPart.Failed -> change { copy(pondering = null) }

        is ThoughtPart.Done -> pondered(pondering)
    }
}

// endregion
