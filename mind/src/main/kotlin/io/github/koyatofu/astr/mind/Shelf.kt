package io.github.koyatofu.astr.mind

import java.time.LocalDate
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** 自分を置くページの名前。 */
const val SELF_PAGE = "self"

private const val DAY_PREFIX = "talk-"

fun dayPage(date: LocalDate): String = "$DAY_PREFIX$date"

/**
 * 棚の目録。[revs] は、ページごとに何回書き換えたか。
 *
 * 目録から消えたページは、体が棚からも消す。「忘れて」と言われたものを、履歴に残さないため。
 */
data class ShelfBook(val revs: Map<String, Long> = emptyMap(), val last: Long = 0) {
    fun touched(key: String) = ShelfBook(revs + (key to last + 1), last + 1)

    fun dropped(key: String) = copy(revs = revs - key)

    fun pagesOf(world: World): Map<String, Page> = revs.mapNotNull { (key, rev) ->
        if (key == SELF_PAGE) {
            key to Page(rev) { JSON.encodeToString(Self.serializer(), world.self) }
        } else {
            val day = world.days[LocalDate.parse(key.removePrefix(DAY_PREFIX))]
            day?.let { key to Page(rev) { JSON.encodeToString(Day.serializer(), it) } }
        }
    }.toMap()
}

internal fun readSelf(text: String): Self? = read { JSON.decodeFromString(Self.serializer(), text) }

internal fun readDay(text: String): Day? = read { JSON.decodeFromString(Day.serializer(), text) }

private inline fun <T> read(parse: () -> T): T? = try {
    parse()
} catch (_: SerializationException) {
    null
} catch (_: IllegalArgumentException) {
    null
}

private val JSON = Json { ignoreUnknownKeys = true }
