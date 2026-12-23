package io.github.koyatofu.astr.body.ear

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NameMatcherTest {
    private val samples = setOf("明日 他", "アストラ")

    private fun words(vararg sureness: Double) = listOf(
        HeardWord("明日", 1.0, 1.3, sureness[0]),
        HeardWord("他", 1.3, 1.6, sureness[1])
    )

    /** 静かなところで名前だけを呼ばれたら、少しあいまいでも応える。 */
    @Test
    fun alone_answersEvenIfUnsure() = assertTrue(calls(words(0.75, 0.8), samples, 2.0))

    /** 話し声に続いているときは、はっきり聞こえたときだけ応える。 */
    @Test
    fun amongTalk_needsToBeSure() {
        val talk = HeardWord("[unk]", 0.2, 1.0, 1.0)
        assertFalse(calls(listOf(talk) + words(0.75, 0.8), samples, 2.0))
        assertTrue(calls(listOf(talk) + words(0.96, 1.0), samples, 2.0))
    }

    /** 言い終わったかまだ分からないうちは、名前だけとはみなさない。 */
    @Test
    fun rightAfterName_needsToBeSure() = assertFalse(calls(words(0.75, 0.8), samples, 1.7))

    /** 覚えた呼び方の一部だけや、違う言葉には応えない。 */
    @Test
    fun otherWords_areIgnored() {
        assertFalse(calls(words(1.0, 1.0).take(1), samples, 2.0))
        assertFalse(calls(listOf(HeardWord("[unk]", 1.0, 1.5, 1.0)), samples, 2.0))
        assertFalse(calls(emptyList(), samples, 2.0))
    }
}

class VoiceGateTest {
    private val quiet = ShortArray(1_600) { if (it % 2 == 0) 20 else -20 }
    private val loud = ShortArray(1_600) { if (it % 2 == 0) 3_000 else -3_000 }

    /** 静かな間は、何も認識に渡さない。 */
    @Test
    fun quiet_passesNothing() {
        val gate = VoiceGate()
        repeat(100) { assertTrue(gate.pass(quiet).isEmpty()) }
    }

    /** 話し始めの直前の音と、言い終わった後の静けさも渡す。 */
    @Test
    fun voice_passesWithTheEdges() {
        val gate = VoiceGate()
        repeat(20) { gate.pass(quiet) }
        assertEquals(6, gate.pass(loud).size)
        val after = (1..30).sumOf { gate.pass(quiet).size }
        assertTrue("後の静けさが短い: $after", after in 10..20)
    }
}
