package io.github.koyatofu.astr.body.ear

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SideWatchTest {
    private val watch = SideWatch()

    /** 同じ大きさの音と、その間に聞こえた言葉を、0.1 秒ずつ [times] 回聞かせる。拾った言葉を返す。 */
    private fun hear(times: Int, loudness: Double, text: String = "", ended: Boolean = false) =
        (1..times).mapNotNull { watch.hear(loudness, text, ended) }

    /** スピーカーから漏れる双子の声では拾わず、それより大きい声の、新しい言葉だけを拾う。 */
    @Test
    fun louderVoice_isPickedUp_withoutTheOldWords() {
        hear(20, 15.0)
        assertTrue(hear(40, 200.0, "明日 は 晴れ").isEmpty())
        val heard = hear(8, 1_000.0, "明日 は 晴れ ちょっと 待っ")
        assertEquals("ちょっと 待っ", heard.first())
    }

    /** 双子がまた話し始めても、声の大きさを覚えているので驚かない。 */
    @Test
    fun usualLoudness_isRemembered() {
        hear(60, 900.0, "長い 話")
        watch.restart()
        hear(20, 15.0)
        assertTrue(hear(30, 900.0, "次 の 話").isEmpty())
    }

    /** はじめは、周りの大きさを覚えるまで何も拾わない。物音だけで言葉がなければ、拾わない。 */
    @Test
    fun nothing_beforeLearning_orWithoutWords() {
        assertNull(watch.hear(2_000.0, "", ended = false))
        assertTrue(hear(20, 2_000.0, "急 に 大きい").isEmpty())
        hear(60, 15.0, ended = true)
        assertTrue(hear(10, 2_000.0).isEmpty())
    }
}
