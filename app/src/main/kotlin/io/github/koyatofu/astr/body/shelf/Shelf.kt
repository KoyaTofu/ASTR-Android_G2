package io.github.koyatofu.astr.body.shelf

import android.util.AtomicFile
import android.util.Log
import io.github.koyatofu.astr.body.Nerve
import io.github.koyatofu.astr.body.Organ
import io.github.koyatofu.astr.mind.Event
import io.github.koyatofu.astr.mind.Page
import io.github.koyatofu.astr.mind.Posture
import io.github.koyatofu.astr.mind.SELF_PAGE
import java.io.File
import java.security.MessageDigest
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 棚。心が見せたページを、1 枚 1 ファイルで、暗号にして置く。
 *
 * [io] は 1 つずつ順に動くこと。同じページを 2 つ同時に書かないため。
 */
class Shelf(
    private val dir: File,
    private val lock: Lock,
    private val nerve: Nerve,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher
) : Organ {
    /** 棚にあった自分。[lost] なら、あったのに読めなかった。 */
    class Found(val text: String?, val lost: Boolean)

    private var wanted = emptyMap<String, Page>()

    /** ページごとに、書いたか、書いている途中の番号。 */
    private val handled = mutableMapOf<String, Long>()
    private var retry: Job? = null

    /** 棚にある中身の控え。目覚めるたびに、同じものを書き直さないため。[io] だけが触れる。 */
    private val stored = mutableMapOf<String, String>()

    override fun take(posture: Posture) {
        val gone = wanted.keys - posture.shelf.keys
        wanted = posture.shelf
        gone.forEach { key ->
            handled -= key
            scope.launch(io) { attempt(key) { remove(key) } }
        }
        write()
    }

    private fun write() {
        wanted.forEach { (key, page) ->
            if (handled[key] == page.rev) return@forEach
            handled[key] = page.rev
            // 消す頼みと同じ列に並べる。後から頼んだ「消す」を、追い越して書かないように
            scope.launch(io) {
                val ok = attempt(key) { put(key, page.write()) }
                if (!ok) scope.launch { tryLater() }
                nerve.feel(Event.Shelved(key, page.rev, ok))
            }
        }
    }

    // 書けなかったものは、少し後でもう一度書く。すぐ繰り返すと、書けない間ずっと回り続ける
    private fun tryLater() {
        if (retry?.isActive == true) return
        retry = scope.launch {
            delay(RETRY)
            handled.clear()
            write()
        }
    }

    suspend fun self(): Found = withContext(io) {
        val file = file(SELF_PAGE)
        if (!file.baseFile.exists()) return@withContext Found(null, lost = false)
        var text: String? = null
        if (!attempt(SELF_PAGE) { text = open(SELF_PAGE) }) {
            // 鍵が一時的に使えないだけかもしれないので、上書きせずに残しておく
            file.baseFile.copyTo(File(dir, "$SELF_PAGE.lost"), overwrite = true)
        }
        Found(text, lost = text == null)
    }

    /** 自分のほかのページ。読めないものは、消さずに置いておく。 */
    suspend fun others(): Map<String, String> = withContext(io) {
        val names = dir.list().orEmpty().filter { it.startsWith(TALK) && '.' !in it }
        buildMap {
            names.forEach { key -> attempt(key) { put(key, open(key)) } }
        }
    }

    private fun file(key: String) = AtomicFile(File(dir, key))

    private fun open(key: String): String {
        val text = lock.open(key, file(key).readFully()).decodeToString()
        stored[key] = digestOf(text)
        return text
    }

    private fun remove(key: String) {
        file(key).delete()
        stored -= key
    }

    private fun put(key: String, text: String) {
        val digest = digestOf(text)
        if (stored[key] == digest) return
        dir.mkdirs()
        val sealed = lock.seal(key, text.toByteArray())
        val file = file(key)
        val stream = file.startWrite()
        try {
            stream.write(sealed)
            file.finishWrite(stream)
            stored[key] = digest
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
    }

    private fun digestOf(text: String) = MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray()).toHexString()

    // Keystore もファイルも、端末ごとにいろいろな例外を投げる。どれも「できなかった」とだけ扱う
    private inline fun attempt(key: String, action: () -> Unit): Boolean = try {
        action()
        true
    } catch (e: Exception) {
        Log.w("Shelf", "$key を扱えない", e)
        false
    }

    private companion object {
        const val TALK = "talk-"
        val RETRY = 30.seconds
    }
}
