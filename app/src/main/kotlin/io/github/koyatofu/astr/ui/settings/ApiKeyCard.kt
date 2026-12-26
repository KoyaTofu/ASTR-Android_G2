package io.github.koyatofu.astr.ui.settings

import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.koyatofu.astr.R
import io.github.koyatofu.astr.body.place.AppBadge
import io.github.koyatofu.astr.mind.Failure
import io.github.koyatofu.astr.mind.KeyStatus
import io.github.koyatofu.astr.mind.KeyUse
import io.github.koyatofu.astr.ui.rememberLinkOpener
import io.github.koyatofu.astr.ui.screenModel

/**
 * はじめての設定で使う、API キーの欄。決まりは設定の画面と同じ。
 *
 * 保存してあれば「次へ」だけを、なければ「後で」を出す。
 */
@Composable
internal fun ApiKeySetup(
    onNext: () -> Unit,
    viewModel: SettingsViewModel = screenModel(::SettingsViewModel)
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    ClipboardCleaner(uiState.clipboardClearRequested, viewModel::onClipboardCleared)
    if (uiState.saveFailed) {
        Text(
            stringResource(R.string.settings_save_failed),
            color = MaterialTheme.colorScheme.error
        )
    }
    ApiKeySection(
        KeyUse.CLAUDE,
        uiState,
        SettingsActions(
            onKeyInput = viewModel::onKeyInput,
            onToggleKeyVisible = viewModel::onToggleKeyVisible,
            onSaveKey = viewModel::onSaveKey
        ),
        clearable = false
    )
    if (uiState.claudeKey.tail != null) {
        Button(onClick = onNext, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.onboarding_next))
        }
    } else {
        TextButton(
            onClick = onNext,
            enabled = !uiState.checking,
            modifier = Modifier.fillMaxWidth()
        ) { Text(stringResource(R.string.onboarding_later)) }
    }
}

/** 保存できた API キーを、クリップボードに残さない。 */
@Composable
internal fun ClipboardCleaner(requested: Boolean, onCleared: () -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(requested) {
        if (requested) {
            context.getSystemService(ClipboardManager::class.java)?.clearPrimaryClip()
            onCleared()
        }
    }
}

/** API キーの種類ごとに違う言葉と、案内のページ。 */
internal class KeyWords(
    val title: Int,
    val head: String,
    val hint: Int,
    val note: Int,
    val stopped: Int,
    val unchecked: Int,
    val rejected: Int,
    val clear: Int,
    val clearTitle: Int,
    val clearText: Int,
    val links: List<Pair<Int, String>>
)

internal val KeyUse.words: KeyWords
    get() = when (this) {
        KeyUse.CLAUDE -> CLAUDE_WORDS
        KeyUse.SHOPS -> SHOP_WORDS
    }

@Composable
internal fun ApiKeySection(
    use: KeyUse,
    uiState: SettingsUiState,
    actions: SettingsActions,
    clearable: Boolean = true
) {
    val field = if (use == KeyUse.CLAUDE) uiState.claudeKey else uiState.shopKey
    val words = use.words
    SectionCard(stringResource(words.title)) {
        if (field.tail != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${words.head}••••${field.tail}", modifier = Modifier.weight(1f))
                SavedKeyStatus(field)
            }
            val status = field.status
            if (status is KeyStatus.Unusable && !field.checkingSaved) {
                val stopped = status.cause == Failure.API_KEY_REJECTED
                Text(
                    stringResource(if (stopped) words.stopped else words.unchecked),
                    color = MaterialTheme.colorScheme.error
                )
            }
            if (clearable) {
                OutlinedButton(
                    onClick = { actions.onClearKeyClick(use) },
                    enabled = !uiState.checking
                ) { Text(stringResource(words.clear)) }
            }
        } else {
            ApiKeyInput(use, field, enabled = !uiState.checking, actions)
        }
        Links(words.links)
        if (use == KeyUse.SHOPS) AppBadgeNote()
    }
}

/** お店探しの API キーを、このアプリだけで使えるように絞るときに、Google の画面に貼るもの。 */
@Composable
private fun AppBadgeNote() {
    val context = LocalContext.current
    val badge = remember(context) { AppBadge.of(context) }
    SelectionContainer {
        Text(
            stringResource(R.string.settings_shop_key_badge, badge.packageName, badge.fingerprint),
            style = MaterialTheme.typography.bodySmall
        )
    }
}

/** 「使えます」は、アプリを開いてから確かめたときだけ出す。確かめる前は「保存済み」。 */
@Composable
private fun SavedKeyStatus(field: KeyField) {
    when {
        field.checkingSaved -> {
            CircularProgressIndicator(modifier = Modifier.padding(end = 8.dp).size(16.dp))
            Text(stringResource(R.string.settings_api_key_checking))
        }

        field.status == KeyStatus.Usable -> Text(
            stringResource(R.string.settings_api_key_usable),
            color = MaterialTheme.colorScheme.primary
        )

        else -> Text(stringResource(R.string.settings_api_key_saved))
    }
}

@Composable
private fun ApiKeyInput(use: KeyUse, key: KeyField, enabled: Boolean, actions: SettingsActions) {
    // 打った文字を伏せる欄。パスワードの欄として扱われ、キーボードに学習されず、コピーもできない
    val field = rememberTextFieldState(key.input)
    LaunchedEffect(field) {
        snapshotFlow { field.text.toString() }.collect { actions.onKeyInput(use, it) }
    }
    // 保存できて ViewModel が欄を空にしたら、画面の欄も空にする
    LaunchedEffect(key.input) {
        if (key.input.isEmpty()) field.clearText()
    }
    OutlinedSecureTextField(
        state = field,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(use.words.hint)) },
        textObfuscationMode = if (key.visible) {
            TextObfuscationMode.Visible
        } else {
            TextObfuscationMode.Hidden
        },
        trailingIcon = {
            TextButton(onClick = { actions.onToggleKeyVisible(use) }) {
                Text(
                    stringResource(
                        if (key.visible) {
                            R.string.settings_api_key_hide
                        } else {
                            R.string.settings_api_key_show
                        }
                    )
                )
            }
        }
    )
    val status = key.status
    if (status is KeyStatus.Unusable) {
        Text(
            stringResource(unusableText(status.cause, use.words)),
            color = MaterialTheme.colorScheme.error
        )
    }
    Button(
        onClick = { actions.onSaveKey(use) },
        enabled = enabled,
        modifier = Modifier.fillMaxWidth()
    ) {
        if (key.checking) {
            CircularProgressIndicator(modifier = Modifier.padding(end = 8.dp).size(16.dp))
        }
        Text(
            stringResource(
                if (key.checking) {
                    R.string.settings_api_key_checking
                } else {
                    R.string.settings_api_key_save
                }
            )
        )
    }
    Text(stringResource(use.words.note), style = MaterialTheme.typography.bodySmall)
}

private fun unusableText(cause: Failure, words: KeyWords): Int = when (cause) {
    Failure.API_KEY_REJECTED -> words.rejected
    Failure.NO_NETWORK, Failure.DEADLINE -> R.string.settings_api_key_no_network
    else -> R.string.settings_api_key_unchecked
}

@Composable
internal fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
internal fun Links(links: List<Pair<Int, String>>) {
    val openLink = rememberLinkOpener()
    Column {
        links.forEach { (text, url) ->
            TextButton(onClick = { openLink(url) }) { Text(stringResource(text)) }
        }
    }
}

private const val GUIDES =
    "https://github.com/KoyaTofu/ASTR-Android_G2/blob/main/docs/guides"

private val CLAUDE_WORDS = KeyWords(
    title = R.string.settings_api_key,
    head = "sk-ant-",
    hint = R.string.settings_api_key_hint,
    note = R.string.settings_api_key_note,
    stopped = R.string.settings_api_key_stopped,
    unchecked = R.string.key_unchecked,
    rejected = R.string.settings_api_key_rejected,
    clear = R.string.settings_api_key_clear,
    clearTitle = R.string.settings_clear_title,
    clearText = R.string.settings_clear_text,
    links = listOf(
        R.string.settings_link_guide to "$GUIDES/api-key.md",
        R.string.settings_link_keys to "https://console.anthropic.com/settings/keys",
        R.string.settings_link_limits to "https://console.anthropic.com/settings/limits"
    )
)

private val SHOP_WORDS = KeyWords(
    title = R.string.settings_shop_key,
    head = "",
    hint = R.string.settings_shop_key_hint,
    note = R.string.settings_shop_key_note,
    stopped = R.string.settings_shop_key_stopped,
    unchecked = R.string.settings_api_key_unchecked,
    rejected = R.string.settings_shop_key_rejected,
    clear = R.string.settings_shop_key_clear,
    clearTitle = R.string.settings_shop_clear_title,
    clearText = R.string.settings_shop_clear_text,
    links = listOf(
        R.string.settings_link_shop_guide to "$GUIDES/places-key.md",
        R.string.settings_link_shop_keys to
            "https://console.cloud.google.com/google/maps-apis/credentials"
    )
)
