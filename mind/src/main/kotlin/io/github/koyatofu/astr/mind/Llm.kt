package io.github.koyatofu.astr.mind

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** 頭脳への 1 回の頼みごと。どの AI の API にも寄せない形で持つ。 */
data class LlmRequest(
    val model: String,
    val system: List<PromptBlock>,
    val messages: List<LlmMessage>,
    val maxTokens: Int,
    val tools: List<LlmTool> = emptyList(),
    /** 答える前に、インターネットで調べてよい回数。0 なら調べない。 */
    val searches: Int = 0
)

/** 指示の一部。[cached] なら、この塊の終わりにキャッシュの印を付ける。 */
data class PromptBlock(val text: String, val cached: Boolean = false)

/** 頭脳に送る会話の 1 件。 */
data class LlmMessage(
    val role: Role,
    val text: String,
    val cached: Boolean = false,
    val toolCalls: List<ThoughtPart.ToolCall> = emptyList(),
    val toolResults: List<ToolResult> = emptyList(),
    /** 頭脳が返した形そのまま。あれば [text] と [toolCalls] の代わりに送る。心は中を読まない。 */
    val raw: JsonArray? = null
) {
    enum class Role { USER, ASSISTANT }
}

/** 頭脳が使える道具。[inputSchema] は JSON Schema。 */
data class LlmTool(val name: String, val description: String, val inputSchema: JsonObject)

/** 道具の結果。[callId] は [ThoughtPart.ToolCall.id]。 */
data class ToolResult(val callId: String, val text: String)
