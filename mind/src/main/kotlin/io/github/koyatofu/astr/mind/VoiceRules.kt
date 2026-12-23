package io.github.koyatofu.astr.mind

import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** 無言のまま、声の会話を終えるまでの時間。 */
private val SILENCE_LIMIT = 10.seconds

/** 話し始めた後に、耳が黙り込んだとみなすまでの時間。 */
private val STUCK_LIMIT = 15.seconds

/** 耳を開け直すまでの間。前の耳がマイクを手放すのを待つ。 */
private val REOPEN_GAP = 300.milliseconds

/** 1 文の読み上げを待つ時間。始まるまでの分と、1 文字あたりの分。 */
private val SPEAK_START = 10.seconds
private val SPEAK_PER_CHAR = 400.milliseconds

/**
 * 呼ばれた。どの呼び出し口も 1 つのボタンとして働き、意味は今の様子で決まる。
 *
 * 待っていれば話し始め、話していれば止めて聞き、聞いていれば終える（誤って呼んだときに、すぐ止められる）。
 */
internal fun Moment.called(by: Door) {
    if (by == Door.NAME && w.voice.on) return
    change { copy(lesson = null) }
    when {
        w.voice.saying.isNotEmpty() -> stopSpeaking()
        w.voice.on -> endVoice()
        else -> startVoice(by)
    }
}

/** 声の会話を始める。 */
internal fun Moment.startVoice(by: Door): Answer {
    change { copy(notice = null) }
    if (w.self.apiKey == null) return noKey()
    earProblem()?.let {
        change { copy(notice = Notice.of(it)) }
        return refused("聞けない: $it")
    }
    changeVoice { Voice(on = true) }
    change { copy(openDay = openDay ?: today()) }
    // 画面を見ていないかもしれないので、気づいたことを音で返す
    if (by != Door.SCREEN) enqueue(null)
    return Answer.Done
}

/** 今聞けないなら、その理由。 */
internal fun Moment.earProblem(): EarProblem? = when {
    w.sealed -> EarProblem.QUIET

    !w.senses.micAllowed -> EarProblem.PERMISSION

    w.senses.hearing == Hearing.NONE -> EarProblem.UNAVAILABLE

    w.senses.hearing == Hearing.OUTSIDE_ONLY &&
        w.self.voiceOutside != VoiceOutside.ALLOWED -> EarProblem.LEAVES_DEVICE

    else -> null
}

/** 読み上げをすぐ止めて、聞き始める。残りの返事は文字だけで受け取る。 */
internal fun Moment.stopSpeaking(): Answer {
    if (w.voice.saying.isEmpty()) return refused("話していない")
    changeVoice {
        copy(saying = emptyList(), sayingDue = null, muted = true, leaveAfter = false)
    }
    if (w.voice.on) listen()
    return Answer.Done
}

/** 声の会話をやめる。待っている返事は、文字で受け取る。 */
internal fun Moment.endVoice(): Answer {
    if (!w.voice.on) return refused("声の会話中でない")
    return done { leaveVoice() }
}

internal fun Moment.leaveVoice(reason: Notice? = null) {
    changeVoice { Voice() }
    if (reason != null) change { copy(notice = reason) }
}

/** 入力欄に送っていない文字があるか。ある間は、無言でも聞くのをやめない。 */
internal fun Moment.draft(present: Boolean): Answer {
    if (w.draft != present) {
        change { copy(draft = present) }
        val listening = w.voice.listening
        // 話している途中なら、黙ったときの時計をそのままにする
        if (!present && listening != null && listening.hearing == null) {
            changeVoice { copy(listening = listening.copy(silenceAt = now + SILENCE_LIMIT)) }
        }
    }
    return Answer.Done
}

private fun Moment.listen() {
    earProblem()?.let { return leaveVoice(Notice.of(it)) }
    val listening = Listening(ticket(), openAt = now, silenceAt = now + SILENCE_LIMIT)
    changeVoice { copy(listening = listening) }
}

/** 声の会話中に手が空いたら、次に何をするかを決める。 */
internal fun Moment.settleVoice() {
    val voice = w.voice
    if (!voice.on || voice.saying.isNotEmpty() || voice.listening != null) return
    if (w.reply != null) return
    if (voice.leaveAfter) leaveVoice() else listen()
}

internal fun Moment.passVoice() {
    val voice = w.voice
    voice.sayingDue?.let { due ->
        if (due <= now) voice.saying.firstOrNull()?.let { said(it.id, ok = false) }
    }
    val listening = voice.listening ?: return
    when {
        listening.stuckAt != null && listening.stuckAt <= now ->
            leaveVoice(Notice.MIC_UNAVAILABLE)

        listening.silenceAt != null && listening.silenceAt <= now ->
            // 送っていない文字がある間は聞き続け、欄が空になったら数え直す
            if (w.draft) {
                changeVoice { copy(listening = listening.copy(silenceAt = null)) }
            } else {
                leaveVoice()
            }
    }
}

// region 耳

internal fun Moment.heard(session: Long, what: Sound) {
    w.lesson?.let { lesson ->
        if (lesson.session == session) return heardInLesson(lesson, what)
    }
    if (what == Sound.Name) {
        // 呼ばれた時に、待っていたとは限らない。遅れて届いた声では始めない
        if (waitsForName(w) && !w.voice.on && w.voice.saying.isEmpty()) called(Door.NAME)
        return
    }
    val listening = w.voice.listening?.takeIf { it.session == session } ?: return
    when (what) {
        is Sound.Partial -> if (what.text.isNotBlank()) {
            changeVoice {
                copy(
                    listening = listening.copy(
                        hearing = what.text,
                        silenceAt = null,
                        stuckAt = now + STUCK_LIMIT
                    )
                )
            }
        }

        is Sound.Utterance ->
            if (what.text.isBlank()) reopen(listening) else hear(what.text.trim(), what.waited)

        Sound.Silence -> reopen(listening)

        is Sound.Trouble -> leaveVoice(Notice.of(what.problem))

        Sound.Name, is Sound.Sample -> Unit
    }
}

private fun Moment.hear(text: String, waited: Duration?) {
    if (w.self.apiKey == null) {
        leaveVoice()
        noKey()
    } else {
        change { copy(pace = Pace(waited, askedAt = now)) }
        utter(text, InputKind.VOICE)
    }
}

// 耳は 10 秒より早く諦めることがある。無言の時計はそのままで、聞き直す
private fun Moment.reopen(listening: Listening) {
    val silenceAt = if (listening.hearing != null) now + SILENCE_LIMIT else listening.silenceAt
    val next = Listening(ticket(), openAt = now + REOPEN_GAP, silenceAt = silenceAt)
    changeVoice { copy(listening = next) }
}

private fun Moment.heardInLesson(lesson: Lesson, what: Sound) {
    when (what) {
        is Sound.Sample -> sampled(lesson, what.text)

        is Sound.Trouble -> {
            change { copy(lesson = null, notice = Notice.of(what.problem)) }
        }

        else -> Unit
    }
}

// endregion

// region 口

internal fun Moment.say(sentence: String) {
    if (!w.voice.on || w.voice.muted || w.sealed) return
    val text = spokenForm(sentence) ?: return
    enqueue(text)
    val pace = w.pace
    if (pace != null && pace.wordAt != null && pace.sayingId == null) {
        change { copy(pace = pace.copy(sayingId = voice.saying.last().id)) }
    }
}

private fun Moment.enqueue(text: String?) {
    val saying = Saying(ticket(), text)
    changeVoice {
        copy(saying = this.saying + saying, sayingDue = sayingDue ?: (now + limitOf(saying)))
    }
}

/** 最初の文字が届いた。 */
internal fun Moment.paceWord() {
    val pace = w.pace?.takeIf { it.wordAt == null && w.voice.on } ?: return
    change { copy(pace = pace.copy(wordAt = now)) }
}

internal fun Moment.began(id: Long) {
    val pace = w.pace?.takeIf { it.sayingId == id && it.voiceAt == null } ?: return
    change { copy(pace = pace.copy(voiceAt = now)) }
}

internal fun Moment.said(id: Long, ok: Boolean) {
    val voice = w.voice
    if (voice.saying.firstOrNull()?.id != id) return
    val rest = voice.saying.drop(1)
    changeVoice {
        copy(saying = rest, sayingDue = rest.firstOrNull()?.let { now + limitOf(it) })
    }
    // 合図の音が出せなくても、会話には困らない
    if (!ok && voice.saying.first().text != null) {
        change { copy(notice = Notice.VOICE_OUTPUT_FAILED) }
    }
}

private fun limitOf(saying: Saying): Duration =
    SPEAK_START + SPEAK_PER_CHAR * (saying.text?.length ?: 0)

// endregion
