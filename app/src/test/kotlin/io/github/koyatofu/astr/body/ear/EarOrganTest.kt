package io.github.koyatofu.astr.body.ear

import io.github.koyatofu.astr.mind.Doing
import io.github.koyatofu.astr.mind.Ear
import io.github.koyatofu.astr.mind.Event
import io.github.koyatofu.astr.mind.Posture
import io.github.koyatofu.astr.mind.Sound
import io.github.koyatofu.astr.mind.Standing
import java.io.IOException
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class EarOrganTest {
    private val heard = mutableListOf<Event>()

    /** 今マイクを開けている耳。2 つ同時に開いたら、テストを落とす。 */
    private var holder: String? = null
    private var opened = 0

    /** マイクを手放すのに少しかかる、本物に近い耳。 */
    private suspend fun <T> hold(who: String, work: suspend () -> T): T {
        check(holder == null) { "$holder がまだ開いているのに、$who が開いた" }
        holder = who
        opened++
        try {
            return work()
        } finally {
            withContext(NonCancellable) { delay(300.milliseconds) }
            holder = null
        }
    }

    private var broken = false
    private var called = false

    private val talk = object : TalkHearing {
        override suspend fun listen(ear: Ear.Open, partial: (Sound) -> Unit) = hold("話") {
            partial(Sound.Partial("明日"))
            delay(1_000.milliseconds)
            Sound.Utterance("明日の予定")
        }
    }
    private val inner = object : InnerHearing {
        override suspend fun waitForName(samples: Set<String>) = hold("名前") {
            if (broken) throw IOException("通話中")
            if (!called) awaitCancellation()
        }

        override suspend fun overhear(emit: (Sound) -> Unit) = hold("横") {
            if (broken) throw IOException("通話中")
            emit(Sound.Overheard("待っ て"))
            awaitCancellation()
        }

        override suspend fun practice(emit: (Sound) -> Unit) = hold("練習") { awaitCancellation() }
    }

    private fun TestScope.organ() = EarOrgan(talk, inner, { heard += it }, backgroundScope)

    private fun shape(ear: Ear) =
        Posture(sealed = false, ear = ear, standing = Standing(Doing.LISTENING, null))

    private val forName = shape(Ear.ForName(setOf("アスター")))

    /** 形がどれだけ速く変わっても、前の耳がマイクを手放すまで、次の耳は開けない。 */
    @Test
    fun changingShapes_neverOpensTwoEars() = runTest {
        val organ = organ()
        organ.take(forName)
        runCurrent()
        organ.take(shape(Ear.Open(1, outside = false)))
        organ.take(forName)
        organ.take(shape(Ear.Lesson(2)))
        organ.take(shape(Ear.Open(3, outside = false)))
        runCurrent()
        assertEquals("名前", holder)
        advanceTimeBy(500.milliseconds)
        assertEquals("話", holder)
        advanceTimeBy(1_500.milliseconds)

        assertEquals(
            listOf(
                Event.Heard(3, Sound.Partial("明日")),
                Event.Heard(3, Sound.Utterance("明日の予定"))
            ),
            heard
        )
    }

    /** 同じ形を何度渡しても、開け直さない。閉じる形なら、閉じる。 */
    @Test
    fun sameShape_doesNothing() = runTest {
        val organ = organ()
        repeat(3) {
            organ.take(forName)
            runCurrent()
        }
        assertEquals(1, opened)
        organ.take(Posture())
        advanceTimeBy(400.milliseconds)
        assertEquals(null, holder)
    }

    /** 名前を呼ばれたら伝え、心が応えなければ、また待つ。 */
    @Test
    fun name_isTold_thenWaitsAgain() = runTest {
        val organ = organ()
        called = true
        organ.take(forName)
        advanceTimeBy(1_000.milliseconds)
        assertEquals(listOf<Event>(Event.Heard(0, Sound.Name)), heard)
        called = false
        advanceTimeBy(1_000.milliseconds)
        assertEquals("名前", holder)
    }

    /** 通話などでマイクを取れない間は、間を延ばして待ち、空いたらまた聞く。 */
    @Test
    fun busyMicrophone_isRetriedLessAndLess() = runTest {
        val organ = organ()
        broken = true
        organ.take(forName)
        advanceTimeBy(10.minutes)
        assertTrue("試しすぎ: $opened", opened in 8..15)
        broken = false
        advanceTimeBy(2.minutes)
        assertEquals("名前", holder)
    }

    /** 双子が話している間も聞こえたことを伝え、話を聞く形になったら、マイクを手放してから渡す。 */
    @Test
    fun overheard_isTold_andMicrophoneIsHandedOver() = runTest {
        val organ = organ()
        organ.take(shape(Ear.Aside(4)))
        runCurrent()
        assertEquals(listOf<Event>(Event.Heard(4, Sound.Overheard("待っ て"))), heard)
        organ.take(shape(Ear.Open(5, outside = false)))
        advanceTimeBy(400.milliseconds)
        assertEquals("話", holder)
    }

    /** 話しながら聞けない機種でも、会話は続けられる。 */
    @Test
    fun overhearingFails_andTalkGoesOn() = runTest {
        val organ = organ()
        broken = true
        organ.take(shape(Ear.Aside(4)))
        advanceTimeBy(1_000.milliseconds)
        assertTrue(heard.isEmpty())
        organ.take(shape(Ear.Open(5, outside = false)))
        advanceTimeBy(1_500.milliseconds)
        assertEquals(Event.Heard(5, Sound.Utterance("明日の予定")), heard.last())
    }
}
