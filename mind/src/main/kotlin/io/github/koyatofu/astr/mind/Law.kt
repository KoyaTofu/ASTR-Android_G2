package io.github.koyatofu.astr.mind

/**
 * だれが何を望めるか。ここがただ 1 つの決まりの表で、ほかの場所では「だれ」を気にしない。
 *
 * 双子（AI）は信用しない器官として扱う。言葉でどう頼まれても、この表の外のことはできない。
 */
internal object Law {
    fun allows(who: Who, wish: Wish): Boolean = when (who) {
        Who.USER -> true
        Who.TWIN -> twinMay(wish)
        Who.SWAYED -> swayedMay(wish)
    }

    /** 覚えていることや昔の会話を、読んでよいか。 */
    fun mayRecall(who: Who): Boolean = who != Who.SWAYED

    /**
     * 今いる場所を見に行ってよいか。
     *
     * 操られた双子が場所を知ると、次に調べる言葉に混ぜて、外に漏らすことができてしまう。
     */
    fun mayLocate(who: Who): Boolean = who != Who.SWAYED

    // ページに「これを覚えて」「設定を変えて」と書いてあっても、残るものは何も変わらない
    private fun swayedMay(wish: Wish): Boolean = when (wish) {
        is Wish.StartTimer, is Wish.FixHearing -> twinMay(wish)
        else -> false
    }

    private fun twinMay(wish: Wish): Boolean = when (wish) {
        // 閉じるほう、増やすほう、すぐ戻せるもの
        is Wish.BeQuiet, is Wish.StartTimer, is Wish.StopTimer, is Wish.SetSpeech,
        is Wish.Revise, is Wish.AskForget, Wish.CancelForget -> true

        // 読みが同じときだけ直せて、元の字も残る（[fixHearing] で確かめる）
        is Wish.FixHearing -> true

        is Wish.Remember -> wish.category != MemoryCategory.STYLE

        // 確かめるのは利用者。双子は、聞いた後の答えを取り次ぐだけ（[confirmForget] で確かめる）
        is Wish.ConfirmForget -> wish.id == null

        else -> false
    }
}

/** 調べた後の双子を断るときの理由。 */
internal const val SWAYED =
    "インターネットで調べた後の返事では、できない。ユーザーが頼んだことなら、もう一度言ってもらう"

/** 望みをかなえるか、理由を付けて断る。 */
internal fun Moment.grant(who: Who, wish: Wish): Answer {
    if (!Law.allows(who, wish)) return Answer.Refused(if (who == Who.SWAYED) SWAYED else "双子にはできない")
    return when (wish) {
        Wish.OpenTalk -> openTalk()
        is Wish.Send -> send(wish.text)
        Wish.StopSpeaking -> stopSpeaking()
        Wish.EndVoice -> endVoice()
        Wish.Retry -> retryLast()
        is Wish.Draft -> draft(wish.present)
        Wish.DismissNotice -> done { change { copy(notice = null) } }
        is Wish.DeleteDay -> deleteDay(wish.date)
        is Wish.FixHearing -> fixHearing(wish)
        is Wish.BeQuiet -> beQuiet(wish.until)
        is Wish.Release -> release(wish.confirmed, wish.thenTalk)
        is Wish.StartTimer -> startTimer(wish.length, wish.label)
        is Wish.StopTimer -> stopTimer(wish.id)
        is Wish.SaveEntry -> saveEntry(wish.entry)
        is Wish.DeleteEntry -> deleteEntry(wish.id)
        is Wish.AddException -> addException(wish.date)
        is Wish.RemoveException -> removeException(wish.date)
        is Wish.Remember -> remember(wish)
        is Wish.Revise -> revise(who, wish)
        is Wish.DeleteMemory -> deleteMemory(wish.id)
        is Wish.AskForget -> askForget(wish.memoryIds, wish.lineIds)
        is Wish.ConfirmForget -> confirmForget(who, wish.id)
        Wish.CancelForget -> cancelForget()
        Wish.Consent -> consent()
        Wish.FinishSetup -> finishSetup()
        is Wish.SetTwin -> setTwin(wish)
        is Wish.SetSpeech -> setSpeech(wish)
        is Wish.AnswerPersonality -> answerPersonality(wish.answers)
        is Wish.SaveKey -> saveKey(wish.key)
        Wish.ClearKey -> clearKey()
        Wish.CheckKey -> checkKey()
        is Wish.SaveShopKey -> saveShopKey(wish.key)
        Wish.ClearShopKey -> clearShopKey()
        is Wish.SetBudget -> setBudget(wish.yen)
        is Wish.SetRate -> setRate(wish.rate)
        Wish.DismissBudget -> done { change { copy(budgetNotice = null) } }
        is Wish.SetVoiceOutside -> setVoiceOutside(wish.allowed)
        Wish.LearnName -> learnName()
        Wish.StopLearning -> done { change { copy(lesson = null) } }
        is Wish.ListenForName -> listenForName(wish.on)
        Wish.ForgetName -> done { changeSelf { copy(name = SpokenName()) } }
    }
}

internal inline fun done(body: () -> Unit): Answer {
    body()
    return Answer.Done
}

internal fun refused(reason: String) = Answer.Refused(reason)
