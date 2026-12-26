package io.github.koyatofu.astr.body.shelf

import io.github.koyatofu.astr.mind.Event
import io.github.koyatofu.astr.mind.Page
import io.github.koyatofu.astr.mind.Posture
import io.github.koyatofu.astr.mind.SELF_PAGE
import java.io.IOException
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** ページの名前を混ぜる、試し用の鍵。[broken] なら使えない。 */
internal class PaperLock : Lock {
    var broken = false

    override fun seal(name: String, plain: ByteArray): ByteArray {
        if (broken) throw IOException("鍵が使えない")
        return "$name:".toByteArray() + plain.reversedArray()
    }

    override fun open(name: String, sealed: ByteArray): ByteArray {
        val head = "$name:".toByteArray()
        if (broken || !sealed.copyOf(head.size).contentEquals(head)) throw IOException("開かない")
        return sealed.copyOfRange(head.size, sealed.size).reversedArray()
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ShelfTest {
    @get:Rule
    val folder = TemporaryFolder()
    private val lock = PaperLock()
    private val told = mutableListOf<Event>()

    private fun TestScope.shelf() = Shelf(
        folder.root,
        lock,
        { told += it },
        backgroundScope,
        StandardTestDispatcher(testScheduler)
    )

    private fun pages(vararg pages: Pair<String, Page>) = Posture(shelf = mapOf(*pages))

    /** 書いたものを、次に目覚めたときに読める。中身は、そのままの文字では置かない。 */
    @Test
    fun written_isReadNextTime() = runTest {
        shelf().take(pages(SELF_PAGE to Page(1) { "私" }, "talk-2026-12-21" to Page(2) { "話" }))
        runCurrent()

        assertEquals("私", shelf().self().text)
        assertEquals(mapOf("talk-2026-12-21" to "話"), shelf().others())
        assertTrue(told.contains(Event.Shelved(SELF_PAGE, 1, ok = true)))
        assertFalse(folder.root.resolve(SELF_PAGE).readText().contains("私"))
    }

    /** 形から消えたページは、棚からも消える。 */
    @Test
    fun goneFromShape_isDeleted() = runTest {
        val shelf = shelf()
        shelf.take(pages(SELF_PAGE to Page(1) { "私" }, "talk-2026-12-21" to Page(2) { "話" }))
        shelf.take(pages(SELF_PAGE to Page(1) { "私" }))
        runCurrent()

        assertEquals(emptyMap<String, String>(), shelf().others())
        assertEquals("私", shelf().self().text)
    }

    /** 書けなかったら伝え、少し後でもう一度書く。 */
    @Test
    fun failedWrite_isToldAndRetried() = runTest {
        lock.broken = true
        shelf().take(pages(SELF_PAGE to Page(1) { "私" }))
        runCurrent()
        assertEquals(listOf<Event>(Event.Shelved(SELF_PAGE, 1, ok = false)), told)

        lock.broken = false
        advanceTimeBy(1.minutes)
        assertEquals(Event.Shelved(SELF_PAGE, 1, ok = true), told.last())
        assertEquals("私", shelf().self().text)
    }

    /** 読めない自分は、なくしたと伝え、上書きされないように控えを残す。初めてなら、なくしてはいない。 */
    @Test
    fun unreadableSelf_isLostButKept() = runTest {
        assertFalse(shelf().self().lost)
        shelf().take(pages(SELF_PAGE to Page(1) { "私" }))
        runCurrent()
        lock.broken = true

        val found = shelf().self()

        assertNull(found.text)
        assertTrue(found.lost)
        assertTrue(folder.root.resolve("$SELF_PAGE.lost").exists())
    }
}
