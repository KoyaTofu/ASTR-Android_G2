package io.github.koyatofu.astr.ui.twin

import io.github.koyatofu.astr.mind.PersonalityAnswers
import io.github.koyatofu.astr.mind.Politeness
import io.github.koyatofu.astr.mind.Twin
import io.github.koyatofu.astr.mind.TwinColor
import io.github.koyatofu.astr.mind.TwinShape
import io.github.koyatofu.astr.mind.Wish

/** 双子の名前、象徴、話し方、性格の質問の欄。はじめての設定の画面と、双子の画面で使う。 */
data class TwinForm(
    val name: String = "",
    val color: TwinColor = TwinColor.WHITE,
    val shape: TwinShape = TwinShape.CIRCLE,
    val politeness: Politeness = Politeness.NONE,
    val dialect: String = "",
    val callMe: String = "",
    val replyNote: String = "",
    val answers: PersonalityAnswers = PersonalityAnswers()
) {
    companion object {
        fun of(twin: Twin) = TwinForm(
            twin.name.orEmpty(),
            twin.color,
            twin.shape,
            twin.politeness,
            twin.dialect.orEmpty(),
            twin.callMe.orEmpty(),
            twin.replyNote.orEmpty(),
            twin.answers
        )
    }
}

/** 名前、色、形のどれかが [now] から変わっていれば、変える望み。 */
internal fun TwinForm.symbolWish(now: Twin): Wish? {
    val old = TwinForm.of(now)
    val same = name.trim() == old.name && color == old.color && shape == old.shape
    return if (same) null else Wish.SetTwin(name, color, shape)
}

/** 話し方のうち、[now] から変わったものだけを変える望み。 */
internal fun TwinForm.speechWish(now: Twin): Wish? {
    val old = TwinForm.of(now)
    return Wish.SetSpeech(
        politeness = politeness.takeIf { it != old.politeness },
        dialect = dialect.takeIf { it.trim() != old.dialect },
        callMe = callMe.takeIf { it.trim() != old.callMe },
        replyNote = replyNote.takeIf { it.trim() != old.replyNote }
    ).takeIf { it != Wish.SetSpeech() }
}

internal fun TwinForm.answerWish(now: Twin): Wish? =
    if (answers == now.answers) null else Wish.AnswerPersonality(answers)
