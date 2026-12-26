package io.github.koyatofu.astr.body.brain

import io.github.koyatofu.astr.mind.ApiKey
import io.github.koyatofu.astr.mind.Failure
import io.github.koyatofu.astr.mind.LlmMessage
import io.github.koyatofu.astr.mind.LlmRequest
import io.github.koyatofu.astr.mind.MODEL
import io.github.koyatofu.astr.mind.ThoughtPart
import java.io.IOException
import kotlin.coroutines.resume
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/** Anthropic の Messages API を HTTP で直接呼ぶ。 */
class Anthropic(private val http: OkHttpClient, private val baseUrl: HttpUrl) {

    /**
     * 先につないでおく。最初の返事が、つなぐ時間の分だけ速くなる。
     *
     * 何も書かない問い合わせで、API キーも送らない。答えは見ない。
     */
    fun warmUp() = http.newCall(Request.Builder().url(baseUrl).head().build())
        .enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = Unit

            override fun onResponse(call: Call, response: Response) = response.close()
        })

    fun stream(apiKey: ApiKey, request: LlmRequest): Flow<ThoughtPart> = callbackFlow {
        val call = newCall(apiKey) {
            url(baseUrl.resolve("v1/messages")!!)
                .post(requestJson(request).toString().toRequestBody(JSON))
        }
        if (call == null) {
            send(ThoughtPart.Failed(BAD_KEY))
            close()
            awaitClose()
            return@callbackFlow
        }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!call.isCanceled()) {
                    trySendBlocking(
                        ThoughtPart.Failed(AnthropicFailures.fromIo(e))
                    )
                }
                close()
            }

            override fun onResponse(call: Call, response: Response) {
                val last = try {
                    response.use { readResponse(it) { event -> trySendBlocking(event) } }
                } catch (e: IOException) {
                    ThoughtPart.Failed(AnthropicFailures.fromIo(e))
                } catch (e: RuntimeException) {
                    ThoughtPart.Failed(Failure.BROKEN_RESPONSE)
                }
                if (!call.isCanceled()) trySendBlocking(last)
                close()
            }
        })
        awaitClose { call.cancel() }
    }

    /** API キーが使えるかを、費用のかからない問い合わせで確かめる。使えれば null。 */
    suspend fun tryKey(apiKey: ApiKey, model: String = MODEL): Failure? {
        // モデル名は、パスの区切りなどが混ざってもほかの場所を指さないよう、1 つの区切りとして入れる
        val url = baseUrl.newBuilder().addPathSegments("v1/models").addPathSegment(model).build()
        val call = newCall(apiKey) { url(url) } ?: return BAD_KEY
        return suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) =
                    cont.resume(AnthropicFailures.fromIo(e))

                override fun onResponse(call: Call, response: Response) {
                    val failure = try {
                        response.use {
                            if (it.isSuccessful) {
                                null
                            } else {
                                AnthropicFailures.fromStatus(it.code, it.body.string())
                            }
                        }
                    } catch (e: IOException) {
                        AnthropicFailures.fromIo(e)
                    }
                    cont.resume(failure)
                }
            })
        }
    }

    /** 応答を読み、途中のものは [emit] に渡し、最後のもの（完了か失敗）を返す。 */
    private fun readResponse(response: Response, emit: (ThoughtPart) -> Unit): ThoughtPart {
        if (!response.isSuccessful) {
            return ThoughtPart.Failed(
                AnthropicFailures.fromStatus(response.code, response.body.string())
            )
        }
        val reader = AnthropicStream(emit)
        val source = response.body.source()
        val data = StringBuilder()
        while (true) {
            val line = source.readUtf8Line() ?: break
            when {
                line.startsWith("data:") -> data.append(line.removePrefix("data:").trim())

                line.isEmpty() && data.isNotEmpty() -> {
                    val event = runCatching { Json.parseToJsonElement(data.toString()).jsonObject }
                        .getOrNull() ?: return ThoughtPart.Failed(Failure.BROKEN_RESPONSE)
                    data.clear()
                    reader.read(event)?.let { return it }
                }
            }
        }
        return ThoughtPart.Failed(Failure.BROKEN_RESPONSE)
    }

    /**
     * API キーのヘッダーを付けて呼び出しを作る。
     * 貼り付けた API キーにヘッダーに使えない文字（改行など）があると、OkHttp は API キーを
     * 含む文で例外を投げる。その例外は捨て、null を返す。
     */
    private fun newCall(apiKey: ApiKey, configure: Request.Builder.() -> Request.Builder): Call? =
        try {
            http.newCall(
                Request.Builder()
                    .header("x-api-key", apiKey.value)
                    .header("anthropic-version", API_VERSION)
                    .configure()
                    .build()
            )
        } catch (_: IllegalArgumentException) {
            null
        }

    /** 指示、会話、道具を Messages API の形にする。拡張思考は切り、返事の速さを優先する。 */
    private fun requestJson(request: LlmRequest): JsonObject = buildJsonObject {
        put("model", request.model)
        put("max_tokens", request.maxTokens)
        put("stream", true)
        put("thinking", buildJsonObject { put("type", "disabled") })
        put(
            "system",
            buildJsonArray {
                request.system.forEach { block ->
                    add(
                        buildJsonObject {
                            put("type", "text")
                            put("text", block.text)
                            if (block.cached) {
                                put("cache_control", EPHEMERAL)
                            }
                        }
                    )
                }
            }
        )
        put(
            "messages",
            buildJsonArray {
                request.messages.forEach { message ->
                    add(
                        buildJsonObject {
                            put("role", message.role.name.lowercase())
                            put(
                                "content",
                                contentJson(message)
                            )
                        }
                    )
                }
            }
        )
        if (request.tools.isNotEmpty() || request.searches > 0) {
            put(
                "tools",
                buildJsonArray {
                    request.tools.forEach { tool ->
                        add(
                            buildJsonObject {
                                put("name", tool.name)
                                put("description", tool.description)
                                put("input_schema", tool.inputSchema)
                            }
                        )
                    }
                    if (request.searches > 0) add(searchTool(request.searches))
                }
            )
        }
    }

    /** Anthropic の側で動く検索。どこから聞いているかは送らない。 */
    private fun searchTool(limit: Int) = buildJsonObject {
        put("type", "web_search_20250305")
        put("name", "web_search")
        put("max_uses", limit)
    }

    /** 会話の 1 件の中身。道具の結果は、文字より先に置く決まり。 */
    private fun contentJson(message: LlmMessage) = message.raw ?: buildJsonArray {
        message.toolResults.forEach { result ->
            add(
                buildJsonObject {
                    put("type", "tool_result")
                    put("tool_use_id", result.callId)
                    put("content", result.text)
                }
            )
        }
        if (message.text.isNotBlank()) {
            add(
                buildJsonObject {
                    put("type", "text")
                    put("text", message.text)
                    if (message.cached) put("cache_control", EPHEMERAL)
                }
            )
        }
        message.toolCalls.forEach { call ->
            add(
                buildJsonObject {
                    put("type", "tool_use")
                    put("id", call.id)
                    put("name", call.name)
                    put("input", call.input)
                }
            )
        }
    }

    private companion object {
        const val API_VERSION = "2026-10-21"
        val EPHEMERAL = buildJsonObject { put("type", "ephemeral") }
        val BAD_KEY = Failure.API_KEY_REJECTED
        val JSON = "application/json".toMediaType()
    }
}
