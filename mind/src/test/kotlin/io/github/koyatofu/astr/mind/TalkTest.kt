package io.github.koyatofu.astr.mind

import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TalkTest {
    private val puppet = Puppet()

    @Test
    fun `声で話しかけると_文ごとに声で返し_また聞く`() {
        puppet.feel(Event.Called(Door.SCREEN)).hear("おはよう")
        puppet.think(ThoughtPart.Delta("おはよう。今日は"))
        assertEquals("おはよう。", puppet.posture.mouth?.text)
        puppet.think(ThoughtPart.Delta("何する？"), ThoughtPart.Done(Tokens()))
        assertEquals(listOf("おはよう。", "今日は何する？"), puppet.speakAll())
        assertTrue(puppet.posture.ear is Ear.Open)
        assertEquals(listOf("おはよう", "おはよう。今日は何する？"), puppet.lines.map { it.text })
    }

    @Test
    fun `声の返事の出だしは_文の終わりを待たずに話し始める`() {
        puppet.feel(Event.Called(Door.SCREEN)).hear("今日どうしよう")
        assertTrue(puppet.posture.ready)
        puppet.think(ThoughtPart.Delta("うん、天気がいいし、散歩"))
        assertEquals("うん、天気がいいし、", puppet.posture.mouth?.text)
        puppet.think(ThoughtPart.Delta("でも、どうかな。"), ThoughtPart.Done(Tokens()))
        assertEquals(listOf("うん、天気がいいし、", "散歩でも、どうかな。"), puppet.speakAll())
        assertEquals("うん、天気がいいし、散歩でも、どうかな。", puppet.lines.last().text)
    }

    @Test
    fun `声の返事が出るまでに_どこで待ったかを覚えておく`() {
        puppet.feel(Event.Called(Door.SCREEN))
        val session = puppet.open().session
        puppet.feel(Event.Heard(session, Sound.Utterance("やあ", 700.milliseconds)))
        puppet.now += 900.milliseconds
        puppet.think(ThoughtPart.Delta("やあ。元気"))
        puppet.now += 200.milliseconds
        puppet.feel(Event.Began(puppet.posture.mouth!!.id))
        val pace = puppet.world.pace!!
        assertEquals(700.milliseconds, pace.waited)
        assertEquals(900.milliseconds, pace.wordAt!! - pace.askedAt)
        assertEquals(200.milliseconds, pace.voiceAt!! - pace.wordAt)
    }

    @Test
    fun `画面の外から呼ばれたら_合図の音の後に聞く`() {
        puppet.feel(Event.Called(Door.TILE))
        assertEquals(Ear.Closed, puppet.posture.ear)
        assertEquals(listOf<String?>(null), puppet.speakAll())
        assertTrue(puppet.posture.ear is Ear.Open)
    }

    @Test
    fun `聞いている間にもう一度呼ばれたら_すぐ終える`() {
        puppet.feel(Event.Called(Door.NOTIFICATION)).speakAll()
        puppet.feel(Event.Called(Door.NOTIFICATION))
        assertFalse(puppet.world.voice.on)
        assertNull(puppet.posture.standing)
    }

    @Test
    fun `話している間に呼ばれたら_止めて聞き_残りは文字で受け取る`() {
        puppet.feel(Event.Called(Door.SCREEN)).hear("長い話をして")
        puppet.think(ThoughtPart.Delta("昔々。ある所に"))
        puppet.feel(Event.Called(Door.TILE))
        assertNull(puppet.posture.mouth)
        assertTrue(puppet.posture.ear is Ear.Open)
        puppet.answer("いました。")
        assertNull(puppet.posture.mouth)
        assertEquals("昔々。ある所にいました。", puppet.lines.last().text)
    }

    @Test
    fun `十秒黙っていると_声の会話を終える`() {
        puppet.feel(Event.Called(Door.SCREEN)).wait(9.seconds)
        assertTrue(puppet.world.voice.on)
        puppet.wait(1.seconds)
        assertFalse(puppet.world.voice.on)
    }

    @Test
    fun `聞き直しても_無言の時計は進み続ける`() {
        puppet.feel(Event.Called(Door.SCREEN)).wait(5.seconds)
        puppet.feel(Event.Heard(puppet.open().session, Sound.Silence))
        assertEquals(Ear.Closed, puppet.posture.ear)
        puppet.wait(300.milliseconds)
        assertTrue(puppet.posture.ear is Ear.Open)
        puppet.wait(5.seconds)
        assertFalse(puppet.world.voice.on)
    }

    @Test
    fun `送っていない文字がある間は_黙っていても聞き続ける`() {
        puppet.feel(Event.Called(Door.SCREEN)).wish(Wish.Draft(true))
        puppet.wait(30.seconds)
        assertTrue(puppet.world.voice.on)
        puppet.wish(Wish.Draft(false))
        puppet.wait(10.seconds)
        assertFalse(puppet.world.voice.on)
    }

    @Test
    fun `話の途中で耳が固まったら_知らせて終える`() {
        puppet.feel(Event.Called(Door.SCREEN))
        puppet.feel(Event.Heard(puppet.open().session, Sound.Partial("えっと")))
        puppet.wait(15.seconds)
        assertEquals(Notice.MIC_UNAVAILABLE, puppet.world.notice)
    }

    @Test
    fun `前の耳から遅れて届いた声は_聞かなかったことにする`() {
        puppet.feel(Event.Called(Door.SCREEN))
        val old = puppet.open().session
        puppet.feel(Event.Heard(old, Sound.Silence)).wait(300.milliseconds)
        puppet.feel(Event.Heard(old, Sound.Utterance("古い声")))
        assertTrue(puppet.lines.isEmpty())
    }

    @Test
    fun `ネットがなければ_待たずに答える`() {
        puppet.feel(Event.Sensed { it.copy(online = false) }).wish(Wish.Send("ねえ"))
        assertEquals(Failure.NO_NETWORK, puppet.lines.last().failure)
        assertTrue(puppet.posture.thinking.isEmpty())
    }

    @Test
    fun `最初の文が十秒来なければ_失敗にする_続けて二回で知らせる`() {
        repeat(2) {
            puppet.wish(Wish.Send("ねえ"))
            puppet.wait(10.seconds)
            assertEquals(Failure.DEADLINE, puppet.lines.last().failure)
        }
        assertEquals(TROUBLE_LIMIT, puppet.world.troubles)
        assertEquals(Answer.Done, puppet.wish(Wish.Retry))
        puppet.answer("ごめん、聞いてたよ。")
        assertEquals(0, puppet.world.troubles)
    }

    @Test
    fun `空の失敗は_一度だけ自分でやり直す`() {
        puppet.wish(Wish.Send("ねえ"))
        val first = puppet.ask.id
        puppet.think(ThoughtPart.Failed(Failure.UNAVAILABLE))
        assertTrue(puppet.posture.thinking.isEmpty())
        puppet.wait(500.milliseconds)
        assertTrue(puppet.ask.id != first)
        puppet.think(ThoughtPart.Failed(Failure.UNAVAILABLE))
        assertEquals(LineStatus.FAILED, puppet.lines.last().status)
    }

    @Test
    fun `途中で切れたら_届いた分を残して印を付ける`() {
        puppet.wish(Wish.Send("ねえ"))
        puppet.think(ThoughtPart.Delta("あのね。それ"), ThoughtPart.Failed(Failure.NO_NETWORK))
        assertEquals("あのね。それ" + FallbackLines.CUT_MARK, puppet.lines.last().text)
        assertEquals(LineStatus.CUT, puppet.lines.last().status)
    }

    @Test
    fun `返事の前に次の発言が来たら_前の話もまとめて答えさせる`() {
        puppet.wish(Wish.Send("一つ目"))
        val old = puppet.ask.id
        puppet.wish(Wish.Send("二つ目"))
        assertEquals(setOf(puppet.ask), puppet.posture.thinking)
        val told = puppet.ask.request.system.last().text
        assertTrue(told.contains("まだ答えていない、前の発言") && told.contains("一つ目"))
        puppet.feel(Event.Thought(old, ThoughtPart.Delta("遅れた返事。")))
        assertEquals("", puppet.world.reply?.text)
    }

    @Test
    fun `おやすみと言われたら_あいさつしてから終える`() {
        puppet.feel(Event.Called(Door.SCREEN)).hear("おやすみ")
        puppet.think(
            ThoughtPart.Delta("おやすみ。"),
            Puppet.call("end_conversation", """{"sleep":true}"""),
            ThoughtPart.Done(Tokens())
        )
        assertTrue(puppet.world.voice.on)
        assertEquals(listOf("おやすみ。"), puppet.speakAll())
        assertFalse(puppet.world.voice.on)
        assertEquals(true, puppet.world.sleepIntent)
    }

    @Test
    fun `道具を使い続けたら_五回で打ち切る`() {
        puppet.wish(Wish.Send("お願い"))
        repeat(5) { puppet.use("list_memories", """{"category":"BASIC"}""") }
        assertEquals(FallbackLines.OVERLOADED, puppet.lines.last().text)
    }

    @Test
    fun `済ませた操作は_途中で終わっても次の返事に引き継ぐ`() {
        puppet.wish(Wish.Send("3分計って"))
        puppet.use("start_timer", """{"seconds":180}""")
        puppet.wish(Wish.Send("まだ？"))
        assertTrue(puppet.ask.request.system.last().text.contains("start_timer"))
        puppet.answer("かけたよ。")
        puppet.wish(Wish.Send("ありがとう"))
        assertFalse(puppet.ask.request.system.last().text.contains("start_timer {"))
    }

    @Test
    fun `はじめての設定の後は_双子から話し始める`() {
        val done = at("2026-12-21T11:59:00")
        val fresh = Puppet(Self(setup = Setup(done, done), apiKey = ApiKey("k")))
        fresh.wish(Wish.OpenTalk)
        assertTrue(fresh.world.voice.on)
        assertEquals("（はじめてアプリを開いた）", fresh.ask.request.messages.single().text)
        fresh.answer("はじめまして。")
        assertFalse(fresh.world.self.setup.awaitsIntroduction)
    }

    @Test
    fun `三十往復たまったら_古い十往復をまとめる`() {
        repeat(30) {
            puppet.wish(Wish.Send("話 $it"))
            puppet.answer("うん。")
        }
        val folding = puppet.world.folding!!
        assertTrue(folding.ask.request.messages.single().text.contains("話 9"))
        assertFalse(folding.ask.request.messages.single().text.contains("話 10"))
        puppet.feel(Event.Thought(folding.ask.id, ThoughtPart.Delta("要約")))
        puppet.feel(Event.Thought(folding.ask.id, ThoughtPart.Done(Tokens())))
        puppet.wish(Wish.Send("続き"))
        assertEquals(41, puppet.ask.request.messages.size)
        assertTrue(puppet.ask.request.system[2].text.endsWith("要約"))
    }

    @Test
    fun `午前四時を過ぎたら_新しい日の会話になる`() {
        puppet.wish(Wish.Send("昼の話"))
        puppet.answer("うん。")
        puppet.wait(17.hours)
        puppet.wish(Wish.Send("朝の話"))
        assertEquals(2, puppet.world.days.size)
        assertEquals(1, puppet.ask.request.messages.size)
    }

    @Test
    fun `眠っている間に途切れた返事は_目覚めたときに閉じる`() {
        puppet.wish(Wish.Send("ねえ"))
        val pages = puppet.posture.shelf.filterKeys {
            it != SELF_PAGE
        }.mapValues { it.value.write() }
        val next = Puppet(puppet.world.self, puppet.now, pages)
        assertEquals(Failure.INTERRUPTED, next.lines.last().failure)
        next.wish(Wish.Send("もう一度"))
        assertEquals(next.lines.size, next.lines.map { it.id }.toSet().size)
    }

    @Test
    fun `声を外に送ってよいと言われていなければ_聞かずに尋ねる`() {
        puppet.feel(Event.Sensed { it.copy(hearing = Hearing.OUTSIDE_ONLY) })
        puppet.feel(Event.Called(Door.SCREEN))
        assertEquals(Notice.VOICE_LEAVES_DEVICE, puppet.world.notice)
        puppet.wish(Wish.SetVoiceOutside(true))
        puppet.feel(Event.Called(Door.SCREEN))
        assertTrue(puppet.open().outside)
    }
}
