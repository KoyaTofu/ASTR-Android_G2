package io.github.koyatofu.astr.body.place

import android.location.Location
import io.github.koyatofu.astr.mind.ApiKey
import io.github.koyatofu.astr.mind.Failure
import io.github.koyatofu.astr.mind.Finding
import io.github.koyatofu.astr.mind.Loss
import io.github.koyatofu.astr.mind.Shop
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/**
 * Google の Places API (New) の Text Search で、近くの店や施設を探す。
 *
 * 受け取る項目で料金が変わる。営業時間や評価を足すと、無料で使える回数が 5 分の 1 に減る。
 */
class Places(
    private val http: OkHttpClient,
    private val baseUrl: HttpUrl,
    private val badge: AppBadge
) {
    /** [here] の近くで、[query] に合うものを近い順に探す。 */
    suspend fun near(here: Location, query: String, key: ApiKey, rough: Boolean): Finding {
        val body = buildJsonObject {
            put("textQuery", query)
            put("languageCode", "ja")
            put("pageSize", MAX_SHOPS)
            put("rankPreference", "DISTANCE")
            putJsonObject("locationBias") {
                putJsonObject("circle") {
                    putJsonObject("center") {
                        put("latitude", here.latitude)
                        put("longitude", here.longitude)
                    }
                    put("radius", RADIUS_METERS)
                }
            }
        }
        return when (val reply = search(key, SHOP_FIELDS, body)) {
            is Reply.Found -> Finding.Shops(shopsOf(reply.body, here), rough)
            is Reply.Refused -> Finding.Lost(reply.loss())
            Reply.Offline -> Finding.Lost(Loss.UNREACHABLE)
        }
    }

    /** API キーが使えるかを確かめる。番号だけを受け取る探し方は、お金がかからない。使えれば null。 */
    suspend fun tryKey(key: ApiKey): Failure? {
        val body = buildJsonObject {
            put("textQuery", "東京駅")
            put("pageSize", 1)
        }
        return when (val reply = search(key, "places.id", body)) {
            is Reply.Found -> null

            is Reply.Refused ->
                if (reply.loss() == Loss.KEY_REJECTED) {
                    Failure.API_KEY_REJECTED
                } else {
                    Failure.UNAVAILABLE
                }

            Reply.Offline -> Failure.NO_NETWORK
        }
    }

    private sealed interface Reply {
        data class Found(val body: JsonObject) : Reply
        data class Refused(val status: Int, val body: String) : Reply {
            // 間違った API キーは、401 ではなく 400 で断られる
            fun loss() = when {
                status == 401 || status == 403 || "API_KEY_INVALID" in body -> Loss.KEY_REJECTED
                status == 429 -> Loss.LIMIT
                else -> Loss.UNREACHABLE
            }
        }

        data object Offline : Reply
    }

    private suspend fun search(key: ApiKey, fields: String, body: JsonObject): Reply {
        val request = try {
            Request.Builder()
                .url(baseUrl.resolve("v1/places:searchText")!!)
                .header("X-Goog-Api-Key", key.value)
                .header("X-Goog-FieldMask", fields)
                // API キーをこのアプリだけに絞っても使えるように、だれが呼んでいるかを添える
                .header("X-Android-Package", badge.packageName)
                .header("X-Android-Cert", badge.sha1)
                .post(body.toString().toRequestBody(JSON))
                .build()
        } catch (_: IllegalArgumentException) {
            // ヘッダーに使えない文字がある。例外の文に API キーが入るので、残さない
            return Reply.Refused(401, "")
        }
        val call = http.newCall(request)
        return suspendCancellableCoroutine { waiting ->
            waiting.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = waiting.resume(Reply.Offline)

                override fun onResponse(call: Call, response: Response) =
                    waiting.resume(read(response))
            })
        }
    }

    private fun read(response: Response): Reply = try {
        response.use {
            val text = it.body.string()
            val json = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
            when {
                !it.isSuccessful -> Reply.Refused(it.code, text)
                json == null -> Reply.Offline
                else -> Reply.Found(json)
            }
        }
    } catch (_: IOException) {
        Reply.Offline
    }

    private fun shopsOf(body: JsonObject, here: Location): List<Shop> =
        (body["places"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull {
            val name = (it["displayName"] as? JsonObject).text("text") ?: return@mapNotNull null
            val spot = it["location"] as? JsonObject
            val latitude = spot.number("latitude") ?: return@mapNotNull null
            val longitude = spot.number("longitude") ?: return@mapNotNull null
            val meters = FloatArray(1)
            Location.distanceBetween(
                here.latitude,
                here.longitude,
                latitude,
                longitude,
                meters
            )
            Shop(
                name,
                it.text("formattedAddress").orEmpty(),
                meters[0].roundToInt(),
                it.text("googleMapsUri")
            )
        }.sortedBy { it.meters }

    private fun JsonObject?.text(key: String) = (this?.get(key) as? JsonPrimitive)?.contentOrNull

    private fun JsonObject?.number(key: String) = (this?.get(key) as? JsonPrimitive)?.doubleOrNull

    private companion object {
        const val MAX_SHOPS = 5
        const val RADIUS_METERS = 3_000.0
        const val SHOP_FIELDS = "places.displayName,places.formattedAddress," +
            "places.location,places.googleMapsUri"
        val JSON = "application/json".toMediaType()
    }
}
