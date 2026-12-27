package io.github.koyatofu.astr.body.place

import android.content.Context
import android.content.pm.PackageManager
import java.security.MessageDigest

/** このアプリの名札。Google の API キーを、このアプリだけに絞るときに使う。 */
data class AppBadge(val packageName: String, val sha1: String) {
    /** Google Cloud の画面に貼る形。 */
    val fingerprint: String get() = sha1.chunked(2).joinToString(":")

    companion object {
        fun of(context: Context): AppBadge {
            val info = context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.GET_SIGNING_CERTIFICATES
            )
            val signer = info.signingInfo?.apkContentsSigners?.firstOrNull()
            val sha1 = signer?.let { MessageDigest.getInstance("SHA-1").digest(it.toByteArray()) }
            return AppBadge(
                context.packageName,
                sha1?.joinToString("") { "%02X".format(it) }.orEmpty()
            )
        }
    }
}
