package io.github.koyatofu.astr.ui.onboarding

import androidx.lifecycle.viewModelScope
import io.github.koyatofu.astr.body.Soma
import io.github.koyatofu.astr.mind.Answer
import io.github.koyatofu.astr.mind.Hearing
import io.github.koyatofu.astr.mind.VoiceOutside
import io.github.koyatofu.astr.mind.Wish
import io.github.koyatofu.astr.ui.ScreenModel
import io.github.koyatofu.astr.ui.problem
import io.github.koyatofu.astr.ui.twin.TwinForm
import io.github.koyatofu.astr.ui.twin.answerWish
import io.github.koyatofu.astr.ui.twin.speechWish
import io.github.koyatofu.astr.ui.twin.symbolWish
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** はじめての設定の順番。 */
enum class OnboardingStep { CONSENT, API_KEY, PERMISSIONS, TWIN, SPEECH, TIMETABLE }

/** はじめての設定の画面の状態。 */
data class OnboardingUiState(
    val step: OnboardingStep = OnboardingStep.CONSENT,
    val form: TwinForm = TwinForm(),
    /** 押したボタンの答えを待っている。 */
    val busy: Boolean = false,
    /** 断られた理由。 */
    val problem: String? = null,
    /** 声を端末の外に送ってよいかを聞いている。 */
    val askingVoice: Boolean = false,
    /** 終わったので、会話の画面へ進む。 */
    val finished: Boolean = false
)

/** はじめての設定の画面。API キーの欄は、設定の画面と同じものを使う。 */
class OnboardingViewModel(soma: Soma) :
    ScreenModel<OnboardingUiState>(
        soma,
        OnboardingUiState(
            step = when (soma.world.value.self.setup.consentedAt) {
                null -> OnboardingStep.CONSENT
                else -> OnboardingStep.API_KEY
            },
            form = TwinForm.of(soma.world.value.self.twin)
        )
    ) {
    val uiState: StateFlow<OnboardingUiState> = show { _, local -> local }

    // もう済んでいるなら、伝えずに進む
    fun onConsent() = submit(Wish.Consent.takeIf { world.self.setup.consentedAt == null })

    /**
     * 「後で」と、API キーと権限の「次へ」。
     *
     * 権限の返事は遅れて届くことがあるので、もう [from] にいなければ進まない。
     */
    fun onNext(from: OnboardingStep) {
        if (local.value.step == from) move(1)
    }

    /** 権限の返事が届いた。端末の中だけで声を文字にできないなら、外に送ってよいかを先に聞く。 */
    fun onPermissionsAnswered() {
        val ask = world.self.voiceOutside == VoiceOutside.NOT_ASKED &&
            world.senses.hearing == Hearing.OUTSIDE_ONLY
        if (ask) {
            local.update { it.copy(askingVoice = true) }
        } else {
            onNext(OnboardingStep.PERMISSIONS)
        }
    }

    fun onVoiceAnswer(allowed: Boolean) {
        local.update { it.copy(askingVoice = false) }
        submit(Wish.SetVoiceOutside(allowed))
    }

    fun onBack() = move(-1)

    fun onChange(change: (TwinForm) -> TwinForm) = local.update { it.copy(form = change(it.form)) }

    fun onDecideTwin() = submit(local.value.form.symbolWish(world.self.twin))

    fun onDecideSpeech() {
        val form = local.value.form
        submit(form.speechWish(world.self.twin), form.answerWish(world.self.twin))
    }

    /** 「話し始める」。 */
    fun onFinish() {
        val finish = Wish.FinishSetup.takeIf { world.self.setup.doneAt == null }
        submit(finish) { it.copy(finished = true) }
    }

    /** 望みを順に伝える。できたら次へ進み、断られたら理由を出して留まる。 */
    private fun submit(
        vararg wishes: Wish?,
        then: (OnboardingUiState) -> OnboardingUiState = { it.moved(1) }
    ) {
        if (local.value.busy) return
        local.update { it.copy(busy = true, problem = null) }
        viewModelScope.launch {
            var problem: String? = null
            for (wish in wishes.filterNotNull()) {
                val answer = soma.wish(wish)
                if (answer != Answer.Done) {
                    problem = answer.problem()
                    break
                }
            }
            local.update {
                val next = it.copy(busy = false, problem = problem)
                if (problem == null) then(next) else next
            }
        }
    }

    private fun move(by: Int) = local.update { if (it.busy) it else it.moved(by) }

    private companion object {
        fun OnboardingUiState.moved(by: Int): OnboardingUiState {
            val next = OnboardingStep.entries.getOrNull(step.ordinal + by) ?: return this
            return copy(step = next, problem = null)
        }
    }
}
