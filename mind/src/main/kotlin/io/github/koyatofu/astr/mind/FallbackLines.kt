package io.github.koyatofu.astr.mind

/** AI が答えられないときの、決まった文。AI もネットも使わずに出せる。 */
object FallbackLines {
    /** 途中まで届いた返事の終わりに付ける印。 */
    const val CUT_MARK = "（途中で止まりました）"

    /** 道具を使う回数が上限に届いたときに、返事の終わりに足す文。 */
    const val OVERLOADED = "ごめん、今いっぱいいっぱいなんだ。少しずつ頼んでくれる？"

    /** 双子が何も言わずに調べ始めたときに、代わりに言う文。 */
    const val LOOKING = "ちょっと調べてみるね。"

    /** 調べると言ったのに、答えまで届かなかったときの文。 */
    const val NOT_FOUND = "ごめん、うまく調べられなかった。もう一回頼んでくれる？"

    /** 話した後で、頼みが済んでいないと分かったときの文。 */
    const val UNDONE = "ごめん、今の頼みは、できていないみたい。もう一回言ってくれる？"

    fun lineFor(failure: Failure): String = when (failure) {
        Failure.NO_NETWORK -> "今ネットにつながっていないみたい。つながったら、また話そう。"

        Failure.DEADLINE, Failure.UNAVAILABLE, Failure.BROKEN_RESPONSE,
        Failure.NO_SEARCH ->
            "ごめん、失敗した。もう一回やって"

        Failure.API_KEY_REJECTED -> "Claude の API キーが使えないみたい。設定を確かめてね。"

        Failure.NO_CREDIT -> "Claude の残高がなくなったみたい。Console で確かめてね。"

        Failure.SPEND_LIMIT -> "今月の上限に達したみたい。Console で確かめてね。"

        Failure.INTERRUPTED -> "さっきの話、途中で止まっちゃった。もう一度言ってくれる？"

        Failure.SUPERSEDED -> "（次の返事で、まとめて答えるね）"
    }
}
