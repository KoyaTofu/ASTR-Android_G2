package io.github.koyatofu.astr.ui

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.koyatofu.astr.MainActivity
import io.github.koyatofu.astr.body
import io.github.koyatofu.astr.body.Soma
import io.github.koyatofu.astr.mind.Answer
import io.github.koyatofu.astr.mind.Wish
import io.github.koyatofu.astr.mind.World
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * 画面の元。画面も器官と同じで、世界を映し、押されたことを望みとして伝えるだけ。
 *
 * 書きかけの欄や開いている窓のように、心が知らなくてよいことだけを [local] に持つ。
 */
abstract class ScreenModel<L>(protected val soma: Soma, start: L) : ViewModel() {
    protected val local = MutableStateFlow(start)
    protected val world: World get() = soma.world.value

    /** 世界と手元の状態から、画面に出すものを作る。 */
    protected fun <U> show(draw: (World, L) -> U): StateFlow<U> = combine(soma.world, local, draw)
        .stateIn(viewModelScope, SharingStarted.Eagerly, draw(world, local.value))

    /** 望みを伝える。画面を閉じた後は、答えを受け取らない。 */
    protected fun wish(wish: Wish, then: (Answer) -> Unit = {}) {
        viewModelScope.launch { then(soma.wish(wish)) }
    }
}

@Composable
internal inline fun <reified M : ViewModel> screenModel(crossinline make: (Soma) -> M): M {
    val soma = LocalContext.current.body.soma
    return viewModel { make(soma) }
}

/** 断られたときに、画面に出す言葉。できたら null。 */
internal fun Answer.problem(): String? = when (this) {
    Answer.Done -> null
    is Answer.Refused -> "できなかったよ（$reason）"
    is Answer.NeedsConfirmation -> "できなかったよ（$question）"
}

/** 通知から、アプリの画面を開く。 */
internal fun Context.openApp(): PendingIntent = PendingIntent.getActivity(
    this,
    0,
    Intent(this, MainActivity::class.java),
    PendingIntent.FLAG_IMMUTABLE
)
