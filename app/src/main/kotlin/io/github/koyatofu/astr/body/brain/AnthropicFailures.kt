package io.github.koyatofu.astr.body.brain

import io.github.koyatofu.astr.mind.Failure
import java.io.IOException
import java.io.InterruptedIOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Anthropic の応答を失敗の原因に分ける。 */
internal object AnthropicFailures {
    private const val SPEND_LIMIT_CODE = "enforced_spend_limit_reached"

    /** HTTP の状態コードと、本文の `error` から分ける。 */
    fun fromStatus(status: Int, body: String): Failure {
        val error = errorOf(body)
        val code = (error?.get("details") as? JsonObject).string("error_code")
        return when {
            status == 401 || status == 403 -> Failure.API_KEY_REJECTED
            status == 402 -> Failure.NO_CREDIT
            status == 429 && code == SPEND_LIMIT_CODE -> Failure.SPEND_LIMIT
            status == 429 || status == 529 || status >= 500 -> Failure.UNAVAILABLE
            status == 400 && error.string("message").orEmpty().aboutSearch() -> Failure.NO_SEARCH
            else -> Failure.BROKEN_RESPONSE
        }
    }

    // 組織の設定で止められていると、道具を渡しただけで、頼み全体が断られる
    private fun String.aboutSearch() = replace('_', ' ').contains("web search", ignoreCase = true)

    /** ストリームの途中で届いた `error` イベントから分ける。 */
    fun fromStreamError(data: JsonObject): Failure {
        val type = (data["error"] as? JsonObject).string("type")
        return when (type) {
            "overloaded_error", "api_error", "rate_limit_error" -> Failure.UNAVAILABLE
            else -> Failure.BROKEN_RESPONSE
        }
    }

    /** 通信の失敗から分ける。時間切れは締め切り、それ以外はネットにつながらないとみなす。 */
    fun fromIo(e: IOException): Failure =
        if (e is InterruptedIOException) Failure.DEADLINE else Failure.NO_NETWORK

    private fun errorOf(body: String): JsonObject? = runCatching {
        Json.parseToJsonElement(body) as? JsonObject
    }.getOrNull()?.get("error") as? JsonObject

    private fun JsonObject?.string(key: String) =
        (this?.get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content
}
