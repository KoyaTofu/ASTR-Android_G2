package io.github.koyatofu.astr.body.ear

import android.content.Context
import android.util.Log
import java.io.File
import java.io.IOException
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.vosk.Model

/** 名前を聞く耳の、日本語のモデル。アプリに入れてあるものを、はじめに 1 回だけ広げて使う。 */
class EarModel(private val context: Context) {
    private val dir = File(context.noBackupFilesDir, "ear-ja-1")
    private val loading = Mutex()
    private var model: Model? = null

    /** 使えるように広げておく。できれば true。 */
    suspend fun prepare(): Boolean = withContext(Dispatchers.IO) {
        loading.withLock {
            if (dir.exists()) return@withLock true
            val temp = File(context.noBackupFilesDir, "ear-ja.tmp")
            try {
                temp.deleteRecursively()
                unpack(temp)
                temp.renameTo(dir)
            } catch (e: Exception) {
                Log.w("EarModel", "名前を聞く耳を用意できない", e)
                temp.deleteRecursively()
                false
            }
        }
    }

    /** 広げてあるモデルを読む。読むのに 1 秒ほどかかるので、読んだものを持っておく。 */
    suspend fun load(): Model = withContext(Dispatchers.IO) {
        loading.withLock {
            try {
                model ?: Model(dir.path).also { model = it }
            } catch (e: LinkageError) {
                // この端末の種類では動かない。落ちずに、聞けないとだけ扱う
                throw IOException("端末の中で聞く仕組みが動かない", e)
            }
        }
    }

    private fun unpack(to: File) {
        ZipInputStream(context.assets.open("ear-ja.zip").buffered()).use { zip ->
            generateSequence(zip::getNextEntry).filter { !it.isDirectory }.forEach { entry ->
                // いちばん外のフォルダは、版の名前なので外す
                val file = File(to, entry.name.substringAfter('/'))
                require(file.canonicalPath.startsWith(to.canonicalPath)) { "外に広げようとした" }
                file.parentFile?.mkdirs()
                file.outputStream().use(zip::copyTo)
            }
        }
    }
}
