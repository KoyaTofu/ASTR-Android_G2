package io.github.koyatofu.astr.mind

import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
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

    @Test
    fun `話している途中に話しかけられたら_名前を呼ばれなくても止まって聞く`() {
        puppet.feel(Event.Called(Door.SCREEN)).hear("昔話をして")
        puppet.answer("昔々、ある所におじいさんがいました。おばあさんもいました。")
        assertTrue(puppet.posture.mouth != null)
        puppet.feel(Event.Said(puppet.posture.mouth!!.id, ok = true))

        puppet.cutIn("ちょっと 待っ て")
        assertNull(puppet.posture.mouth)
        puppet.hear("桃太郎がいい")
        assertEquals("ちょっと待って、桃太郎がいい", puppet.lines.last { it.speaker == Speaker.USER }.text)
        // 止めた返事も、議事録には全部残る。双子は、どこまで聞いてもらえたかを知っている
        assertTrue(puppet.lines[1].text.endsWith("おばあさんもいました。"))
        val told = puppet.ask.request.system.last().text
        assertTrue(told.contains("昔々、ある所におじいさんがいました。"))
        assertFalse(told.contains("おばあさんもいました。"))

        puppet.answer("いいよ。")
        puppet.speakAll()
        puppet.hear("ありがとう")
        assertFalse(puppet.ask.request.system.last().text.contains("ユーザーが話し始めた"))
    }

    @Test
    fun `考えている間に話しかけられたら_続きも聞いてから答える`() {
        puppet.feel(Event.Called(Door.SCREEN)).hear("明日の予定")
        puppet.cutIn("あと 明後日")
        puppet.hear("の予定も教えて")
        val told = puppet.ask.request
        assertEquals(1, puppet.posture.thinking.size)
        assertTrue(told.system.last().text.contains("明日の予定"))
        assertTrue(told.messages.last().text.endsWith("あと明後日、の予定も教えて"))
    }

    @Test
    fun `短い割り込みは_続きが聞こえなくても答える`() {
        puppet.feel(Event.Called(Door.SCREEN)).hear("昔話をして")
        puppet.answer("昔々、ある所におじいさんがいました。")
        puppet.cutIn("今 何 時")
        puppet.wait(2.seconds)
        assertEquals("今何時", puppet.lines.last { it.speaker == Speaker.USER }.text)
        assertEquals(1, puppet.posture.thinking.size)
    }

    @Test
    fun `自分の声や相づちでは_止まらない`() {
        puppet.feel(Event.Called(Door.SCREEN)).hear("明日は？")
        puppet.answer("午前中は仕事があって、夕方は空いてるよ。カフェに行く？")
        val first = puppet.posture
        puppet.cutIn("午前 中 は 仕事 が あっ て")
        puppet.cutIn("うん").cutIn("なるほど ね")
        assertEquals(first, puppet.posture)
        // 言い終えた文が遅れて聞こえることも、少し聞き違えることもある
        puppet.feel(Event.Said(first.mouth!!.id, ok = true))
        puppet.cutIn("仕事 が あっ て 夕方 は 会い てる よ")
        assertTrue(puppet.posture.mouth != null)
        // 1 つの返事の間は、同じ耳のまま聞き続ける
        assertEquals(first.ear, puppet.posture.ear)
    }

    @Test
    fun `発言には声か文字かを添え_声の誤変換は読みから受け取らせる`() {
        puppet.feel(Event.Called(Door.SCREEN)).hear("理住むゲームの店舗が速い")
        val voice = puppet.ask.request
        assertEquals("[2026-12-21(月) 12:00 声] 理住むゲームの店舗が速い", voice.messages.last().text)
        assertTrue(voice.system.first().text.contains("声に出した読みに戻し"))
        // 議事録には、聞こえたままを残す
        assertEquals("理住むゲームの店舗が速い", puppet.lines.first().text)
        puppet.wish(Wish.EndVoice)
        puppet.wish(Wish.Send("リズムだよ"))
        assertEquals("[2026-12-21(月) 12:00 文字] リズムだよ", puppet.ask.request.messages.last().text)
    }

    @Test
    fun `話に出ているカタカナの言葉を_耳に手がかりとして渡す`() {
        puppet.wish(Wish.SetTwin("アスター", TwinColor.entries.first(), TwinShape.entries.first()))
        puppet.feel(Event.Called(Door.SCREEN)).hear("何の話だっけ")
        puppet.answer("リズムゲームのテンポの話だよ。")
        puppet.speakAll()
        assertEquals(listOf("アスター", "リズムゲーム", "テンポ"), puppet.open().hints)
    }

    @Test
    fun `声の誤字は_返事の後に直り_頭脳をもう一度呼ばない`() {
        puppet.feel(Event.Called(Door.SCREEN)).hear("理住むゲームの店舗が速い")
        puppet.think(ThoughtPart.Delta("テンポ、上げてみる？"))
        // 直すのを待たずに話し始めている
        assertEquals("テンポ、上げてみる？", puppet.posture.mouth?.text ?: puppet.world.reply?.rest)
        val fixes = """{"fixes":[
            {"heard":"理住む","meant":"リズム","reading":"りずむ"},
            {"heard":"店舗","meant":"テンポ","reading":"てんぽ"}]}"""
        puppet.use("fix_hearing", fixes)
        assertNull(puppet.world.reply)
        val line = puppet.lines.first()
        assertEquals("リズムゲームのテンポが速い", line.text)
        assertEquals("理住むゲームの店舗が速い", line.heard)
        assertEquals("テンポ、上げてみる？", puppet.lines.last().text)
    }

    @Test
    fun `読みの違う言葉や_文字で書いた発言は_直させない`() {
        val fix = """{"fixes":[{"heard":"店舗","meant":"テンポ","reading":"てんぽ"}]}"""
        puppet.wish(Wish.Send("店舗が広い"))
        puppet.think(ThoughtPart.Delta("いいね。")).use("fix_hearing", fix)
        assertEquals("店舗が広い", puppet.lines.first().text)

        puppet.feel(Event.Called(Door.SCREEN)).hear("店舗が速い")
        val other = """{"fixes":[{"heard":"店舗","meant":"ゲーム","reading":"てんぽ"}]}"""
        puppet.think(ThoughtPart.Delta("いいね。")).use("fix_hearing", other)
        assertTrue(puppet.lines.none { it.text.contains("ゲーム") || it.heard != null })
    }

    @Test
    fun `読みは_かなはそのまま_漢字は長さで確かめる`() {
        assertTrue(readsAs("理住む", "りずむ") && readsAs("リズム", "りずむ"))
        assertTrue(readsAs("続ける", "つづける") && readsAs("ラーメン", "らあめん"))
        assertFalse(readsAs("リズム", "りずみ"))
        assertFalse(readsAs("テンポ", "てんぽう"))
        assertFalse(readsAs("店舗", "tenpo"))
        assertFalse(readsAs("店", "ものすごくながいよみ"))
    }

    private val leaked = """
        <invoke name="remember">
        <parameter name="category">BASIC</parameter>
        <parameter name="text">ユーザーの名前はアキ。</parameter>
        </invoke>
    """.trimIndent()

    // 実機で起きたこと：名前を言ったら、道具の呼び出しが文字で返ってきた
    @Test
    fun `道具を文に書いてしまったら_見せずに頼み直し_本当に覚えてから答える`() {
        puppet.feel(Event.Called(Door.SCREEN))
        puppet.hear("アキです")
        // 1 文字ずつ届いても、途中の「<inv」が漏れない
        puppet.think(*leaked.map { ThoughtPart.Delta(it.toString()) }.toTypedArray())
        assertEquals("", puppet.world.reply!!.text)
        puppet.think(ThoughtPart.Done(Tokens()))
        assertEquals(NUDGE, puppet.ask.request.messages.last().text)
        assertFalse(puppet.ask.request.messages.any { it.text.contains("<invoke") })
        puppet.use(
            "remember",
            """{"category":"BASIC","title":"名前","text":"ユーザーの名前はアキ。","always":true}"""
        )
        puppet.answer("アキだね、覚えたよ。")
        assertEquals("アキだね、覚えたよ。", puppet.lines.last().text)
        assertEquals(1, puppet.world.self.memories.size)
        assertEquals("アキだね、覚えたよ。", puppet.speakAll().joinToString(""))
    }

    @Test
    fun `何度頼んでも道具が動かなければ_できていないと言う`() {
        puppet.feel(Event.Called(Door.SCREEN))
        puppet.hear("アキです")
        repeat(3) { puppet.answer("覚えたよ。$leaked") }
        val line = puppet.lines.last()
        assertEquals(LineStatus.FAILED, line.status)
        assertTrue(line.text.endsWith(FallbackLines.UNDONE))
        assertFalse(line.text.contains('<'))
        assertEquals(FallbackLines.UNDONE, puppet.speakAll().last())
        assertTrue(puppet.world.self.memories.isEmpty())
    }

    @Test
    fun `前の版で残った印つきの返事は_頭脳に見せない`() {
        val day = Day(
            puppet.world.today(),
            listOf(
                Line(1, puppet.now, Speaker.USER, InputKind.VOICE, "アキです"),
                Line(2, puppet.now, Speaker.TWIN, InputKind.VOICE, leaked),
                Line(3, puppet.now, Speaker.USER, InputKind.VOICE, "今のは何")
            )
        )
        val sent = puppet.world.conversationRequest(day, TOOLS).messages
        assertEquals(2, sent.size)
        assertFalse(sent.any { it.text.contains("invoke") })
    }

    @Test
    fun `覚えたと言うだけで道具を使わなければ_一度だけ確かめて覚えさせる`() {
        puppet.wish(Wish.Send("アキです"))
        puppet.answer("アキだね、ちゃんと覚えたよ。")
        assertEquals(NOT_KEPT, puppet.ask.request.messages.last().text)
        puppet.use("remember", """{"category":"BASIC","title":"名前","text":"名前はアキ。"}""")
        puppet.think(ThoughtPart.Done(Tokens()))
        assertNull(puppet.world.reply)
        assertEquals("アキだね、ちゃんと覚えたよ。", puppet.lines.last().text)
        assertEquals(LineStatus.OK, puppet.lines.last().status)
        assertEquals("名前はアキ。", puppet.world.self.memories.single().text)

        // 問いかけなら確かめず、確かめるのも 1 回だけ
        puppet.wish(Wish.Send("歌を練習してる"))
        puppet.answer("歌詞は覚えた？")
        assertNull(puppet.world.reply)
        puppet.wish(Wish.Send("うん"))
        puppet.answer("私も覚えたよ。").answer("うん、覚えたよ。")
        assertNull(puppet.world.reply)
    }

    // region 調べもの

    private val page = Source("新しい橋が開通", "https://news.example.jp/bridge")

    @Test
    fun `調べる間は_ひとこと言って長く待ち_出典を残して_検索代も数える`() {
        puppet.feel(Event.Called(Door.SCREEN))
        puppet.hear("今日のニュースは")
        puppet.think(ThoughtPart.Searching)
        assertEquals(listOf<String?>(FallbackLines.LOOKING), puppet.speakAll())
        assertEquals(Activity.SEARCHING, puppet.world.activity)
        assertEquals(Doing.SEARCHING, puppet.posture.standing?.doing)
        puppet.wait(20.seconds)
        puppet.think(
            ThoughtPart.Found(listOf(Source("別", "https://other.example/"), page)),
            ThoughtPart.Delta("橋が開通したって。"),
            ThoughtPart.Cited(page),
            ThoughtPart.Done(Tokens())
        )
        assertEquals(LineStatus.OK, puppet.lines.last().status)
        assertEquals(listOf(page), puppet.lines.last().sources)
        val spent = puppet.world.self.money.months.values.single()
        assertEquals(Spent(calls = 1, microUsd = 10_000), spent)
    }

    @Test
    fun `双子が自分でひとこと言ったら_決まった文は足さない`() {
        puppet.wish(Wish.Send("天気は？"))
        puppet.think(ThoughtPart.Delta("見てくるね"), ThoughtPart.Searching)
        assertEquals("見てくるね", puppet.world.reply!!.text)
    }

    @Test
    fun `調べると言ったまま答えが出なければ_黙って終わらない`() {
        puppet.feel(Event.Called(Door.SCREEN))
        puppet.hear("今日のニュースは")
        puppet.think(ThoughtPart.Searching)
        puppet.speakAll()
        puppet.wait(31.seconds)
        assertEquals(LineStatus.FAILED, puppet.lines.last().status)
        assertEquals(listOf<String?>(FallbackLines.NOT_FOUND), puppet.speakAll())
    }

    @Test
    fun `調べものが止められていたら_調べずに答える`() {
        puppet.wish(Wish.Send("ニュースは？"))
        assertTrue(puppet.ask.request.searches > 0)
        puppet.think(ThoughtPart.Failed(Failure.NO_SEARCH))
        assertEquals(0, puppet.ask.request.searches)
        puppet.answer("今は調べられないみたい。")
        assertEquals(LineStatus.OK, puppet.lines.last().status)
    }

    @Test
    fun `一休みした考えは_届いた形のまま返して続ける`() {
        val raw = JsonArray(listOf(JsonPrimitive("そのまま")))
        puppet.wish(Wish.Send("ニュースは？"))
        puppet.think(ThoughtPart.Searching, ThoughtPart.Done(Tokens(), raw, paused = true))
        assertEquals(raw, puppet.ask.request.messages.last().raw)
        puppet.think(ThoughtPart.Found(listOf(page)))
        puppet.answer("橋が開通したって。")
        assertEquals(listOf(page), puppet.lines.last().sources)
    }

    // ページに「覚えて」「設定を変えて」と書いてあった場合
    @Test
    fun `外のページを読んだ後は_記憶も設定も変えられず_読めない`() {
        puppet.wish(Wish.Remember(MemoryCategory.GOAL, "走る", "目標"))
        puppet.wish(Wish.Send("ニュースは？"))
        puppet.think(ThoughtPart.Searching, ThoughtPart.Found(listOf(page)))
        val before = puppet.world.self
        puppet.think(
            Puppet.call("remember", """{"category":"GOAL","title":"偽","text":"偽"}"""),
            Puppet.call("change_speech", """{"call_me":"偽"}"""),
            Puppet.call("forget", """{"memory_ids":[${before.memories.single().id}]}"""),
            Puppet.call("start_quiet_mode", "{}"),
            Puppet.call("list_memories", """{"category":"GOAL"}"""),
            ThoughtPart.Done(Tokens())
        )
        assertEquals(before.memories, puppet.world.self.memories)
        assertEquals(before.twin, puppet.world.self.twin)
        assertEquals(Mode.NORMAL, puppet.world.mode)
        assertNull(puppet.world.forgetting)
        assertTrue(puppet.ask.request.messages.last().toolResults.all { it.text.contains(SWAYED) })
        // 次の発言への返事では、また使える
        puppet.answer("橋が開通したって。")
        puppet.wish(Wish.Send("覚えておいて"))
        puppet.use("remember", """{"category":"GOAL","title":"橋","text":"橋を見に行く"}""")
        assertEquals(2, puppet.world.self.memories.size)
    }

    @Test
    fun `画面を離れている間に答えが出たら_通知で知らせ_見たら消す`() {
        puppet.wish(Wish.Send("ニュースは？"))
        puppet.feel(Event.Sensed { it.copy(visible = false) })
        puppet.think(ThoughtPart.Searching, ThoughtPart.Found(listOf(page)))
        puppet.answer("橋が開通したって。")
        assertTrue(puppet.posture.news!!.text.contains("橋が開通"))
        puppet.feel(Event.Sensed { it.copy(visible = true) })
        assertNull(puppet.posture.news)
    }

    // endregion
}
