package io.github.koyatofu.astr.body.place

import android.location.Location
import io.github.koyatofu.astr.mind.ApiKey
import io.github.koyatofu.astr.mind.Failure
import io.github.koyatofu.astr.mind.Finding
import io.github.koyatofu.astr.mind.Loss
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** お店を探す相手とのやりとり。 */
@RunWith(RobolectricTestRunner::class)
class PlacesTest {
    private val server = MockWebServer()
    private val key = ApiKey("shop-SECRET")
    private val here = Location("test").apply {
        latitude = 35.6600
        longitude = 139.7000
    }
    private lateinit var places: Places

    @Before
    fun setUp() {
        server.start()
        places = Places(OkHttpClient(), server.url("/"), AppBadge("app.example", "AB12"))
    }

    @After
    fun tearDown() = server.close()

    private fun place(name: String, latitude: Double) =
        """{"displayName":{"text":"$name"},"formattedAddress":"渋谷区",""" +
            """"location":{"latitude":$latitude,"longitude":139.7000},""" +
            """"googleMapsUri":"https://maps.google.com/?cid=1"}"""

    private suspend fun lossOf(code: Int, body: String): Loss {
        server.enqueue(MockResponse(code = code, body = body))
        return (places.near(here, "コンビニ", key, rough = false) as Finding.Lost).cause
    }

    @Test
    fun `近い順に_まっすぐの距離を付けて返す`() = runTest {
        val body = """{"places":[${place("遠い店", 35.6700)},${place("近い店", 35.6610)}]}"""
        server.enqueue(MockResponse(body = body))
        val found = places.near(here, "コンビニ", key, rough = true) as Finding.Shops
        assertTrue(found.rough)
        assertEquals(listOf("近い店", "遠い店"), found.shops.map { it.name })
        assertTrue(found.shops.first().meters in 105..117)

        val asked = server.takeRequest()
        assertEquals("/v1/places:searchText", asked.url.encodedPath)
        assertEquals("shop-SECRET", asked.headers["X-Goog-Api-Key"])
        assertEquals("app.example", asked.headers["X-Android-Package"])
        assertEquals("AB12", asked.headers["X-Android-Cert"])
        val sent = Json.parseToJsonElement(asked.body!!.utf8()).jsonObject
        assertEquals("コンビニ", sent["textQuery"]!!.jsonPrimitive.content)
        assertEquals("DISTANCE", sent["rankPreference"]!!.jsonPrimitive.content)
    }

    // 1 つでも足すと、無料で使える回数が減る
    @Test
    fun `料金の高い項目は_頼まない`() = runTest {
        server.enqueue(MockResponse(body = "{}"))
        assertEquals(
            Finding.Shops(emptyList(), rough = false),
            places.near(here, "コンビニ", key, rough = false)
        )
        val fields = server.takeRequest().headers["X-Goog-FieldMask"]!!.split(',').toSet()
        val cheap = setOf("displayName", "formattedAddress", "location", "googleMapsUri")
        assertEquals(cheap.map { "places.$it" }.toSet(), fields)
    }

    @Test
    fun `断られた理由を見分ける`() = runTest {
        val invalid = """{"error":{"code":400,"details":[{"reason":"API_KEY_INVALID"}]}}"""
        assertEquals(Loss.KEY_REJECTED, lossOf(400, invalid))
        assertEquals(Loss.KEY_REJECTED, lossOf(403, "{}"))
        assertEquals(Loss.LIMIT, lossOf(429, "{}"))
        assertEquals(Loss.UNREACHABLE, lossOf(500, "oops"))
        assertEquals(Loss.UNREACHABLE, lossOf(200, "これは JSON ではない"))
    }

    @Test
    fun `鍵を確かめるときは_番号だけを頼む`() = runTest {
        server.enqueue(MockResponse(body = "{}"))
        assertNull(places.tryKey(key))
        assertEquals("places.id", server.takeRequest().headers["X-Goog-FieldMask"])
        server.enqueue(MockResponse(code = 403, body = "{}"))
        assertEquals(Failure.API_KEY_REJECTED, places.tryKey(key))
        server.close()
        assertEquals(Failure.NO_NETWORK, places.tryKey(key))
    }

    @Test
    fun `送れない文字の入った鍵は_断られたことにする`() = runTest {
        assertEquals(Failure.API_KEY_REJECTED, places.tryKey(ApiKey("鍵")))
        assertFalse(ApiKey("shop-SECRET").toString().contains("SECRET"))
        assertEquals(0, server.requestCount)
    }
}
