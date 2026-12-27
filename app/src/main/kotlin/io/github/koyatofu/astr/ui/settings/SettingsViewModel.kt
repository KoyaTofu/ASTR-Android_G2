package io.github.koyatofu.astr.ui.settings

import androidx.lifecycle.viewModelScope
import io.github.koyatofu.astr.body.Soma
import io.github.koyatofu.astr.mind.Answer
import io.github.koyatofu.astr.mind.ApiKey
import io.github.koyatofu.astr.mind.Event
import io.github.koyatofu.astr.mind.KeyUse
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
    val keys: Map<KeyUse, KeyDraft> = emptyMap(),
    val clipboardClearRequested: Boolean = false,
    val confirmingClear: KeyUse? = null,
    val saveFailed: Boolean = false,
    val budgetInput: String,
    val rateInput: String,
    val rejectedFields: Set<NumberField> = emptySet()
)

/** 書きかけの API キー。 */
data class KeyDraft(val text: String = "", val visible: Boolean = false)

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
            claudeKey = world.keyField(KeyUse.CLAUDE, local),
            shopKey = world.keyField(KeyUse.SHOPS, local),
            place = world.senses.place,
            voiceOutside = self.voiceOutside == VoiceOutside.ALLOWED,
            pace = world.pace?.toLine(),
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

    private fun World.keyField(use: KeyUse, local: SettingsLocal): KeyField {
        val trial = keyTrial?.takeIf { it.use == use }
        val draft = local.keys[use] ?: KeyDraft()
        return KeyField(
            tail = keyOf(use)?.tail,
            status = if (use == KeyUse.CLAUDE) keyStatus else shopKeyStatus,
            checkingSaved = trial?.saves == false,
            checking = trial?.saves == true,
            input = draft.text,
            visible = draft.visible
        )
    }

    private fun World.keyOf(use: KeyUse): ApiKey? = when (use) {
        KeyUse.CLAUDE -> self.apiKey
        KeyUse.SHOPS -> self.shopKey
    }

    fun onVoiceOutside(allowed: Boolean) = wish(Wish.SetVoiceOutside(allowed))

    // region API キー

    private fun draft(use: KeyUse, change: (KeyDraft) -> KeyDraft) = local.update {
        it.copy(keys = it.keys + (use to change(it.keys[use] ?: KeyDraft())))
    }

    fun onKeyInput(use: KeyUse, text: String) = draft(use) { it.copy(text = text) }

    fun onToggleKeyVisible(use: KeyUse) = draft(use) { it.copy(visible = !it.visible) }

    fun onSaveKey(use: KeyUse) {
        val input = local.value.keys[use]?.text.orEmpty()
        if (world.keyTrial != null || input.isBlank()) return
        local.update { it.copy(saveFailed = false) }
        viewModelScope.launch {
            val key = ApiKey(input)
            val wish = when (use) {
                KeyUse.CLAUDE -> Wish.SaveKey(key)
                KeyUse.SHOPS -> Wish.SaveShopKey(key)
            }
            if (soma.wish(wish) != Answer.Done) {
                local.update { it.copy(saveFailed = true) }
                return@launch
            }
            // 使えない理由は、世界の側が持っている。ここでは、保存できたかだけを見る
            val done = soma.world.first { it.keyTrial?.saves != true }
            if (done.keyOf(use)?.value == input.trim()) {
                draft(use) { KeyDraft() }
                local.update { it.copy(clipboardClearRequested = true) }
            }
        }
    }

    /** 画面がクリップボードを空にしたら呼ぶ。 */
    fun onClipboardCleared() = local.update { it.copy(clipboardClearRequested = false) }

    fun onClearKeyClick(use: KeyUse) = local.update { it.copy(confirmingClear = use) }

    fun onClearKeyDismiss() = local.update { it.copy(confirmingClear = null) }

    fun onClearKeyConfirm() {
        val use = local.value.confirmingClear ?: return
        local.update { it.copy(confirmingClear = null) }
        when (use) {
            KeyUse.CLAUDE -> wish(Wish.ClearKey)
            KeyUse.SHOPS -> wish(Wish.ClearShopKey)
        }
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
