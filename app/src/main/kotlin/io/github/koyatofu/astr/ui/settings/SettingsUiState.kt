package io.github.koyatofu.astr.ui.settings

import io.github.koyatofu.astr.mind.KeyStatus
import io.github.koyatofu.astr.mind.KeyUse
import io.github.koyatofu.astr.mind.PlaceAccess

/** 設定の画面の状態。 */
data class SettingsUiState(
    val claudeKey: KeyField = KeyField(),
    val shopKey: KeyField = KeyField(),
    /** 今いる場所を使ってよいか。 */
    val place: PlaceAccess = PlaceAccess.NONE,
    val voiceOutside: Boolean = false,
    /** 直近の声の返事に、どこで何秒かかったか。まだなければ null。 */
    val pace: PaceLine? = null,
    /** 入れた API キーを確かめている最中。 */
    val checking: Boolean = false,
    /** 保存できたので、画面にクリップボードを空にしてほしい。空にしたら false に戻す。 */
    val clipboardClearRequested: Boolean = false,
    /** 消していいかを聞いている API キー。 */
    val confirmingClear: KeyUse? = null,
    /** 保存を断られた。 */
    val saveFailed: Boolean = false,
    val budgetInput: String = "",
    val rateInput: String = "",
    /** 範囲の外だったので保存しなかった欄。 */
    val rejectedFields: Set<NumberField> = emptySet(),
    val usedYen: Int = 0,
    val usedCalls: Int = 0,
    val budgetYen: Int = 500
) {
    /** 目安額に対する今月の使用量の割合（%）。 */
    val usagePercent: Int get() = (usedYen.toLong() * PERCENT / budgetYen).toInt()

    private companion object {
        const val PERCENT = 100
    }
}

/** API キー 1 つ分の欄。 */
data class KeyField(
    /** 保存されている API キーの末尾 4 文字。なければ null で、入力欄を出す。 */
    val tail: String? = null,
    val status: KeyStatus = KeyStatus.NotChecked,
    /** 保存してある API キーが今も使えるかを、確かめている最中。 */
    val checkingSaved: Boolean = false,
    /** 入れた API キーを確かめている最中。 */
    val checking: Boolean = false,
    /** 入力欄の中身。保存できなかったときも消さない。 */
    val input: String = "",
    val visible: Boolean = false
)

/** かかった秒。[hear] は、機種によっては分からない。 */
data class PaceLine(val hear: String?, val think: String, val speak: String)

/** 数を入れる欄。 */
enum class NumberField { BUDGET, RATE }
