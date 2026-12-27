package io.github.koyatofu.astr.ui.timetable

import io.github.koyatofu.astr.body.Soma
import io.github.koyatofu.astr.mind.Answer
import io.github.koyatofu.astr.mind.Entry
import io.github.koyatofu.astr.mind.Wish
import io.github.koyatofu.astr.mind.atZone
import io.github.koyatofu.astr.ui.ScreenModel
import io.github.koyatofu.astr.ui.problem
import java.time.LocalDate
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** 時間割の画面。 */
class TimetableViewModel(soma: Soma) : ScreenModel<TimetableUiState>(soma, TimetableUiState()) {
    val uiState: StateFlow<TimetableUiState> = show { world, local ->
        val today = world.at.atZone(world.zone).toLocalDate()
        local.copy(
            entries = world.self.timetable.entries,
            // 昨日の分は、日をまたいで続いている予定を休みにしたときに要る
            exceptions = world.self.timetable.exceptions
                .filter { it >= today.minusDays(1) }
                .sorted(),
            today = today
        )
    }

    /** [entry] が null なら、新しい予定。 */
    fun onEdit(entry: Entry?) = local.update {
        it.copy(editing = entry ?: NEW_ENTRY, problem = null)
    }

    fun onEditingChanged(entry: Entry) = local.update { it.copy(editing = entry) }

    fun onEditDismiss() = local.update { TimetableUiState() }

    fun onSave() {
        wish(Wish.SaveEntry(local.value.editing ?: return), ::settle)
    }

    fun onDeleteClick() = local.update { it.copy(confirmingDelete = true) }

    fun onDeleteDismiss() = local.update { it.copy(confirmingDelete = false) }

    fun onDeleteConfirm() {
        wish(Wish.DeleteEntry(local.value.editing?.id ?: return), ::settle)
    }

    fun onAddException(date: LocalDate) = wish(Wish.AddException(date), ::settle)

    fun onRemoveException(date: LocalDate) = wish(Wish.RemoveException(date), ::settle)

    /** できたら窓を閉じ、断られたら開いたまま理由を出す。 */
    private fun settle(answer: Answer) = local.update {
        if (answer == Answer.Done) {
            TimetableUiState()
        } else {
            it.copy(problem = answer.problem(), confirmingDelete = false)
        }
    }
}
