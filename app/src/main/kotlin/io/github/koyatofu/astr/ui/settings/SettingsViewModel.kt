package io.github.koyatofu.astr.ui.settings

import androidx.lifecycle.viewModelScope
import io.github.koyatofu.astr.body.Soma
import io.github.koyatofu.astr.mind.Answer
import io.github.koyatofu.astr.mind.ApiKey
import io.github.koyatofu.astr.mind.Event
import io.github.koyatofu.astr.mind.MAX_BUDGET_YEN
import io.github.koyatofu.astr.mind.MAX_USD_JPY_RATE
import io.github.koyatofu.astr.mind.Pace
import io.github.koyatofu.astr.mind.VoiceOutside
import io.github.koyatofu.astr.mind.Wish
import io.github.koyatofu.astr.mind.World
import io.github.koyatofu.astr.mind.toMonth
import io.github.koyatofu.astr.ui.ScreenModel
import java.util.Locale
import kotlin.time.Duration
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 設定の画面が、手元だけに持つもの。数の欄は、保存するまで画面の中だけにある。 */
data class SettingsLocal(
    val apiKeyInput: String = "",
    val apiKeyVisible: Boolean = false,
    val clipboardClearRequested: Boolean = false,
    val confirmingClear: Boolean = false,
    val saveFailed: Boolean = false,
    val budgetInput: String,
    val rateInput: String,
    val rejectedFields: Set<NumberField> = emptySet()
)

internal fun Pace.toLine(): PaceLine? {
    val word = wordAt ?: return null
    val voice = voiceAt ?: return null
    return PaceLine(waited?.text(), (word - askedAt).text(), (voice - word).text())
}

private fun Duration.text() = "%.1f".format(Locale.ROOT, inWholeMilliseconds / 1_000.0)

/** 設定の画面。 */
class SettingsViewModel(soma: Soma) :
    ScreenModel<SettingsLocal>(
        soma,
        soma.world.value.self.money.let {
            SettingsLocal(
                budgetInput = it.budgetYen.toString(),
                rateInput = it.usdJpyRate.toString()
            )
        }
    ) {
    val uiState: StateFlow<SettingsUiState> = show(::draw)

    private fun draw(world: World, local: SettingsLocal): SettingsUiState {
        val self = world.self
        val month = world.at.toMonth(world.zone)
        return SettingsUiState(
            apiKeyTail = self.apiKey?.tail,
            apiKeyStatus = world.keyStatus,
            checkingSavedKey = world.keyTrial?.saves == false,
            voiceOutside = self.voiceOutside == VoiceOutside.ALLOWED,
            pace = world.pace?.toLine(),
            apiKeyInput = local.apiKeyInput,
            apiKeyVisible = local.apiKeyVisible,
            checking = world.keyTrial?.saves == true,
            clipboardClearRequested = local.clipboardClearRequested,
            confirmingClear = local.confirmingClear,
            saveFailed = local.saveFailed,
            budgetInput = local.budgetInput,
            rateInput = local.rateInput,
            rejectedFields = local.rejectedFields,
            usedYen = self.money.yenIn(month).toInt(),
            usedCalls = self.money.spentIn(month).calls,
            budgetYen = self.money.budgetYen
        )
    }

    fun onVoiceOutside(allowed: Boolean) = wish(Wish.SetVoiceOutside(allowed))

    // region API キー

    fun onApiKeyInput(text: String) = local.update { it.copy(apiKeyInput = text) }

    fun onToggleApiKeyVisible() = local.update { it.copy(apiKeyVisible = !it.apiKeyVisible) }

    fun onSaveApiKey() {
        val input = local.value.apiKeyInput
        if (world.keyTrial != null || input.isBlank()) return
        local.update { it.copy(saveFailed = false) }
        viewModelScope.launch {
            val key = ApiKey(input)
            if (soma.wish(Wish.SaveKey(key)) != Answer.Done) {
                local.update { it.copy(saveFailed = true) }
                return@launch
            }
            // 使えない理由は、世界の側が持っている。ここでは、保存できたかだけを見る
            val done = soma.world.first { it.keyTrial?.saves != true }
            if (done.self.apiKey?.value == input.trim()) {
                local.update {
                    it.copy(
                        apiKeyInput = "",
                        apiKeyVisible = false,
                        clipboardClearRequested = true
                    )
                }
            }
        }
    }

    /** 画面がクリップボードを空にしたら呼ぶ。 */
    fun onClipboardCleared() = local.update { it.copy(clipboardClearRequested = false) }

    fun onClearApiKeyClick() = local.update { it.copy(confirmingClear = true) }

    fun onClearApiKeyDismiss() = local.update { it.copy(confirmingClear = false) }

    fun onClearApiKeyConfirm() {
        local.update { it.copy(confirmingClear = false) }
        wish(Wish.ClearKey)
    }

    // endregion

    // region 数の欄

    fun onBudgetInput(text: String) = local.update {
        it.copy(
            budgetInput = text.filter(Char::isDigit),
            rejectedFields = it.rejectedFields - NumberField.BUDGET
        )
    }

    fun onRateInput(text: String) = local.update {
        it.copy(
            rateInput = text.filter(Char::isDigit),
            rejectedFields = it.rejectedFields - NumberField.RATE
        )
    }

    /**
     * 目安額とドル円レートの欄を保存する。欄から離れたとき、画面を閉じるとき、アプリが裏に回ったときに呼ぶ。
     *
     * 範囲の外の値は保存せず、欄を前の値に戻す。
     */
    fun commitNumbers() {
        val money = world.self.money
        val budget = local.value.budgetInput.toIntOrNull()?.takeIf { it in 1..MAX_BUDGET_YEN }
        val rate = local.value.rateInput.toIntOrNull()?.takeIf { it in 1..MAX_USD_JPY_RATE }
        if (budget == null) {
            local.update {
                it.copy(
                    budgetInput = money.budgetYen.toString(),
                    rejectedFields = it.rejectedFields + NumberField.BUDGET
                )
            }
        } else if (budget != money.budgetYen) {
            soma.feel(Event.Wished(Wish.SetBudget(budget)))
        }
        if (rate == null) {
            local.update {
                it.copy(
                    rateInput = money.usdJpyRate.toString(),
                    rejectedFields = it.rejectedFields + NumberField.RATE
                )
            }
        } else if (rate != money.usdJpyRate) {
            soma.feel(Event.Wished(Wish.SetRate(rate)))
        }
    }

    // endregion
}
