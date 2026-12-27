package io.github.koyatofu.astr.ui.settings

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.koyatofu.astr.R
import io.github.koyatofu.astr.body.Soma
import io.github.koyatofu.astr.mind.Answer
import io.github.koyatofu.astr.mind.LESSON_SAMPLES
import io.github.koyatofu.astr.mind.Wish
import io.github.koyatofu.astr.mind.World
import io.github.koyatofu.astr.ui.ScreenModel
import io.github.koyatofu.astr.ui.VOICE_PERMISSIONS
import io.github.koyatofu.astr.ui.problem
import io.github.koyatofu.astr.ui.screenModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** 名前で呼ぶ欄の状態。 */
data class NameCallUiState(
    val name: String? = null,
    /** 名前を聞く耳が使えるか。 */
    val ready: Boolean = false,
    /** もう呼び方を覚えたか。 */
    val known: Boolean = false,
    val listening: Boolean = false,
    /** 名前の練習で、今までに聞けた回数。練習していなければ null。 */
    val heard: Int? = null,
    val problem: String? = null
)

class NameCallViewModel(soma: Soma) : ScreenModel<String?>(soma, null) {
    val uiState: StateFlow<NameCallUiState> = show(::draw)

    private fun draw(world: World, problem: String?) = NameCallUiState(
        name = world.self.twin.name,
        ready = world.senses.nameEar,
        known = world.self.name.known,
        listening = world.self.name.listening,
        heard = world.lesson?.samples?.size,
        problem = problem
    )

    fun onLearn() = press(Wish.LearnName)

    fun onStop() = press(Wish.StopLearning)

    fun onListen(on: Boolean) = press(Wish.ListenForName(on))

    private fun press(wish: Wish) = wish(wish) { answer: Answer ->
        local.update { answer.problem() }
    }
}

@Composable
internal fun NameCallSection(viewModel: NameCallViewModel = screenModel(::NameCallViewModel)) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val permissions = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        if (granted[Manifest.permission.RECORD_AUDIO] != false) viewModel.onLearn()
    }
    NameCallCard(
        uiState,
        onLearn = { permissions.launch(VOICE_PERMISSIONS) },
        onStop = viewModel::onStop,
        onListen = viewModel::onListen
    )
}

/** 名前で呼ぶための、練習と切り替え。 */
@Composable
internal fun NameCallCard(
    uiState: NameCallUiState,
    onLearn: () -> Unit,
    onStop: () -> Unit,
    onListen: (Boolean) -> Unit
) = SectionCard(stringResource(R.string.name_title)) {
    val name = uiState.name ?: stringResource(R.string.app_name)
    when {
        !uiState.ready -> Text(stringResource(R.string.name_preparing))

        uiState.heard != null -> {
            Text(
                stringResource(R.string.name_say, name, uiState.heard + 1, LESSON_SAMPLES),
                style = MaterialTheme.typography.titleMedium
            )
            Text(stringResource(R.string.name_say_note))
            TextButton(onClick = onStop) { Text(stringResource(R.string.name_stop)) }
        }

        !uiState.known -> {
            Text(stringResource(R.string.name_about, name))
            Button(onClick = onLearn, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.name_learn))
            }
        }

        else -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.name_listen, name), modifier = Modifier.weight(1f))
                Switch(checked = uiState.listening, onCheckedChange = onListen)
            }
            OutlinedButton(onClick = onLearn) { Text(stringResource(R.string.name_learn_again)) }
        }
    }
    uiState.problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    Text(stringResource(R.string.name_note), style = MaterialTheme.typography.bodySmall)
}
