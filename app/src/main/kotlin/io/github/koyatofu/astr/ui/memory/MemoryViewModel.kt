package io.github.koyatofu.astr.ui.memory

import io.github.koyatofu.astr.body.Soma
import io.github.koyatofu.astr.mind.Answer
import io.github.koyatofu.astr.mind.Day
import io.github.koyatofu.astr.mind.LineStatus
import io.github.koyatofu.astr.mind.Memory
import io.github.koyatofu.astr.mind.MemoryCategory
import io.github.koyatofu.astr.mind.Wish
import io.github.koyatofu.astr.mind.World
import io.github.koyatofu.astr.ui.ScreenModel
import io.github.koyatofu.astr.ui.problem
import java.time.LocalDate
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** 記憶の画面の 3 つの棚。 */
enum class MemoryShelf { ABOUT_YOU, DIARY, TRANSCRIPTS }

/** 直している途中の記憶。 */
data class EditingMemory(val memory: Memory, val category: MemoryCategory, val text: String)

/** 記憶の画面が、手元だけに持つもの。 */
data class MemoryLocal(
    val shelf: MemoryShelf = MemoryShelf.ABOUT_YOU,
    /** 記憶を直す窓。null なら閉じている。 */
    val editing: EditingMemory? = null,
    /** 開いている議事録の日。null なら、一覧を見せる。 */
    val openDay: LocalDate? = null,
    /** 消す前の確認の窓を出している。直す窓か、開いている議事録が対象。 */
    val confirmingDelete: Boolean = false,
    /** 断られたときの言葉。 */
    val problem: String? = null
)

/** 記憶の画面の状態。 */
data class MemoryUiState(
    val local: MemoryLocal = MemoryLocal(),
    /** 双子の名前。決めていなければ null。 */
    val twinName: String? = null,
    val memories: List<Memory> = emptyList(),
    /** 会話のあった日。新しい順。 */
    val days: List<Day> = emptyList(),
    /** 開いている議事録。 */
    val transcript: Day? = null
)

/** 記憶の画面。 */
class MemoryViewModel(soma: Soma) : ScreenModel<MemoryLocal>(soma, MemoryLocal()) {
    val uiState: StateFlow<MemoryUiState> = show(::draw)

    private fun draw(world: World, local: MemoryLocal) = MemoryUiState(
        local = local,
        twinName = world.self.twin.name,
        memories = world.self.memories,
        days = world.days.values.filter { it.lines.isNotEmpty() }.sortedByDescending(Day::date),
        transcript = world.days[local.openDay]?.let { day ->
            day.copy(lines = day.lines.filter { it.status != LineStatus.PENDING })
        }
    )

    fun onShelf(shelf: MemoryShelf) = local.update { it.copy(shelf = shelf, problem = null) }

    fun onEdit(memory: Memory) = local.update {
        it.copy(editing = EditingMemory(memory, memory.category, memory.text), problem = null)
    }

    fun onEditingChanged(editing: EditingMemory) = local.update { it.copy(editing = editing) }

    fun onEditDismiss() = close()

    fun onSave() {
        val editing = local.value.editing ?: return
        wish(Wish.Revise(editing.memory.id, editing.category, editing.text), ::closeIfDone)
    }

    fun onOpenTranscript(day: Day) = local.update { it.copy(openDay = day.date, problem = null) }

    fun onCloseTranscript() = close()

    fun onDeleteClick() = local.update { it.copy(confirmingDelete = true) }

    fun onDeleteDismiss() = local.update { it.copy(confirmingDelete = false) }

    fun onDeleteConfirm() {
        val memory = local.value.editing?.memory
        val day = local.value.openDay
        when {
            memory != null -> wish(Wish.DeleteMemory(memory.id), ::closeIfDone)
            day != null -> wish(Wish.DeleteDay(day), ::closeIfDone)
        }
    }

    // 断られたら、窓を開いたまま理由を出す
    private fun closeIfDone(answer: Answer) {
        if (answer == Answer.Done) return close()
        local.update { it.copy(problem = answer.problem(), confirmingDelete = false) }
    }

    private fun close() = local.update { MemoryLocal(it.shelf) }
}
