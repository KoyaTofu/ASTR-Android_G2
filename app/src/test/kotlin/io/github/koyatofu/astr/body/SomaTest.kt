package io.github.koyatofu.astr.body

import io.github.koyatofu.astr.mind.Answer
import io.github.koyatofu.astr.mind.Event
import io.github.koyatofu.astr.mind.Posture
import io.github.koyatofu.astr.mind.Senses
import io.github.koyatofu.astr.mind.Wish
import java.time.ZoneOffset
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SomaTest {
    private val shapes = mutableListOf<Posture>()
    private val kept = mutableMapOf<String, Long>()

    private fun TestScope.soma() = Soma(
        backgroundScope,
        object : Clock {
            override fun now() = Instant.parse("2026-12-21T03:00:00Z") + currentTime.milliseconds
        }
    ).also { soma ->
        // 頼まれたら、すぐに置ける棚
        val shelf = Organ { posture ->
            posture.shelf.forEach { (key, page) ->
                if (kept.put(key, page.rev) != page.rev) {
                    soma.feel(Event.Shelved(key, page.rev, ok = true))
                }
            }
        }
        soma.start(listOf(Organ(shapes::add), shelf)) {
            // 棚を読むのに、少しかかる
            delay(1.seconds)
            Event.Born(ZoneOffset.UTC, Senses(), self = null)
        }
    }

    /** 目覚める前に伝えたことも、目覚めてから順に届く。 */
    @Test
    fun feltBeforeBirth_isNotLost() = runTest {
        val soma = soma()
        soma.feel(Event.Sensed { it.copy(online = true) })
        runCurrent()
        assertTrue(shapes.isEmpty())
        advanceTimeBy(2.seconds)
        assertTrue(soma.world.value.senses.online)
    }

    /** 形が変わらなければ、器官には何も言わない。 */
    @Test
    fun sameShape_isNotRepeated() = runTest {
        val soma = soma()
        advanceTimeBy(2.seconds)
        val before = shapes.size
        repeat(5) { soma.feelAndWait(Event.Tick) }
        assertEquals(before, shapes.size)
    }

    /** 望みへの答えが返り、頼んだ時刻になれば、ひとりでに時がたつ。 */
    @Test
    fun wish_isAnswered_andTimePassesByItself() = runTest {
        val soma = soma()
        assertEquals(Answer.Done, soma.wish(Wish.Consent))
        val until = Instant.parse("2026-12-21T03:10:00Z")
        assertEquals(Answer.Done, soma.wish(Wish.BeQuiet(until)))
        assertTrue(shapes.last().sealed)
        advanceTimeBy(9.minutes)
        assertTrue(shapes.last().sealed)
        advanceTimeBy(2.minutes)
        assertFalse(shapes.last().sealed)
    }
}
