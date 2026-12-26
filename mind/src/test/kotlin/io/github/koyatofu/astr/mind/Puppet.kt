package io.github.koyatofu.astr.mind

import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant
import kotlin.time.toKotlinInstant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals

internal val TOKYO: ZoneId = ZoneId.of("Asia/Tokyo")

/** 2026-12-21 は月曜日。 */
internal fun at(text: String): Instant =
    LocalDateTime.parse(text).atZone(TOKYO).toInstant().toKotlinInstant()

/** 心だけを動かす操り人形。体の代わりに、テストが出来事を届ける。 */
internal class Puppet(
    self: Self = READY,
    var now: Instant = at("2026-12-21T12:00:00"),
    pages: Map<String, String> = emptyMap(),
    senses: Senses = SENSES
) {
    var world = World()
        private set
    val posture get() = postureOf(world)
    val lines get() = world.days.values.flatMap { it.lines }
    val ask get() = world.reply!!.ask!!

    init {
        val saved = ShelfBook().touched(SELF_PAGE).pagesOf(World(self = self))
        feel(Event.Born(TOKYO, senses, saved.getValue(SELF_PAGE).write()))
        feel(Event.Recalled(pages))
    }

    fun feel(event: Event) = apply { world = live(world, event, now) }

    fun wish(wish: Wish): Answer {
        feel(Event.Wished(wish))
        return world.answered!!.answer
    }

    /** 時を進める。途中で起こしてほしい時刻があれば、そのたびに起こす。 */
    fun wait(length: Duration) = apply {
        val end = now + length
        while (true) {
            val next = posture.wake?.takeIf { it <= end } ?: break
            now = next
            feel(Event.Tick)
        }
        now = end
        feel(Event.Tick)
    }

    fun think(vararg parts: ThoughtPart) = apply {
        val id = ask.id
        parts.forEach { feel(Event.Thought(id, it)) }
    }

    fun answer(text: String) = think(ThoughtPart.Delta(text), ThoughtPart.Done(Tokens()))

    fun use(tool: String, input: String = "{}") =
        think(call(tool, input), ThoughtPart.Done(Tokens()))

    /** 言うことを全部言い終える。言った言葉を返す。 */
    fun speakAll(): List<String?> = buildList {
        while (true) {
            val saying = posture.mouth ?: break
            add(saying.text)
            now += 1.milliseconds
            feel(Event.Said(saying.id, ok = true))
        }
    }

    fun hear(text: String) = feel(Event.Heard(open().session, Sound.Utterance(text)))

    /** 双子が考えたり話したりしている横で、話しかける。 */
    fun cutIn(words: String) =
        feel(Event.Heard((posture.ear as Ear.Aside).session, Sound.Overheard(words)))

    fun open() = posture.ear as Ear.Open

    fun shelve(ok: Boolean = true) = apply {
        val page = posture.shelf.getValue(SELF_PAGE)
        feel(Event.Shelved(SELF_PAGE, page.rev, ok))
    }

    fun assertRefused(wish: Wish, reason: String) = assertEquals(Answer.Refused(reason), wish(wish))

    companion object {
        val SENSES = Senses(
            online = true,
            micAllowed = true,
            exactAlarmAllowed = true,
            visible = true,
            hearing = Hearing.INSIDE,
            nameEar = true
        )
        private val DONE = Instant.fromEpochSeconds(1)
        val READY = Self(setup = Setup(DONE, DONE, DONE), apiKey = ApiKey("sk-test-1234"))

        fun call(tool: String, input: String) =
            ThoughtPart.ToolCall("call", tool, Json.parseToJsonElement(input).jsonObject)
    }
}
