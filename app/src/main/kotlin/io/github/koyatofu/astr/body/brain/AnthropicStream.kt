package io.github.koyatofu.astr.body.brain

import io.github.koyatofu.astr.mind.Failure
import io.github.koyatofu.astr.mind.Source
import io.github.koyatofu.astr.mind.ThoughtPart
import io.github.koyatofu.astr.mind.Tokens
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull

private const val TITLE_LENGTH = 80

/**
 * ストリームのイベントを順に読み、文字、道具の呼び出し、調べたページ、使用量を集める。
 *
 * 調べた回は、続きを頼むときに、届いた形のまま返す決まりがある。そのために、塊を組み立て直しておく。
 */
internal class AnthropicStream(private val emit: (ThoughtPart) -> Unit) {
    private var tokens = Tokens()
    private var paused = false
    private var searched = false
    private val blocks = mutableListOf<JsonObject>()

    /** 今届いている塊。 */
    private var block = JsonObject(emptyMap())
    private val text = StringBuilder()
    private val input = StringBuilder()
    private val citations = mutableListOf<JsonElement>()

    /** 最後のもの（完了か失敗）なら返す。続くなら null。 */
    fun read(event: JsonObject): ThoughtPart? {
        when (event.string("type")) {
            "message_start" -> count(event.child("message")?.child("usage"))

            "content_block_start" -> start(event.child("content_block") ?: JsonObject(emptyMap()))

            "content_block_delta" -> event.child("delta")?.let(::add)

            "content_block_stop" ->
                if (!stop()) return ThoughtPart.Failed(Failure.BROKEN_RESPONSE)

            "message_delta" -> {
                paused = event.child("delta")?.string("stop_reason") == "pause_turn"
                count(event.child("usage"))
            }

            "message_stop" ->
                return ThoughtPart.Done(tokens, JsonArray(blocks).takeIf { searched }, paused)

            "error" -> return ThoughtPart.Failed(AnthropicFailures.fromStreamError(event))
        }
        return null
    }

    /** 使用量は、いつもそこまでの合計で届く。調べると、読んだページの分だけ、途中で増える。 */
    private fun count(usage: JsonObject?) {
        tokens = Tokens(
            input = usage.long("input_tokens") ?: tokens.input,
            output = usage.long("output_tokens") ?: tokens.output,
            cacheWrite = usage.long("cache_creation_input_tokens") ?: tokens.cacheWrite,
            cacheRead = usage.long("cache_read_input_tokens") ?: tokens.cacheRead
        )
    }

    private fun start(started: JsonObject) {
        block = started
        text.clear()
        input.clear()
        citations.clear()
        if (started.string("type") == "web_search_tool_result") {
            searched = true
            // 調べられなかったときは、一覧の代わりに、原因が 1 つ入っている
            val results = started["content"] as? JsonArray
            emit(ThoughtPart.Found(results?.mapNotNull { (it as? JsonObject)?.toSource() }))
        }
    }

    private fun add(delta: JsonObject) {
        when (delta.string("type")) {
            "text_delta" -> {
                val more = delta.string("text").orEmpty()
                text.append(more)
                emit(ThoughtPart.Delta(more))
            }

            "input_json_delta" -> input.append(delta.string("partial_json").orEmpty())

            "citations_delta" -> delta.child("citation")?.let { citation ->
                citations += citation
                citation.toSource()?.let { emit(ThoughtPart.Cited(it)) }
            }
        }
    }

    /** 塊が届き終わった。読めない形なら false。 */
    private fun stop(): Boolean {
        when (block.string("type")) {
            "text" -> {
                // 空の文字は、送り返すと断られる
                if (text.isBlank()) return true
                val cited = JsonArray(citations.toList()).takeIf { it.isNotEmpty() }
                blocks += JsonObject(
                    block - "citations" + listOfNotNull(
                        "text" to JsonPrimitive(text.toString()),
                        cited?.let { "citations" to it }
                    )
                )
            }

            "tool_use", "server_tool_use" -> {
                val given = runCatching {
                    Json.parseToJsonElement(input.ifEmpty { "{}" }.toString()).jsonObject
                }.getOrNull() ?: return false
                blocks += JsonObject(block + ("input" to given))
                val name = block.string("name").orEmpty()
                if (block.string("type") == "tool_use") {
                    emit(ThoughtPart.ToolCall(block.string("id").orEmpty(), name, given))
                } else {
                    searched = true
                    emit(ThoughtPart.Searching)
                }
            }

            else -> blocks += block
        }
        return true
    }

    /** ブラウザで開ける、ふつうのページだけを出典にする。 */
    private fun JsonObject.toSource(): Source? {
        val url = string("url")?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
            ?: return null
        val title = string("title")?.trim()?.ifEmpty { null } ?: url
        return Source(title.take(TITLE_LENGTH), url)
    }

    private fun JsonObject.child(key: String) = get(key) as? JsonObject

    private fun JsonObject.string(key: String) = (get(key) as? JsonPrimitive)
        ?.takeIf { it.isString }?.content

    private fun JsonObject?.long(key: String) = (this?.get(key) as? JsonPrimitive)?.longOrNull
}
