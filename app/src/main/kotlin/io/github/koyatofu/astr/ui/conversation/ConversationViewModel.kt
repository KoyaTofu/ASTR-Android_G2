package io.github.koyatofu.astr.ui.conversation

import androidx.lifecycle.viewModelScope
import io.github.koyatofu.astr.body.Soma
import io.github.koyatofu.astr.mind.Answer
import io.github.koyatofu.astr.mind.Door
import io.github.koyatofu.astr.mind.Ear
import io.github.koyatofu.astr.mind.Event
import io.github.koyatofu.astr.mind.Mode
import io.github.koyatofu.astr.mind.Notice
import io.github.koyatofu.astr.mind.VoiceOutside
import io.github.koyatofu.astr.mind.Wish
import io.github.koyatofu.astr.mind.World
import io.github.koyatofu.astr.mind.nextAfter
import io.github.koyatofu.astr.mind.postureOf
import io.github.koyatofu.astr.ui.ScreenModel
import io.github.koyatofu.astr.ui.problem
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 会話の画面が、手元だけに持つもの。 */
data class ConversationLocal(
    val now: Instant,
    val quietAsk: QuietAsk? = null,
    val askingVoice: Boolean = false,
    val problem: String? = null,
    val sending: Boolean = false,
    val sentText: String? = null,
    /** もう見せ終えた、API キーの結果。 */
    val seenKeyLine: KeyLine? = null
)

/** 会話の画面。 */
class ConversationViewModel(soma: Soma, private val clock: Clock = Clock.System) :
    // 画面を作り直しただけなら、もう見せた「使えるよ」は出さない
    ScreenModel<ConversationLocal>(
        soma,
        ConversationLocal(clock.now(), seenKeyLine = soma.world.value.keyLine().takeIf(::fades))
    ) {
    val uiState: StateFlow<ConversationUiState> = show(::draw)

    init {
        viewModelScope.launch {
            soma.world.map { it.keyLine() }.distinctUntilChanged().collectLatest { line ->
                if (line == null || line == KeyLine.CHECKING) {
                    local.update { it.copy(seenKeyLine = null) }
                } else if (fades(line)) {
                    delay(KEY_LINE_SHOWN)
                    local.update { it.copy(seenKeyLine = line) }
                }
            }
        }
        // 聞き始めてから、端末の中ではできないと分かることもあるので、案内を見て聞く
        viewModelScope.launch {
            soma.world.map {
                it.notice == Notice.VOICE_LEAVES_DEVICE &&
                    it.self.voiceOutside == VoiceOutside.NOT_ASKED
            }.distinctUntilChanged().collect { ask ->
                if (ask) local.update { it.copy(askingVoice = true) }
            }
        }
        // 残り時間を進める。動いているものがなければ、次に変わるまで待つ
        viewModelScope.launch {
            soma.world.map { it.self.timers }.distinctUntilChanged().collectLatest { timers ->
                while (true) {
                    local.update { it.copy(now = clock.now()) }
                    if (timers.isEmpty()) break
                    delay(1.seconds)
                }
            }
        }
    }

    private fun draw(world: World, local: ConversationLocal) = ConversationUiState(
        activity = world.activity,
        inVoice = world.voice.on,
        hearing = world.voice.listening?.hearing,
        notice = world.notice,
        aiTrouble = world.aiTrouble(),
        twin = world.self.twin,
        microphoneInUse = postureOf(world).ear != Ear.Closed,
        budgetNotice = world.budgetNotice,
        quiet = world.quietBanner(),
        quietAsk = local.quietAsk,
        keyLine = world.keyLine().takeIf { it != local.seenKeyLine },
        askingVoice = local.askingVoice,
        timers = world.self.timers.map {
            it.toRow(maxOf(local.now, world.at), it.id in world.rangAt)
        },
        pendingForget = world.forgetting,
        problem = local.problem,
        needsExactAlarm = world.needsExactAlarm && !world.senses.exactAlarmAllowed,
        sending = local.sending,
        sentText = local.sentText,
        rows = world.chatRows()
    )

    /** 画面が見えるようになるたびに呼ぶ。日が変わっていたら、今日の会話に切り替わる。 */
    fun onStart() = wish(Wish.OpenTalk)

    // region 話す

    /** 聞かないモード中なら、解除していいかを聞く。自分で始めたときも、時間割のときも同じ。 */
    fun onStartVoice() {
        when {
            world.mode == Mode.QUIET -> local.update { it.copy(quietAsk = QuietAsk.TALK) }
            !world.voice.on -> soma.feel(Event.Called(Door.SCREEN))
        }
    }

    fun onStopSpeaking() = wish(Wish.StopSpeaking)

    fun onEndVoice() = wish(Wish.EndVoice)

    fun onRetry() = wish(Wish.Retry)

    fun onDismissNotice() = wish(Wish.DismissNotice)

    fun onDraftChanged(text: String) = wish(Wish.Draft(text.isNotBlank()))

    fun onSend(text: String) {
        if (local.value.sending) return
        local.update { it.copy(sending = true) }
        wish(Wish.Send(text)) { answer ->
            local.update {
                it.copy(sending = false, sentText = text.takeIf { answer == Answer.Done })
            }
        }
    }

    /** 画面が入力欄を片付けたら呼ぶ。 */
    fun onInputCleared() = local.update { it.copy(sentText = null) }

    /** 画面がなくなったら、入力欄もなくなる。書きかけを理由に聞き続けないようにする。 */
    override fun onCleared() = soma.feel(Event.Wished(Wish.Draft(false)))

    // endregion

    // region 聞かないモード

    fun onStartQuiet(length: QuietLength) {
        val now = clock.now()
        val until = when (length) {
            QuietLength.Forever -> null
            is QuietLength.For -> now + length.length
            is QuietLength.Until -> length.time.nextAfter(now, world.zone)
        }
        wish(Wish.BeQuiet(until), ::showProblem)
    }

    fun onReleaseQuiet() = wish(Wish.Release(confirmed = false)) { answer ->
        if (answer is Answer.NeedsConfirmation) {
            local.update { it.copy(quietAsk = QuietAsk.RELEASE) }
        } else {
            showProblem(answer)
        }
    }

    /** 解除していいかの確認で、OK が押された。 */
    fun onConfirmRelease() {
        val talk = local.value.quietAsk == QuietAsk.TALK
        local.update { it.copy(quietAsk = null) }
        // 聞いている間に終わっていたら、そのまま話し始める
        if (talk && world.mode == Mode.NORMAL) return onStartVoice()
        wish(Wish.Release(confirmed = true, thenTalk = talk), ::showProblem)
    }

    fun onKeepQuiet() = local.update { it.copy(quietAsk = null) }

    // endregion

    fun onStopTimer(id: Long) = wish(Wish.StopTimer(id), ::showProblem)

    /** [id] は、案内に出している記憶の番号。 */
    fun onForget(id: Long) = wish(Wish.ConfirmForget(id), ::showProblem)

    fun onKeepMemory() = wish(Wish.CancelForget)

    /** 断った後の案内から、声も使うように選び直す。 */
    fun onAskVoice() = local.update { it.copy(askingVoice = true) }

    /** 声を端末の外に送ってよいかの答え。よければ、そのまま話し始める。 */
    fun onVoiceAnswer(allowed: Boolean) {
        local.update { it.copy(askingVoice = false) }
        wish(Wish.SetVoiceOutside(allowed))
        wish(Wish.DismissNotice) { if (allowed) onStartVoice() }
    }

    fun onDismissBudgetNotice() = wish(Wish.DismissBudget)

    fun onDismissKeyLine() = local.update { it.copy(seenKeyLine = world.keyLine()) }

    fun onDismissProblem() = local.update { it.copy(problem = null) }

    private fun showProblem(answer: Answer) = local.update { it.copy(problem = answer.problem()) }

    private companion object {
        /** API キーを確かめた結果を、出しておく時間。 */
        val KEY_LINE_SHOWN = 4.seconds

        fun fades(line: KeyLine?) = line == KeyLine.USABLE || line == KeyLine.UNCHECKED
    }
}
