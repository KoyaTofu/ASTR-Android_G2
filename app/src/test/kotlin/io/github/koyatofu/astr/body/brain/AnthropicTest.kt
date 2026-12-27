package io.github.koyatofu.astr.body.brain

import io.github.koyatofu.astr.mind.ApiKey
import io.github.koyatofu.astr.mind.Failure
import io.github.koyatofu.astr.mind.LlmMessage
import io.github.koyatofu.astr.mind.LlmRequest
import io.github.koyatofu.astr.mind.PromptBlock
import io.github.koyatofu.astr.mind.Source
import io.github.koyatofu.astr.mind.ThoughtPart
import io.github.koyatofu.astr.mind.Tokens
import io.github.koyatofu.astr.mind.ToolResult
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class AnthropicTest {
    private val server = MockWebServer()
    private val http = OkHttpClient()
    private lateinit var client: Anthropic
    private val apiKey = ApiKey("sk-ant-test-SECRET")
    private val request = LlmRequest(
        model = "claude-haiku-5-5",
        system = listOf(
            PromptBlock("指示", cached = true),
            PromptBlock("要約", cached = true),
            PromptBlock("今日の日付")
        ),
        messages = listOf(
            LlmMessage(LlmMessage.Role.USER, "前の発言"),
            LlmMessage(LlmMessage.Role.USER, "こんにちは", cached = true)
        ),
        maxTokens = 1_024
    )

    @Before
    fun setUp() {
        server.start()
        client = Anthropic(http, server.url("/"))
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun sse(vararg events: String) = MockResponse.Builder()
        .code(200)
        .addHeader("content-type", "text/event-stream")
        .body(events.joinToString("") { "event: x\ndata: $it\n\n" })
        .build()

    private fun error(code: Int, type: String, errorCode: String? = null) = MockResponse.Builder()
        .code(code)
        .body(
            """{"type":"error","error":{"type":"$type","message":"m"""" +
                (errorCode?.let { ""","details":{"error_code":"$it"}""" } ?: "") + "}}"
        )
        .build()

    private suspend fun failureOf(response: MockResponse): Failure {
        server.enqueue(response)
        val last = client.stream(apiKey, request).toList().last()
        return (last as ThoughtPart.Failed).failure
    }

    // region 返事の受け取り

    /** 返事の文字を届いた順に渡し、最後に使用量つきで完了を返すこと。 */
    @Test
    fun stream_success_emitsTextThenCompletedWithUsage() = runTest {
        server.enqueue(
            sse(
                """{"type":"message_start","message":{"usage":{"input_tokens":10,""" +
                    """"cache_creation_input_tokens":5,"cache_read_input_tokens":200}}}""",
                """{"type":"content_block_start","index":0,"content_block":{"type":"text"}}""",
                """{"type":"content_block_delta","delta":{"type":"text_delta","text":"やあ。"}}""",
                """{"type":"content_block_delta","delta":{"type":"text_delta","text":"元気？"}}""",
                """{"type":"content_block_stop","index":0}""",
                """{"type":"message_delta","delta":{"stop_reason":"end_turn"},"usage":{"output_tokens":7}}""",
                """{"type":"message_stop"}"""
            )
        )

        val events = client.stream(apiKey, request).toList()

        assertEquals(
            listOf(
                ThoughtPart.Delta("やあ。"),
                ThoughtPart.Delta("元気？"),
                ThoughtPart.Done(Tokens(10, 7, 5, 200))
            ),
            events
        )
    }

    /** 道具の呼び出しを、分けて届いた入力をつなげて渡すこと。 */
    @Test
    fun stream_toolUse_emitsToolCallWithJoinedInput() = runTest {
        server.enqueue(
            sse(
                """{"type":"content_block_start","content_block":{"type":"tool_use","id":"toolu_1","name":"end_conversation"}}""",
                """{"type":"content_block_delta","delta":{"type":"input_json_delta","partial_json":"{\"sleep\":"}}""",
                """{"type":"content_block_delta","delta":{"type":"input_json_delta","partial_json":"true}"}}""",
                """{"type":"content_block_stop"}""",
                """{"type":"message_stop"}"""
            )
        )

        val call = client.stream(apiKey, request).toList().first() as ThoughtPart.ToolCall

        assertEquals("toolu_1", call.id)
        assertEquals("end_conversation", call.name)
        assertEquals("true", call.input["sleep"]?.jsonPrimitive?.content)
    }

    /** 道具の呼び出しと結果が、同じ番号で対になって送られること。 */
    @Test
    fun stream_toolResult_isSentWithSameId() = runTest {
        server.enqueue(sse("""{"type":"message_stop"}"""))
        val call = ThoughtPart.ToolCall("toolu_1", "end_conversation", JsonObject(emptyMap()))

        client.stream(
            apiKey,
            request.copy(
                messages = listOf(
                    LlmMessage(LlmMessage.Role.USER, "またね"),
                    LlmMessage(LlmMessage.Role.ASSISTANT, "", toolCalls = listOf(call)),
                    LlmMessage(
                        LlmMessage.Role.USER,
                        "",
                        toolResults = listOf(ToolResult("toolu_1", "終えた"))
                    )
                )
            )
        ).toList()

        val messages = Json.parseToJsonElement(server.takeRequest().body!!.utf8())
            .jsonObject["messages"]!!.jsonArray
        assertEquals(
            Json.parseToJsonElement(
                """[{"type":"tool_use","id":"toolu_1","name":"end_conversation","input":{}}]"""
            ),
            messages[1].jsonObject["content"]
        )
        assertEquals(
            Json.parseToJsonElement(
                """[{"type":"tool_result","tool_use_id":"toolu_1","content":"終えた"}]"""
            ),
            messages[2].jsonObject["content"]
        )
    }

    /** 調べた回を、開始、結果、出典に分けて渡し、続きのために届いた形も返すこと。 */
    @Test
    fun stream_webSearch_emitsSourcesAndReturnsBlocksAsIs() = runTest {
        val result = """{"type":"web_search_tool_result","tool_use_id":"srvtoolu_1","content":[""" +
            """{"type":"web_search_result","url":"https://a.example/1","title":"記事",""" +
            """"encrypted_content":"ENC","page_age":null},""" +
            """{"type":"web_search_result","url":"javascript:alert(1)","title":"罠"}]}"""
        val citation = """{"type":"web_search_result_location","url":"https://a.example/1",""" +
            """"title":"記事","encrypted_index":"IDX","cited_text":"橋"}"""
        server.enqueue(
            sse(
                """{"type":"message_start","message":{"usage":{"input_tokens":10}}}""",
                """{"type":"content_block_start","content_block":{"type":"text","text":""}}""",
                """{"type":"content_block_stop"}""",
                """{"type":"content_block_start","content_block":{"type":"server_tool_use","id":"srvtoolu_1","name":"web_search","input":{}}}""",
                """{"type":"content_block_delta","delta":{"type":"input_json_delta","partial_json":"{\"query\":\"橋\"}"}}""",
                """{"type":"content_block_stop"}""",
                """{"type":"content_block_start","content_block":$result}""",
                """{"type":"content_block_stop"}""",
                """{"type":"content_block_start","content_block":{"type":"text","text":""}}""",
                """{"type":"content_block_delta","delta":{"type":"citations_delta","citation":$citation}}""",
                """{"type":"content_block_delta","delta":{"type":"text_delta","text":"開通。"}}""",
                """{"type":"content_block_stop"}""",
                """{"type":"message_delta","delta":{"stop_reason":"pause_turn"},"usage":{"input_tokens":900,"output_tokens":7}}""",
                """{"type":"message_stop"}"""
            )
        )

        val events = client.stream(apiKey, request.copy(searches = 3)).toList()

        val page = Source("記事", "https://a.example/1")
        val raw = Json.parseToJsonElement(
            """[{"type":"server_tool_use","id":"srvtoolu_1","name":"web_search",""" +
                """"input":{"query":"橋"}},""" +
                """$result,{"type":"text","text":"開通。","citations":[$citation]}]"""
        ).jsonArray
        assertEquals(
            listOf(
                ThoughtPart.Searching,
                ThoughtPart.Found(listOf(page)),
                ThoughtPart.Cited(page),
                ThoughtPart.Delta("開通。"),
                ThoughtPart.Done(Tokens(input = 900, output = 7), raw, paused = true)
            ),
            events
        )
        val tools = Json.parseToJsonElement(server.takeRequest().body!!.utf8())
            .jsonObject["tools"]!!.jsonArray
        assertEquals("web_search", tools.last().jsonObject["name"]!!.jsonPrimitive.content)

        // 続きを頼むときは、そのまま返す
        server.enqueue(sse("""{"type":"message_stop"}"""))
        val more = LlmMessage(LlmMessage.Role.ASSISTANT, "開通。", raw = raw)
        client.stream(apiKey, request.copy(messages = request.messages + more)).toList()
        val sent = Json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
        assertEquals(raw, sent["messages"]!!.jsonArray.last().jsonObject["content"])
    }

    /** 調べられなかったことと、組織の設定で止められていることを、見分けること。 */
    @Test
    fun stream_webSearchTrouble_isTold() = runTest {
        server.enqueue(
            sse(
                """{"type":"content_block_start","content_block":{"type":"web_search_tool_result","tool_use_id":"s","content":{"type":"web_search_tool_result_error","error_code":"unavailable"}}}""",
                """{"type":"content_block_stop"}""",
                """{"type":"message_stop"}"""
            )
        )
        assertEquals(
            ThoughtPart.Found(null),
            client.stream(apiKey, request).toList().first()
        )
        val off = MockResponse.Builder().code(400).body(
            """{"type":"error","error":{"type":"invalid_request_error",""" +
                """"message":"Web search is not enabled for this organization"}}"""
        ).build()
        assertEquals(Failure.NO_SEARCH, failureOf(off))
        assertEquals(Failure.BROKEN_RESPONSE, failureOf(error(400, "invalid_request_error")))
    }

    /** 送る中身に、キャッシュの印、拡張思考の停止、API キーのヘッダーが入ること。 */
    @Test
    fun stream_request_hasCacheMarksThinkingOffAndKeyHeader() = runTest {
        server.enqueue(sse("""{"type":"message_stop"}"""))

        client.stream(apiKey, request).toList()

        val recorded = server.takeRequest()
        val body = Json.parseToJsonElement(recorded.body!!.utf8()).jsonObject
        val system = body["system"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf(true, true, false), system.map { it["cache_control"] is JsonObject })
        val messages = body["messages"]!!.jsonArray.map {
            it.jsonObject["content"]!!.jsonArray.single().jsonObject
        }
        assertEquals(listOf(false, true), messages.map { it["cache_control"] is JsonObject })
        assertEquals("disabled", body["thinking"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals(apiKey.value, recorded.headers["x-api-key"])
    }

    // endregion

    // region 失敗の分け方

    /** API キー、残高、月の上限の失敗を、それぞれの原因に分けること。 */
    @Test
    fun stream_clearCauses_areClassified() = runTest {
        assertEquals(
            Failure.API_KEY_REJECTED,
            failureOf(error(401, "authentication_error"))
        )
        assertEquals(Failure.API_KEY_REJECTED, failureOf(error(403, "permission_error")))
        assertEquals(Failure.NO_CREDIT, failureOf(error(402, "billing_error")))
        assertEquals(
            Failure.SPEND_LIMIT,
            failureOf(error(429, "rate_limit_error", "enforced_spend_limit_reached"))
        )
    }

    /** 混雑、不具合、壊れた応答、つながらないときも、例外を投げず原因つきで失敗を返すこと。 */
    @Test
    fun stream_otherFailures_returnFailedWithoutThrowing() = runTest {
        assertEquals(Failure.UNAVAILABLE, failureOf(error(429, "rate_limit_error")))
        assertEquals(Failure.UNAVAILABLE, failureOf(error(529, "overloaded_error")))
        assertEquals(Failure.UNAVAILABLE, failureOf(error(500, "api_error")))
        assertEquals(
            Failure.UNAVAILABLE,
            failureOf(sse("""{"type":"error","error":{"type":"overloaded_error"}}"""))
        )
        assertEquals(Failure.BROKEN_RESPONSE, failureOf(sse("{not json")))
        assertEquals(
            Failure.BROKEN_RESPONSE,
            failureOf(sse("""{"type":"message_start","message":null}""", "[1]"))
        )
        assertEquals(
            Failure.BROKEN_RESPONSE,
            failureOf(sse("""{"type":"content_block_stop"}"""))
        )
        server.close()
        val offline = client.stream(apiKey, request).toList().single() as ThoughtPart.Failed
        assertEquals(Failure.NO_NETWORK, offline.failure)
    }

    // endregion

    /** 先につないでおくと、次の返事は同じつながりを使う。API キーは送らない。 */
    @Test
    fun warmUp_connectionIsReused_withoutKey() = runTest {
        server.enqueue(MockResponse.Builder().code(404).build())
        server.enqueue(sse("""{"type":"message_stop"}"""))

        client.warmUp()
        val first = server.takeRequest()
        // つながりが片付いて、使い回せるようになるのを待つ
        while (http.connectionPool.idleConnectionCount() == 0) Thread.sleep(5)
        client.stream(apiKey, request).toList()

        assertEquals(null, first.headers["x-api-key"])
        assertEquals(first.connectionIndex, server.takeRequest().connectionIndex)
    }

    // region API キー

    /** API キーの確認が、Models API の応答で使えるかどうかを返すこと。 */
    @Test
    fun checkApiKey_returnsValidOrCause() = runTest {
        server.enqueue(
            MockResponse.Builder().code(200).body("""{"id":"claude-haiku-5-5"}""").build()
        )
        server.enqueue(error(401, "authentication_error"))

        val valid = client.tryKey(apiKey, "claude-haiku-5-5")
        val invalid = client.tryKey(apiKey, "claude-haiku-5-5")

        assertNull(valid)
        assertEquals(Failure.API_KEY_REJECTED, invalid)
        assertEquals("/v1/models/claude-haiku-5-5", server.takeRequest().url.encodedPath)
    }

    /** モデル名にパスの区切りが混ざっても、Models API のほかの場所を指さないこと。 */
    @Test
    fun checkApiKey_modelWithSlash_isOneEncodedSegment() = runTest {
        server.enqueue(MockResponse.Builder().code(200).body("{}").build())

        client.tryKey(apiKey, "../files")

        assertEquals("/v1/models/..%2Ffiles", server.takeRequest().url.encodedPath)
    }

    /** 文字にした API キーに、中身が出てこないこと。 */
    @Test
    fun keyText_doesNotContainKey() = assertFalse(apiKey.toString().contains(apiKey.value))

    /** ヘッダーに使えない文字（改行）を含む API キーでも、例外を投げず、失敗の文に API キーが出ないこと。 */
    @Test
    fun badKeyCharacters_returnFailureWithoutKey() = runTest {
        val pasted = ApiKey("sk-ant-test-SECRET\n")

        val streamed = client.stream(pasted, request).toList().single() as ThoughtPart.Failed
        val checked = client.tryKey(pasted, "claude-haiku-5-5")

        assertEquals(Failure.API_KEY_REJECTED, streamed.failure)
        assertEquals(Failure.API_KEY_REJECTED, checked)
    }

    // endregion
}
