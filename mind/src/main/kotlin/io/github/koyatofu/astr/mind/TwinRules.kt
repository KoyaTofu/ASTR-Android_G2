package io.github.koyatofu.astr.mind

import java.time.YearMonth
import kotlin.time.Duration.Companion.seconds

const val NAME_LENGTH = 20
const val NOTE_LENGTH = 100
const val MAX_BUDGET_YEN = 1_000_000
const val MAX_USD_JPY_RATE = 10_000

/** 名前の練習で聞く回数。 */
const val LESSON_SAMPLES = 3
private const val PERSONALITY_LENGTH = 300
private const val CHOICES = 3
private const val UNCHANGED = "変わっていない"
private val MURMURS = setOf("ん", "あ", "え", "う", "お", "は", "っ", "えっと")
private val LESSON_LIMIT = 30.seconds
private val KEY_LIMIT = 15.seconds
private val PONDER_LIMIT = 60.seconds

// region はじめての設定

internal fun Moment.consent(): Answer {
    if (w.self.setup.consentedAt != null) return refused("もう同意している")
    return done { changeSelf { copy(setup = setup.copy(consentedAt = now)) } }
}

internal fun Moment.finishSetup(): Answer = when {
    w.self.setup.consentedAt == null -> refused("先に同意が要る")
    w.self.setup.doneAt != null -> refused("もう終えている")
    else -> done { changeSelf { copy(setup = setup.copy(doneAt = now)) } }
}

internal fun Moment.finishIntroduction() {
    if (w.self.setup.awaitsIntroduction) {
        changeSelf { copy(setup = setup.copy(introducedAt = now)) }
    }
}

// endregion

// region 双子

private fun Moment.changeTwin(body: Twin.() -> Twin): Answer {
    if (w.self.twin.body() == w.self.twin) return refused(UNCHANGED)
    return done { changeSelf { copy(twin = twin.body()) } }
}

/** 空の名前は「なし」にする。 */
internal fun Moment.setTwin(wish: Wish.SetTwin): Answer {
    val name = wish.name.trim()
    if (name.length > NAME_LENGTH) return refused("名前が長すぎる。$NAME_LENGTH 字まで")
    if (name.any { it == '\n' || it == '\r' }) return refused("名前に改行がある")
    val renamed = name.ifEmpty { null } != w.self.twin.name
    val answer = changeTwin {
        copy(name = name.ifEmpty { null }, color = wish.color, shape = wish.shape)
    }
    // 名前が変わったら、前の名前の聞こえ方では呼べない
    if (renamed && answer == Answer.Done) changeSelf { copy(name = SpokenName()) }
    return answer
}

/** 渡された項目だけを変え、空の文字なら「なし」にする。 */
internal fun Moment.setSpeech(wish: Wish.SetSpeech): Answer {
    val short = listOf(wish.dialect, wish.callMe)
    return when {
        wish == Wish.SetSpeech() -> refused("変えるものがない")

        short.any { it.orEmpty().trim().length > NAME_LENGTH } ->
            refused("長すぎる。$NAME_LENGTH 字まで")

        wish.replyNote.orEmpty().trim().length > NOTE_LENGTH ->
            refused("長すぎる。$NOTE_LENGTH 字まで")

        else -> changeTwin {
            copy(
                politeness = wish.politeness ?: politeness,
                dialect = wish.dialect.orOld(dialect),
                callMe = wish.callMe.orOld(callMe),
                replyNote = wish.replyNote.orOld(replyNote)
            )
        }
    }
}

private fun String?.orOld(old: String?) = if (this == null) old else trim().ifEmpty { null }

/** 性格の質問に答える。前の答えから作った性格の土台は消す。 */
internal fun Moment.answerPersonality(answers: PersonalityAnswers): Answer = when {
    answers.isEmpty -> refused("答えがない")
    answers.all.any { it != null && it !in 0 until CHOICES } -> refused("答えの値がおかしい")
    answers == w.self.twin.answers -> refused(UNCHANGED)
    else -> changeTwin { copy(answers = answers, personality = null) }
}

/** 性格の土台がまだなければ、考え始める。同じ答えで二度は試さない。 */
internal fun Moment.ponder() {
    val answers = w.self.twin.answers
    w.pondering?.let { if (it.answers != answers) change { copy(pondering = null) } }
    val key = w.self.apiKey ?: return
    val ready = w.pondering == null && w.self.twin.personality == null &&
        !answers.isEmpty && answers != w.ponderedFor && w.senses.online &&
        w.self.setup.consentedAt != null
    if (!ready) return
    val ask = Ask(ticket(), key, personalityRequest(answers))
    change {
        copy(
            pondering = Pondering(ask, answers, due = now + PONDER_LIMIT),
            ponderedFor = answers
        )
    }
}

internal fun Moment.pondered(pondering: Pondering) {
    change { copy(pondering = null) }
    val text = pondering.text.trim()
    if (text.isEmpty() || text.length > PERSONALITY_LENGTH) return
    changeSelf { copy(twin = twin.copy(personality = text)) }
}

// endregion

// region API キー

internal fun Moment.saveKey(key: ApiKey): Answer {
    val trimmed = ApiKey(key.value.trim())
    if (trimmed.value.isEmpty()) return refused("API キーが空")
    if (w.self.apiKey != null) return refused("先に保存済みの API キーを消す")
    return tryKey(trimmed, saves = true)
}

internal fun Moment.saveShopKey(key: ApiKey): Answer {
    val trimmed = ApiKey(key.value.trim())
    if (trimmed.value.isEmpty()) return refused("お店探しの API キーが空")
    if (w.self.shopKey != null) return refused("先に保存済みのお店探しの API キーを消す")
    return tryKey(trimmed, saves = true, KeyUse.SHOPS)
}

internal fun Moment.checkKey(): Answer {
    val key = w.self.apiKey ?: return refused("API キーがない")
    return tryKey(key, saves = false)
}

private fun Moment.tryKey(key: ApiKey, saves: Boolean, use: KeyUse = KeyUse.CLAUDE): Answer {
    // 同意するまで、API キーの確認でも、外には何も送らない
    if (w.self.setup.consentedAt == null) return refused("まだ同意していない")
    if (w.keyTrial != null) return refused("確かめている途中")
    val trial = KeyTrial(ticket(), key, saves, now + KEY_LIMIT, use)
    return done {
        change {
            when (use) {
                KeyUse.CLAUDE -> copy(keyTrial = trial, keyStatus = KeyStatus.NotChecked)
                KeyUse.SHOPS -> copy(keyTrial = trial, shopKeyStatus = KeyStatus.NotChecked)
            }
        }
    }
}

internal fun Moment.keyTried(id: Long, failure: Failure?) {
    val trial = w.keyTrial?.takeIf { it.id == id } ?: return
    val status = failure?.let(KeyStatus::Unusable) ?: KeyStatus.Usable
    if (trial.use == KeyUse.SHOPS) {
        change { copy(keyTrial = null, shopKeyStatus = status) }
        if (failure == null) {
            changeSelf { copy(shopKey = trial.key) }
            change { copy(notice = notice.takeUnless { it in SHOP_KEY_NOTICES }) }
        }
        return
    }
    change {
        copy(
            keyTrial = null,
            // 設定を直してからキーを確かめたら、また調べてみる
            searchOff = searchOff && failure != null,
            keyStatus = status
        )
    }
    if (failure == null && trial.saves) changeSelf { copy(apiKey = trial.key) }
}

internal fun Moment.passKey() {
    w.keyTrial?.let { if (it.due <= now) keyTried(it.id, Failure.DEADLINE) }
}

internal fun Moment.clearKey(): Answer = done {
    changeSelf { copy(apiKey = null) }
    change {
        copy(
            keyStatus = KeyStatus.NotChecked,
            keyTrial = keyTrial?.takeIf { it.use != KeyUse.CLAUDE }
        )
    }
}

private val SHOP_KEY_NOTICES = setOf(Notice.NO_SHOP_KEY, Notice.SHOP_KEY_REJECTED)

internal fun Moment.clearShopKey(): Answer = done {
    changeSelf { copy(shopKey = null) }
    change {
        copy(
            shopKeyStatus = KeyStatus.NotChecked,
            keyTrial = keyTrial?.takeIf { it.use != KeyUse.SHOPS },
            notice = notice.takeUnless { it in SHOP_KEY_NOTICES }
        )
    }
}

// endregion

// region お金

/** 100 万トークンあたりの単価。100 万分の 1 ドル単位（0.10 ドルなら 100,000）。 */
private object Price {
    const val INPUT = 100_000L
    const val OUTPUT = 500_000L
    const val CACHE_WRITE = 125_000L
    const val CACHE_READ = 10_000L
    const val PER = 1_000_000L

    /** 1 回調べるごと（0.01 ドル）。調べられなかった回は、かからない。 */
    const val SEARCH = 10_000L
}

internal fun costOf(tokens: Tokens): Long {
    val scaled = tokens.input * Price.INPUT + tokens.output * Price.OUTPUT +
        tokens.cacheWrite * Price.CACHE_WRITE + tokens.cacheRead * Price.CACHE_READ
    return (scaled + Price.PER / 2) / Price.PER
}

/** 使った分を足し、目安額に届いたら、月に 1 回だけ知らせる。 */
internal fun Moment.spend(tokens: Tokens) = spend(1, costOf(tokens))

internal fun Moment.spendSearch() = spend(0, Price.SEARCH)

private fun Moment.spend(calls: Int, microUsd: Long) {
    val month = now.toMonth(w.zone)
    changeSelf {
        val spent = money.spentIn(month)
        val next = Spent(spent.calls + calls, spent.microUsd + microUsd)
        copy(money = money.copy(months = money.months + (month.toString() to next)))
    }
    tellBudget(month)
}

private fun Moment.tellBudget(month: YearMonth) {
    val money = w.self.money
    val percent = money.yenIn(month) * 100 / money.budgetYen
    val level = BudgetNotice.entries.lastOrNull { percent >= it.percent } ?: return
    if (money.told[level] == month.toString()) return
    // 100% を知らせたら、80% も済んだことにする
    val told = BudgetNotice.entries.filter { it <= level }.associateWith { month.toString() }
    changeSelf { copy(money = this.money.copy(told = this.money.told + told)) }
    change { copy(budgetNotice = level) }
}

internal fun Moment.setBudget(yen: Int): Answer {
    if (yen !in 1..MAX_BUDGET_YEN) return refused("目安額が範囲の外: $yen")
    changeSelf { copy(money = money.copy(budgetYen = yen)) }
    tellBudget(now.toMonth(w.zone))
    return Answer.Done
}

internal fun Moment.setRate(rate: Int): Answer {
    if (rate !in 1..MAX_USD_JPY_RATE) return refused("ドル円レートが範囲の外: $rate")
    changeSelf { copy(money = money.copy(usdJpyRate = rate)) }
    tellBudget(now.toMonth(w.zone))
    return Answer.Done
}

// endregion

internal fun Moment.setVoiceOutside(allowed: Boolean): Answer = done {
    val choice = if (allowed) VoiceOutside.ALLOWED else VoiceOutside.DENIED
    changeSelf { copy(voiceOutside = choice) }
}

// region 名前で呼ぶ

/** 名前の練習を始める。何回か呼んでもらい、耳にどう聞こえるかを覚える。 */
internal fun Moment.learnName(): Answer = when {
    w.sealed -> refused("聞かないモード中")

    !w.senses.micAllowed -> refused("マイクの権限がない")

    !w.senses.nameEar -> refused("名前を聞く準備ができていない")

    w.voice.on -> refused("声の会話中")

    else -> done {
        val lesson = Lesson(ticket(), emptyList(), now + LESSON_LIMIT)
        change { copy(lesson = lesson) }
    }
}

internal fun Moment.sampled(lesson: Lesson, text: String) {
    val sample = text.trim()
    // 息や相づちは、名前を呼んだとはみなさない
    if (sample.isEmpty() || sample in MURMURS) return
    val next = lesson.copy(samples = lesson.samples + sample, due = now + LESSON_LIMIT)
    if (next.samples.size < LESSON_SAMPLES) {
        change { copy(lesson = next) }
    } else {
        change { copy(lesson = null) }
        changeSelf { copy(name = SpokenName(listening = true, samples = next.samples.toSet())) }
    }
}

internal fun Moment.listenForName(on: Boolean): Answer {
    if (on && !w.self.name.known) return refused("先に名前を呼ぶ練習が要る")
    return done { changeSelf { copy(name = name.copy(listening = on)) } }
}

// endregion
