package io.github.koyatofu.astr.mind

import java.time.DayOfWeek
import java.time.LocalTime
import kotlin.random.Random
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 法則を、でたらめな出来事の列で確かめる。
 *
 * 人が思いつかない順番（解除の途中で呼ばれる、忘れる途中で日が変わるなど）で、約束が破れないかを見る。
 * 失敗したら、種の番号が出る。同じ種なら、必ず同じ列になる。
 */
class LawsTest {
    @Test
    fun `どんな順番で何が起きても_法則は破れない`() {
        repeat(SEEDS) { seed ->
            val life = Life(Random(seed))
            repeat(STEPS) { step ->
                try {
                    life.step()
                } catch (e: Throwable) {
                    throw AssertionError("種 $seed の $step 番目: ${life.last}", e)
                }
            }
        }
    }

    private class Life(private val random: Random) {
        private val puppet = Puppet(
            self = Puppet.READY.copy(shopKey = ApiKey("shop-1234")),
            now = at("2026-12-21T20:00:00")
        )
        var last: Event = Event.Tick

        fun step() {
            puppet.now += when (random.nextInt(12)) {
                0 -> random.nextInt(1, 5).hours
                1, 2 -> random.nextInt(1, 200).seconds
                else -> random.nextInt(0, 2_000).milliseconds
            }
            last = event()
            val before = puppet.world
            puppet.feel(last)
            check(before, last, puppet.world)
        }

        private fun check(before: World, event: Event, after: World) {
            val posture = postureOf(after)

            // 知らせずに聞かない。閉じるべきときは耳も口も閉じる（Posture の中でも確かめている）
            if (after.sealed) assertTrue(posture.ear == Ear.Closed && posture.mouth == null)

            // 閉じた耳が開くのは、開けてよいことが棚に残った後だけ
            if (before.sealed && !after.sealed) assertTrue(event is Event.Shelved && event.ok)

            // 反射は、鳴らす・黙る・閉じるの向きにだけ曲げる。心が追いついても、黙ったものは話し直さない
            reflexOf(event)?.let { reflex ->
                val calm = postureOf(before)
                val bent = reflex(calm)
                assertTrue(bent.ear == calm.ear || bent.ear == Ear.Closed)
                assertTrue(bent.mouth == calm.mouth || bent.mouth == null)
                assertTrue(bent.sealed || !calm.sealed)
                if (event !is Event.Rang) assertTrue(calm.ringing.containsAll(bent.ringing))
                val hushed = calm.mouth?.id.takeIf { bent.mouth == null }
                assertTrue(hushed == null || posture.mouth?.id != hushed)
            }

            // 外のページを読んだ双子は、記憶も設定も変えられない
            if (event is Event.Thought && before.reply?.swayed == true) {
                assertEquals(before.self.memories, after.self.memories)
                assertEquals(before.self.twin, after.self.twin)
                assertEquals(before.self.timetable, after.self.timetable)
            }

            // 場所を見に行くのは、許されていて、返事のために頼まれたときだけ。操られた後は始めない
            val begun = posture.errands - postureOf(before).errands
            if (begun.isNotEmpty()) {
                assertTrue(event is Event.Thought && before.reply?.swayed == false)
                assertTrue(after.senses.place != PlaceAccess.NONE)
            }
            if (posture.errands.isNotEmpty()) assertTrue(after.reply?.ask == null)

            // 道具の印は、記録にも声にも出ない
            assertTrue(after.days.values.flatMap { it.lines }.none { "<invoke" in it.text })
            assertTrue(after.voice.saying.none { "invoke" in it.text.orEmpty() })

            // 時刻の来たタイマーは、黙って消えない
            before.self.timers.filter { it.dueAt <= after.at }.forEach { timer ->
                val stopped = (event is Event.Wished && event.wish is Wish.StopTimer) ||
                    event is Event.Thought
                val known = timer.id in after.rangAt || timer in after.missed
                assertTrue("消えたタイマー $timer", stopped || known)
            }
            assertEquals(after.rangAt.keys, posture.ringing)

            // 返事待ちの行は、待っている返事と一対一
            val lines = after.days.values.flatMap { it.lines }
            val pending = lines.filter { it.status == LineStatus.PENDING }.map { it.id }
            assertEquals(listOfNotNull(after.reply?.lineId), pending)
            assertEquals(lines.size, lines.map { it.id }.toSet().size)

            // 考えたり話したりしている間も、話しかければ届く
            val busy = after.voice.on && posture.mouth?.text != null
            if (busy && after.senses.micAllowed) assertTrue(posture.ear is Ear.Aside)

            // どこかで止まったままにならない。書きかけの文字がある間だけは、黙って待つ
            val waiting = (after.voice.on && !after.draft) || after.reply != null
            if (waiting) assertTrue(posture.wake != null)
            posture.wake?.let { assertTrue(it > after.at) }

            // 同じ時刻にもう一度見ても、形は変わらない
            assertEquals(posture, postureOf(live(after, Event.Tick, after.at)))

            // 棚に置いて読み直しても、同じ自分
            val page = posture.shelf[SELF_PAGE] ?: return
            assertEquals(after.self, readSelf(page.write()))
        }

        private fun event(): Event = with(puppet) {
            when (random.nextInt(15)) {
                14 -> Event.Returned(posture.errands.randomOrNull(random)?.id ?: 0, anyFinding())

                0 -> Event.Called(Door.entries.random(random))

                1, 2, 3 -> Event.Wished(anyWish())

                4, 5 -> Event.Heard(earSession(), anySound())

                6 -> Event.Said(posture.mouth?.id ?: 0, random.nextInt(8) != 0)

                7, 8, 9, 10 -> Event.Thought(
                    posture.thinking.randomOrNull(random)?.id ?: 0,
                    anyThought()
                )

                11 -> Event.Shelved(
                    SELF_PAGE,
                    posture.shelf[SELF_PAGE]?.rev ?: 0,
                    random.nextInt(5) != 0
                )

                12 -> if (random.nextBoolean()) {
                    anySense()
                } else {
                    Event.Began(posture.mouth?.id ?: 0)
                }

                else -> if (random.nextBoolean()) {
                    Event.Tick
                } else {
                    Event.Rang(world.self.timers.randomOrNull(random)?.id ?: 0)
                }
            }
        }

        private fun earSession() = when (val ear = puppet.posture.ear) {
            is Ear.Open -> ear.session
            is Ear.Lesson -> ear.session
            is Ear.Aside -> ear.session
            else -> 0
        }

        private fun anySense(): Event {
            val odd = random.nextInt(4) == 0
            return when (random.nextInt(5)) {
                4 -> Event.Sensed { it.copy(place = PlaceAccess.entries.random(random)) }
                0 -> Event.Sensed { it.copy(online = !odd) }
                1 -> Event.Sensed { it.copy(micAllowed = !odd) }
                2 -> Event.Sensed { it.copy(visible = odd, rooted = !odd) }
                else -> Event.Sensed { it.copy(exactAlarmAllowed = !odd) }
            }
        }

        private fun anyFinding(): Finding = listOf(
            Finding.Area("東京都渋谷区"),
            Finding.Shops(listOf(Shop("店", "住所", 120, PAGE.url)), random.nextBoolean()),
            Finding.Shops(emptyList(), rough = false),
            Finding.Lost(Loss.entries.random(random))
        ).random(random)

        private fun anySound(): Sound = listOf(
            Sound.Partial("えっと"),
            Sound.Utterance("話 ${random.nextInt(100)}"),
            Sound.Utterance("話 ${random.nextInt(100)}"),
            Sound.Silence,
            Sound.Overheard("ちょっと 待っ て"),
            Sound.Overheard("それ は"),
            Sound.Name,
            Sound.Sample("アス トラ"),
            Sound.Trouble(EarProblem.entries.random(random))
        ).random(random)

        private fun anyThought(): ThoughtPart = when (random.nextInt(11)) {
            8 -> ThoughtPart.Searching
            9 -> ThoughtPart.Found(listOf(PAGE).takeIf { random.nextInt(4) != 0 })
            10 -> if (random.nextBoolean()) LEAKED else ThoughtPart.Done(Tokens(), paused = true)
            0, 1, 2 -> ThoughtPart.Delta("うん。それは")
            3 -> ThoughtPart.Failed(Failure.entries.random(random))
            4, 5 -> ThoughtPart.Done(Tokens(input = 10, output = 10))
            else -> anyTool()
        }

        private fun anyTool(): ThoughtPart {
            val memories = puppet.world.self.memories.map { it.id }.shuffled(random).take(1)
            val lines = puppet.lines.map { it.id }.shuffled(random).take(2)
            val (name, input) = listOf(
                "start_quiet_mode" to """{"minutes":5}""",
                "start_timer" to """{"seconds":30}""",
                "stop_timer" to "{}",
                "remember" to
                    """{"category":"GOAL","title":"","text":"目標 ${random.nextInt(50)}"}""",
                "forget" to """{"memory_ids":$memories,"message_ids":$lines}""",
                "confirm_forget" to "{}",
                "end_conversation" to """{"sleep":false}""",
                "change_speech" to """{"politeness":"こわれた値"}""",
                "find_messages" to """{"words":["話"]}""",
                "fix_hearing" to
                    """{"fixes":[{"heard":"話","meant":"ハナシ","reading":"はなし"}]}""",
                "current_area" to "{}",
                "find_nearby" to """{"query":"コンビニ"}""",
                "release_quiet_mode" to "{}"
            ).random(random)
            return Puppet.call(name, input)
        }

        private fun anyWish(): Wish = listOf(
            Wish.OpenTalk,
            Wish.Send("文字 ${random.nextInt(100)}"),
            Wish.Retry,
            Wish.StopSpeaking,
            Wish.EndVoice,
            Wish.Draft(random.nextBoolean()),
            Wish.BeQuiet(null),
            Wish.BeQuiet(puppet.now + random.nextInt(1, 90).minutes),
            Wish.Release(random.nextBoolean(), random.nextBoolean()),
            Wish.Release(confirmed = true, thenTalk = true),
            Wish.StartTimer(random.nextInt(0, 600).seconds, null),
            Wish.StopTimer(null),
            Wish.SaveEntry(anyEntry()),
            Wish.DeleteEntry(puppet.world.self.timetable.entries.firstOrNull()?.id ?: 0),
            Wish.ConfirmForget(puppet.world.forgetting?.id ?: 0),
            Wish.DeleteDay(puppet.world.days.keys.minOrNull() ?: puppet.world.today()),
            Wish.LearnName,
            Wish.ListenForName(true),
            Wish.SaveShopKey(ApiKey("shop-5678")),
            Wish.ClearShopKey,
            Wish.AnswerPersonality(PersonalityAnswers(random.nextInt(3)))
        ).random(random)

        private fun anyEntry() = Entry(
            kind = EntryKind.entries.random(random),
            days = setOf(DayOfWeek.entries.random(random)),
            start = LocalTime.of(random.nextInt(24), 0),
            end = LocalTime.of(random.nextInt(24), 30)
        )
    }

    private companion object {
        const val SEEDS = 300
        const val STEPS = 400
        val PAGE = Source("記事", "https://example.jp/")
        val LEAKED = ThoughtPart.Delta("覚えたよ。<invoke name=\"remember\">\n覚えて。</invoke>")
    }
}
