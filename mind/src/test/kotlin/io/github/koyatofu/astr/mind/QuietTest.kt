package io.github.koyatofu.astr.mind

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuietTest {
    private val night = Entry(
        kind = EntryKind.QUIET,
        days = DayOfWeek.entries.toSet(),
        start = LocalTime.of(22, 0),
        end = LocalTime.of(7, 0)
    )
    private val puppet = Puppet()

    @Test
    fun `始めたら_聞くのも話すのもすぐやめる`() {
        puppet.feel(Event.Called(Door.SCREEN)).hear("ねえ")
        puppet.think(ThoughtPart.Delta("なに？ どう"))
        puppet.wish(Wish.BeQuiet(null))
        assertTrue(puppet.posture.sealed)
        assertNull(puppet.posture.mouth)
        assertEquals(QuietNote(null, releasable = true), puppet.posture.quietNote)
    }

    @Test
    fun `棚に残せるまで_耳を開けない`() {
        puppet.wish(Wish.BeQuiet(null))
        puppet.wish(Wish.Release(confirmed = false))
        assertTrue(puppet.posture.sealed)
        puppet.shelve()
        assertEquals(Mode.NORMAL, puppet.world.mode)
    }

    @Test
    fun `棚に残せなければ_閉じたままにする`() {
        puppet.wish(Wish.BeQuiet(null))
        puppet.wish(Wish.Release(confirmed = false))
        puppet.shelve(ok = false)
        assertTrue(puppet.world.self.quiet.on)
        puppet.wish(Wish.Release(confirmed = false))
        puppet.wait(2.seconds)
        assertTrue(puppet.posture.sealed)
        assertEquals(Notice.STORAGE_FAILED, puppet.world.notice)
    }

    @Test
    fun `話すを選んで解除したら_そのまま話し始める`() {
        puppet.wish(Wish.BeQuiet(null))
        puppet.wish(Wish.Release(confirmed = false, thenTalk = true))
        puppet.shelve()
        assertTrue(puppet.posture.ear is Ear.Open)
    }

    @Test
    fun `終わる時刻が来たら_自分で解ける`() {
        puppet.wish(Wish.BeQuiet(puppet.now + 1.hours))
        puppet.wait(1.hours)
        puppet.shelve()
        assertEquals(Mode.NORMAL, puppet.world.mode)
    }

    @Test
    fun `双子は_始められるが解けない`() {
        puppet.wish(Wish.Send("1時間静かにして"))
        puppet.use("start_quiet_mode", """{"minutes":60}""")
        assertEquals(puppet.now + 1.hours, puppet.world.self.quiet.until)
        assertTrue(!Law.allows(Who.TWIN, Wish.Release(confirmed = true)))
    }

    @Test
    fun `時間割の時刻に始まり_終わりが来ても解くまで続く`() {
        puppet.wish(Wish.SaveEntry(night))
        puppet.wait(10.hours)
        assertEquals(Mode.QUIET, puppet.world.mode)
        assertEquals(at("2026-12-22T07:00:00"), puppet.posture.quietNote?.until)
        puppet.wait(9.hours)
        assertEquals(QuietNote(null, releasable = true), puppet.posture.quietNote)
    }

    @Test
    fun `時間割の途中の解除は_確かめてから_次の夜にはまた始まる`() {
        puppet.wish(Wish.SaveEntry(night))
        puppet.wait(11.hours)
        assertTrue(puppet.wish(Wish.Release(confirmed = false)) is Answer.NeedsConfirmation)
        puppet.wish(Wish.Release(confirmed = true))
        puppet.shelve()
        assertEquals(Mode.NORMAL, puppet.world.mode)
        puppet.wait(12.hours)
        assertEquals(Mode.NORMAL, puppet.world.mode)
        puppet.wait(11.hours)
        assertEquals(Mode.QUIET, puppet.world.mode)
    }

    @Test
    fun `眠っている間に過ぎた予定も_取り戻して閉じる`() {
        puppet.wish(Wish.SaveEntry(night))
        val next = Puppet(puppet.world.self, at("2026-12-22T09:00:00"))
        assertEquals(Mode.QUIET, next.world.mode)
    }

    @Test
    fun `自分が読めなければ_解くまで閉じておく`() {
        val lost = live(World(), Event.Born(TOKYO, Puppet.SENSES, "{壊れた"), puppet.now)
        assertTrue(postureOf(lost).sealed)
        assertEquals(Notice.SELF_LOST, lost.notice)
    }

    @Test
    fun `おかしな予定と過ぎた例外日は断る`() {
        puppet.assertRefused(Wish.SaveEntry(night.copy(days = emptySet())), "曜日がない")
        puppet.wish(Wish.SaveEntry(night))
        puppet.assertRefused(Wish.SaveEntry(night), "同じ予定がある")
        puppet.assertRefused(Wish.AddException(LocalDate.parse("2026-12-20")), "過ぎた日")
        assertEquals(Answer.Done, puppet.wish(Wish.AddException(LocalDate.parse("2026-12-21"))))
        puppet.wait(11.hours)
        assertEquals(Mode.NORMAL, puppet.world.mode)
    }

    @Test
    fun `タイマーは_聞かないモード中でも鳴り_五分で過ぎたと知らせる`() {
        puppet.wish(Wish.StartTimer(3.minutes, " パスタ "))
        puppet.wish(Wish.BeQuiet(null))
        assertTrue(puppet.posture.alarms.any { it is Alarm.Bell })
        puppet.wait(3.minutes)
        assertTrue(puppet.posture.ringing.isNotEmpty())
        puppet.wait(5.minutes)
        assertTrue(puppet.posture.ringing.isEmpty())
        assertEquals("パスタ", puppet.posture.missedNotes.single().label)
    }

    @Test
    fun `止めたタイマーは_目覚め直しても鳴らない`() {
        puppet.wish(Wish.StartTimer(1.minutes, null))
        puppet.wait(1.minutes)
        puppet.wish(Wish.StopTimer(null))
        val next = Puppet(puppet.world.self, puppet.now)
        assertTrue(next.posture.ringing.isEmpty() && next.posture.missedNotes.isEmpty())
        puppet.assertRefused(Wish.StopTimer(null), "鳴っているタイマーがない")
    }

    @Test
    fun `正確に鳴らせないなら_かけずに案内する`() {
        puppet.feel(Event.Sensed { it.copy(exactAlarmAllowed = false) })
        puppet.assertRefused(Wish.StartTimer(1.minutes, null), "正確な時刻に鳴らす権限がない")
        assertTrue(puppet.world.needsExactAlarm)
    }
}
