package io.github.koyatofu.astr.body.ear

import kotlin.time.Duration.Companion.milliseconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class EndWatchTest {
    private val watch = EndWatch()

    /** 0.1 秒ごとに [level] を聞かせ、言い終わったとみなした時刻（ミリ秒）を返す。 */
    private fun listen(from: Int, to: Int, level: (Int) -> Float): Int? =
        (from..to step 100).firstOrNull { at ->
            watch.loudness(level(at), at.milliseconds)
            watch.ended(at.milliseconds)
        }

    /** 文字も声も止まって 0.9 秒で、言い終わったとみなす。 */
    @Test
    fun quietAfterWords_ends() {
        listen(0, 1_000) { if (it < 300) 0f else 8f }
        watch.word("明日の予定", 1_000.milliseconds)
        assertEquals(1_900, listen(1_100, 5_000) { 0f })
    }

    /** まだ何も聞き取れていないうちや、少し間を空けただけでは終わらない。 */
    @Test
    fun beforeWords_orShortPause_goesOn() {
        assertEquals(null, listen(0, 5_000) { if (it in 1_000..1_500) 8f else 0f })
        watch.word("えっと", 5_000.milliseconds)
        assertEquals(null, listen(5_100, 9_000) { if (it % 800 == 0) 8f else 0f })
    }

    /** 動画の音などで静けさが分からないときは、OS に任せる。 */
    @Test
    fun noisyRoom_isLeftToTheSystem() {
        watch.word("明日", 100.milliseconds)
        assertEquals(null, listen(200, 5_000) { 8f + it % 200 / 100f })
        assertFalse(EndWatch().ended(5_000.milliseconds))
    }
}
