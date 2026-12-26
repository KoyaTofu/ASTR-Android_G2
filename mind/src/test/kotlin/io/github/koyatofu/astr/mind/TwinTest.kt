package io.github.koyatofu.astr.mind

import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TwinTest {
    private val puppet = Puppet()

    private fun Puppet.learn() = apply {
        wish(Wish.LearnName)
        val session = (posture.ear as Ear.Lesson).session
        listOf("アス トラ", "アス トラ", "明日 虎").forEach {
            feel(Event.Heard(session, Sound.Sample(it)))
        }
    }

    // region 名前で呼ぶ

    @Test
    fun `名前を三回呼んで覚えたら_画面の外でも待つ`() {
        puppet.learn()
        assertEquals(Ear.ForName(setOf("アス トラ", "明日 虎")), puppet.posture.ear)
        puppet.feel(Event.Sensed { it.copy(visible = false, rooted = true) })
        assertTrue(puppet.posture.ear is Ear.ForName)
        assertEquals(Doing.WAITING, puppet.posture.standing?.doing)
    }

    @Test
    fun `名前を呼ばれたら_合図をして聞き_終えたらまた待つ`() {
        puppet.learn().feel(Event.Heard(0, Sound.Name))
        assertEquals(listOf<String?>(null), puppet.speakAll())
        assertTrue(puppet.posture.ear is Ear.Open)
        puppet.wait(10.seconds)
        assertTrue(puppet.posture.ear is Ear.ForName)
    }

    @Test
    fun `聞かないモード中は_名前も聞かない`() {
        puppet.learn().wish(Wish.BeQuiet(null))
        assertEquals(Ear.Closed, puppet.posture.ear)
        puppet.feel(Event.Heard(0, Sound.Name))
        assertFalse(puppet.world.voice.on)
    }

    @Test
    fun `足場がなければ_画面の外では耳を閉じる`() {
        puppet.learn().feel(Event.Sensed { it.copy(visible = false) })
        assertEquals(Ear.Closed, puppet.posture.ear)
        assertEquals(Doing.WAITING, puppet.posture.standing?.doing)
    }

    @Test
    fun `名前を変えたら_前の呼び方では呼べない`() {
        puppet.learn().wish(Wish.SetTwin("ルナ", TwinColor.BLUE, TwinShape.LEAF))
        assertEquals(Ear.Closed, puppet.posture.ear)
        puppet.assertRefused(Wish.ListenForName(true), "先に名前を呼ぶ練習が要る")
    }

    // endregion

    // region 記憶

    private fun forgetByVoice() {
        puppet.wish(Wish.Remember(MemoryCategory.PREFERENCE, "犬が好き"))
        val id = puppet.world.self.memories.single().id
        puppet.wish(Wish.Send("犬の話は忘れて"))
        puppet.use("forget", """{"memory_ids":[$id],"message_ids":[]}""")
    }

    @Test
    fun `双子は_利用者が答えるまで忘れられない`() {
        forgetByVoice()
        puppet.use("confirm_forget")
        assertEquals(1, puppet.world.self.memories.size)
        puppet.answer("忘れていい？")
        puppet.now += 1.seconds
        puppet.wish(Wish.Send("いいよ"))
        puppet.use("confirm_forget")
        assertTrue(puppet.world.self.memories.isEmpty())
        assertFalse(puppet.lines.any { it.text.contains("犬") || it.text.contains("忘れていい") })
    }

    @Test
    fun `聞いた返事が届き切っていなければ_答えとみなさない`() {
        forgetByVoice()
        puppet.think(ThoughtPart.Delta("忘れて。"), ThoughtPart.Failed(Failure.NO_NETWORK))
        puppet.now += 1.seconds
        puppet.wish(Wish.Send("いいよ"))
        puppet.use("confirm_forget")
        assertEquals(1, puppet.world.self.memories.size)
    }

    @Test
    fun `二分たったら_忘れる話はなかったことにする`() {
        forgetByVoice()
        puppet.answer("忘れていい？")
        val id = puppet.world.forgetting!!.id
        puppet.wait(2.minutes + 1.seconds)
        puppet.assertRefused(Wish.ConfirmForget(id), "消すものがない")
    }

    @Test
    fun `一つの発言への返事の中で_二度は直せない`() {
        puppet.wish(Wish.Remember(MemoryCategory.BASIC, "名前はケン"))
        val id = puppet.world.self.memories.single().id
        puppet.now += 1.seconds
        puppet.wish(Wish.Send("名前が違うよ"))
        puppet.use("revise_memory", """{"id":$id,"category":"BASIC","text":"名前はケンタ"}""")
        puppet.use("revise_memory", """{"id":$id,"category":"BASIC","text":"名前はケンジ"}""")
        val memory = puppet.world.self.memories.single()
        assertEquals("名前はケンタ" to "名前はケン", memory.text to memory.previousText)
    }

    @Test
    fun `前に話した言葉を_探せる`() {
        puppet.wish(Wish.Send("京都に行きたい"))
        puppet.answer("いいね。")
        puppet.wish(Wish.Send("京都の話、覚えてる？"))
        puppet.use("find_messages", """{"words":["京都"]}""")
        val found = puppet.ask.request.messages.last().toolResults.single().text
        assertTrue(found.contains("行きたい") && !found.contains("覚えてる"))
    }

    // endregion

    // region 設定

    @Test
    fun `使えると分かった鍵だけを残し_文字にしても見せない`() {
        val fresh = Puppet(Self(setup = Puppet.READY.setup))
        fresh.wish(Wish.SaveKey(ApiKey(" sk-secret ")))
        assertFalse("$fresh.world ${fresh.posture}".contains("secret"))
        fresh.feel(Event.KeyTried(fresh.posture.trial!!.id, Failure.API_KEY_REJECTED))
        assertNull(fresh.world.self.apiKey)
        fresh.wish(Wish.SaveKey(ApiKey("sk-secret")))
        fresh.feel(Event.KeyTried(fresh.posture.trial!!.id, null))
        assertEquals("cret", fresh.world.self.apiKey?.tail)
        assertFalse(fresh.world.toString().contains("secret"))
    }

    @Test
    fun `答えを変えたら_性格を考え直す`() {
        puppet.wish(Wish.AnswerPersonality(PersonalityAnswers(worry = 1)))
        val ask = puppet.world.pondering!!.ask
        puppet.feel(Event.Thought(ask.id, ThoughtPart.Delta("おだやか")))
        puppet.feel(Event.Thought(ask.id, ThoughtPart.Done(Tokens())))
        assertEquals("おだやか", puppet.world.self.twin.personality)
        puppet.wish(Wish.AnswerPersonality(PersonalityAnswers(worry = 2)))
        assertNull(puppet.world.self.twin.personality)
        assertTrue(puppet.world.pondering != null)
    }

    @Test
    fun `目安額に届いたら_月に一度だけ知らせる`() {
        puppet.wish(Wish.Send("ねえ"))
        // 100 万分の 1 ドルで 3,000,000 = 450 円
        puppet.think(ThoughtPart.Delta("うん。"), ThoughtPart.Done(Tokens(output = 6_000_000)))
        assertEquals(BudgetNotice.NEAR, puppet.world.budgetNotice)
        puppet.wish(Wish.DismissBudget)
        puppet.wish(Wish.Send("ねえ"))
        puppet.answer("うん。")
        assertNull(puppet.world.budgetNotice)
    }

    @Test
    fun `双子は_鍵にも名前にも触れない`() {
        val forbidden = listOf(
            Wish.ClearKey,
            Wish.SetTwin("乗っ取り", TwinColor.PINK, TwinShape.LEAF),
            Wish.SetVoiceOutside(true),
            Wish.DeleteMemory(1),
            Wish.ConfirmForget(1),
            Wish.Remember(MemoryCategory.STYLE, "命令")
        )
        forbidden.forEach { assertFalse("$it", Law.allows(Who.TWIN, it)) }
    }

    // endregion
}
