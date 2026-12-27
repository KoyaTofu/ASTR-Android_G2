package io.github.koyatofu.astr.ui.twin

import androidx.lifecycle.viewModelScope
import io.github.koyatofu.astr.body.Soma
import io.github.koyatofu.astr.ui.ScreenModel
import io.github.koyatofu.astr.ui.problem
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 双子の画面の状態。 */
data class TwinUiState(
    val form: TwinForm = TwinForm(),
    /** 性格の土台の文。 */
    val personality: String? = null,
    /** 質問に答えたが、性格の土台がまだない。 */
    val thinking: Boolean = false,
    val saving: Boolean = false,
    val saved: Boolean = false,
    val problems: List<String> = emptyList()
)

/** 双子の画面。 */
class TwinViewModel(soma: Soma) :
    ScreenModel<TwinUiState>(
        soma,
        TwinUiState(TwinForm.of(soma.world.value.self.twin))
    ) {
    val uiState: StateFlow<TwinUiState> = show { world, local ->
        val twin = world.self.twin
        local.copy(
            personality = twin.personality,
            thinking = twin.personality == null && !twin.answers.isEmpty
        )
    }

    fun onChange(change: (TwinForm) -> TwinForm) = local.update { ui ->
        val form = change(ui.form)
        // 欄は、出したときにも今の値を知らせてくる
        if (form == ui.form) ui else ui.copy(form = form, saved = false)
    }

    fun onSave() {
        if (local.value.saving) return
        val form = local.value.form
        val twin = world.self.twin
        val wishes = listOfNotNull(
            form.symbolWish(twin),
            form.speechWish(twin),
            form.answerWish(twin)
        )
        local.update { it.copy(saving = true, saved = false, problems = emptyList()) }
        viewModelScope.launch {
            val problems = wishes.mapNotNull { soma.wish(it).problem() }.distinct()
            local.update {
                // 保存を待つ間に書き足していたら、まだ保存できていない
                val saved = problems.isEmpty() && it.form == form
                it.copy(saving = false, saved = saved, problems = problems)
            }
        }
    }
}
