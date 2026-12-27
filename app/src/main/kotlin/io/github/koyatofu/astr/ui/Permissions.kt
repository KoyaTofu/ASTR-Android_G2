package io.github.koyatofu.astr.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/** 声で話すときに聞く権限。通知は、断られても話せる。 */
internal val VOICE_PERMISSIONS: Array<String> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
    } else {
        arrayOf(Manifest.permission.RECORD_AUDIO)
    }

/** 今いる場所を使うときに聞く権限。Android 12 からは、おおまかな場所だけを選べる。 */
private val PLACE_PERMISSIONS =
    arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)

/**
 * [needed] の権限がなければ、[asked] をまとめて Android に聞いてから、[onDone] を呼ぶ。
 *
 * 前に断られていると、Android は何も出さずに断る。そのとき引数が true なら、代わりに設定を開く。
 */
@Composable
internal fun rememberAsker(
    needed: String,
    asked: Array<String>,
    onDone: () -> Unit
): (Boolean) -> Unit {
    val context = LocalContext.current
    val activity = LocalActivity.current
    var opensSettings by remember { mutableStateOf(false) }
    var couldAskAgain by remember { mutableStateOf(false) }
    fun canAskAgain() = activity?.shouldShowRequestPermissionRationale(needed) == true
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        val refused = granted[needed] == false
        // 前も今も聞き直せないなら、Android は確認を出していない
        if (refused && opensSettings && !couldAskAgain && !canAskAgain()) context.openAppSettings()
        onDone()
    }
    return { mayOpenSettings ->
        opensSettings = mayOpenSettings
        couldAskAgain = canAskAgain()
        val granted = context.checkSelfPermission(needed) == PackageManager.PERMISSION_GRANTED
        if (granted) onDone() else launcher.launch(asked)
    }
}

/** 今いる場所を使っていいかを、Android に聞いてもらう。答えは、画面に戻ったときに感じ取る。 */
@Composable
internal fun rememberPlaceAsker(): () -> Unit {
    val ask = rememberAsker(Manifest.permission.ACCESS_COARSE_LOCATION, PLACE_PERMISSIONS) {}
    return { ask(true) }
}

/** スマホの設定の、このアプリのページを開く。 */
internal fun Context.openAppSettings() = startActivity(
    Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", packageName, null)
    )
)
