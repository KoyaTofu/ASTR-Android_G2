package io.github.koyatofu.astr

import android.Manifest
import android.content.Intent
import android.graphics.Bitmap
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import android.view.WindowManager
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import io.github.koyatofu.astr.body.Body
import io.github.koyatofu.astr.body.shelf.PaperLock
import io.github.koyatofu.astr.body.standing.StandingService
import io.github.koyatofu.astr.mind.ApiKey
import io.github.koyatofu.astr.mind.Door
import io.github.koyatofu.astr.mind.Event
import io.github.koyatofu.astr.mind.Hearing
import io.github.koyatofu.astr.mind.Notice
import io.github.koyatofu.astr.mind.PlaceAccess
import io.github.koyatofu.astr.mind.Wish
import java.io.File
import java.time.Duration
import java.util.Locale
import kotlin.time.Duration.Companion.seconds
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

/** 鍵と、AI とお店探しの相手だけを差し替えた、本物の体。 */
class RehearsalApplication : AstrApplication() {
    override fun grow() = Body(this, PaperLock(), AI.url("/").toString(), SHOPS.url("/").toString())

    companion object {
        val AI = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest) = when (request.method) {
                    "GET" -> MockResponse(body = """{"id":"model"}""")

                    else -> MockResponse(
                        body = (replyTo(request.body!!.utf8()) + """{"type":"message_stop"}""")
                            .joinToString("") { "data: $it\n\n" }
                    )
                }
            }
            start()
        }

        val SHOPS = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest) = MockResponse(
                    body = """{"places":[{"displayName":{"text":"青空マート"},""" +
                        """"formattedAddress":"渋谷区1-1",""" +
                        """"location":{"latitude":35.6610,"longitude":139.7000},""" +
                        """"googleMapsUri":"https://maps.google.com/?cid=1"}]}"""
                )
            }
            start()
        }

        /** 名前を言うと、1 回目は道具を文に書いてしまう。実機で起きたことの再現。 */
        private fun replyTo(asked: String): List<String> = when {
            "新しい橋は" in asked -> block(
                """{"type":"server_tool_use","id":"srvtoolu_1","name":"web_search","input":{}}"""
            ) + block(
                """{"type":"web_search_tool_result","tool_use_id":"srvtoolu_1","content":[$PAGE]}"""
            ) + block(
                """{"type":"text","text":""}""",
                """{"type":"citations_delta","citation":$PAGE}""",
                """{"type":"text_delta","text":"きのう開通したって。"}"""
            )

            "今いるのは東京都渋谷区" in asked -> say("渋谷は晴れだよ。")

            "場所を使う許可がない" in asked -> say("許可がいるみたい。")

            "青空マート" in asked -> say("青空マートがすぐそこだよ。")

            "コンビニ近くにある？" in asked -> tool("find_nearby", """{\"query\":\"コンビニ\"}""")

            "ここは晴れる？" in asked -> tool("current_area", "{}")

            "tool_use_id" in asked -> say("アキだね。覚えたよ。")

            "アプリからの知らせ" in asked -> block(
                """{"type":"tool_use","id":"toolu_1","name":"remember","input":{}}""",
                """{"type":"input_json_delta","partial_json":"{\"category\":\"BASIC\","}""",
                """{"type":"input_json_delta","partial_json":""" +
                    """"\"title\":\"名前\",\"text\":\"名前はアキ。\"}"}"""
            )

            "アキです" in asked -> say(
                """<invoke name=\"remember\">\n<parameter name=\"text\">アキ</parameter>\n</invoke>"""
            )

            else -> say("やあ。今日は何をする？")
        }

        private fun say(text: String) =
            block("""{"type":"text","text":""}""", """{"type":"text_delta","text":"$text"}""")

        private fun tool(name: String, input: String) = block(
            """{"type":"tool_use","id":"toolu_1","name":"$name","input":{}}""",
            """{"type":"input_json_delta","partial_json":"$input"}"""
        )

        private fun block(start: String, vararg deltas: String) =
            listOf("""{"type":"content_block_start","content_block":$start}""") +
                deltas.map { """{"type":"content_block_delta","delta":$it}""" } +
                """{"type":"content_block_stop"}"""

        private const val PAGE = """{"url":"https://news.example.jp/1","title":"新しい橋が開通"}"""
    }
}

/** どこを聞かれても、渋谷と答える地図の係。 */
@Implements(Geocoder::class)
class ShibuyaGeocoder {
    private val shibuya = Address(Locale.JAPAN).apply {
        adminArea = "東京都"
        locality = "渋谷区"
    }

    @Implementation
    fun getFromLocation(latitude: Double, longitude: Double, max: Int) = listOf(shibuya)

    @Implementation(minSdk = Build.VERSION_CODES.TIRAMISU)
    fun getFromLocation(
        latitude: Double,
        longitude: Double,
        max: Int,
        listener: Geocoder.GeocodeListener
    ) = listener.onGeocode(mutableListOf(shibuya))

    companion object {
        @JvmStatic
        @Implementation
        fun isPresent() = true
    }
}

/** 画面から体、心、保存、AI とのやりとりまでを、つないだまま通す。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = RehearsalApplication::class, qualifiers = "w411dp-h891dp-xhdpi")
class WholeBodyTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    /** 体は本物の時間で動くので、試しの時計ではなく、本物の時間で待つ。 */
    private fun until(condition: () -> Boolean) {
        val limit = System.nanoTime() + 20.seconds.inWholeNanoseconds
        while (!condition()) {
            check(System.nanoTime() < limit) { "待っても来ない" }
            Thread.sleep(20)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
        }
    }

    private fun waitFor(text: String) = until {
        compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun press(text: String) {
        waitFor(text)
        compose.onNodeWithText(text).performScrollTo().performClick()
    }

    /** 目で確かめるときに、画面を絵にして残す。 */
    private fun picture(name: String) {
        val dir = System.getenv("ASTR_PICTURES") ?: return
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use {
            image.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    /** はじめての設定を済ませ、文字で話して返事をもらい、聞かないモードにできること。 */
    @Test
    fun firstDay() {
        val app = ApplicationProvider.getApplicationContext<RehearsalApplication>()
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        ActivityScenario.launch(MainActivity::class.java).use {
            // Robolectric のネットは、いつも「確かめていない」になる
            app.body.soma.feel(Event.Sensed { it.copy(online = true) })
            waitFor("同意して始める")
            picture("1-consent")
            press("同意して始める")
            waitFor("保存して確かめる")
            compose.onNode(hasSetTextAction()).performTextInput("sk-ant-test-1234")
            press("保存して確かめる")
            press("次へ")
            waitFor("マイクと通知")
            press("後で")
            waitFor("双子の名前と象徴")
            picture("2-twin")
            press("後で")
            waitFor("話し方と性格")
            press("後で")
            press("話し始める")

            waitFor("やあ。今日は何をする？")
            picture("3-greeting")
            compose.onNode(hasSetTextAction()).performTextInput("テトリスしながら話したい")
            compose.onNodeWithText("送る").performClick()
            until {
                val lines = app.body.soma.world.value.days.values.flatMap { it.lines }
                lines.size == 3 && app.body.soma.world.value.reply == null
            }
            waitFor("テトリスしながら話したい")
            picture("4-talk")

            // 道具を文に書いてしまっても、画面には出さず、頼み直して本当に覚える
            compose.onNode(hasSetTextAction()).performTextInput("アキです")
            compose.onNodeWithText("送る").performClick()
            waitFor("アキだね。覚えたよ。")
            assertEquals("名前はアキ。", app.body.soma.world.value.self.memories.single().text)
            val saved = File(app.filesDir, "shelf/self")
            until { "名前はアキ。" in PaperLock().open("self", saved.readBytes()).decodeToString() }

            compose.onNode(hasSetTextAction()).performTextInput("新しい橋は？")
            compose.onNodeWithText("送る").performClick()
            waitFor("きのう開通したって。")
            waitFor("新しい橋が開通（news.example.jp）")
            picture("4-search")

            app.body.soma.feel(Event.Wished(Wish.BeQuiet(until = null)))
            waitFor("解除")
            picture("5-quiet")

            compose.onNodeWithContentDescription("設定").performClick()
            waitFor("呼び方を覚えさせる")
            picture("6-settings")
        }
        assertTrue(File(app.filesDir, "shelf/self").exists())
        assertTrue(File(app.filesDir, "shelf").list()!!.any { it.startsWith("talk-") })
    }

    /**
     * そのバージョンの Android のスマホと同じ耳にする。
     *
     * Android 11 までは、端末の中だけでは声を文字にできない。許すまでは声で話せないことも確かめる。
     */
    private fun hearAsPhoneOfThisAge(app: RehearsalApplication) {
        val soma = app.body.soma
        // Robolectric の耳は、いつも「使えない」になる。起きたときの調べが済んでから変える
        until { soma.world.value.senses.hearing != Hearing.UNKNOWN }
        val inside = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        val hearing = if (inside) Hearing.INSIDE else Hearing.OUTSIDE_ONLY
        soma.feel(Event.Sensed { it.copy(hearing = hearing) })
        if (inside) return
        soma.feel(Event.Called(Door.SCREEN))
        until { soma.world.value.notice == Notice.VOICE_LEAVES_DEVICE }
        assertFalse(soma.world.value.voice.on)
        soma.feel(Event.Wished(Wish.SetVoiceOutside(true)))
    }

    /**
     * キーボードの出入りに合わせて、画面の高さが変わる指定になっていること。
     *
     * 指定がないと、Android 10 では、閉じた後もキーボードの分の空白が残ることがある。
     */
    // 定数は Android 11 から非推奨だが、Android 10 ではこの指定しかない
    @Suppress("DEPRECATION")
    @Test
    fun screenMakesRoomForTheKeyboard() {
        ActivityScenario.launch(MainActivity::class.java).use { screen ->
            screen.onActivity {
                val mode = it.window.attributes.softInputMode
                assertEquals(
                    WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
                    mode and WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST
                )
            }
        }
    }

    /** 「ここ」と「近く」を、今いる場所を使って答え、緯度と経度は AI に送らないこと。 */
    @Test
    @Config(shadows = [ShibuyaGeocoder::class])
    fun answersAboutHere() {
        val app = ApplicationProvider.getApplicationContext<RehearsalApplication>()
        val soma = app.body.soma
        val world = { soma.world.value }
        soma.feel(Event.Sensed { it.copy(online = true) })
        soma.feel(Event.Wished(Wish.Consent))
        soma.feel(Event.Wished(Wish.SaveKey(ApiKey("sk-ant-test-1234"))))
        until { world().self.apiKey != null }
        soma.feel(Event.Wished(Wish.FinishSetup))
        until { world().self.setup.doneAt != null }
        ActivityScenario.launch(MainActivity::class.java).use { screen ->
            waitFor("やあ。今日は何をする？")
            until { world().reply == null }

            soma.feel(Event.Wished(Wish.Send("ここは晴れる？")))
            waitFor("今いる場所を使えるようにすると")
            picture("7-place-permission")
            until { world().reply == null }

            standInShibuya(app)
            screen.moveToState(Lifecycle.State.STARTED)
            screen.moveToState(Lifecycle.State.RESUMED)
            until { world().senses.place == PlaceAccess.EXACT }
            assertNull(world().notice)
            soma.feel(Event.Wished(Wish.Send("ここは晴れる？")))
            waitFor("渋谷は晴れだよ。")
            until { world().reply == null }

            compose.onNodeWithContentDescription("設定").performClick()
            waitFor("お店探しの API キー")
            compose.onNode(hasSetTextAction() and hasText("Google で作った", substring = true))
                .performScrollTo().performTextInput("shop-test-5678")
            press("保存して確かめる")
            until { world().self.shopKey?.value == "shop-test-5678" }
            waitFor("••••5678")
            picture("8-shop-key")
            compose.onNodeWithContentDescription("戻る").performClick()

            soma.feel(Event.Wished(Wish.Send("コンビニ近くにある？")))
            waitFor("青空マートがすぐそこだよ。")
            waitFor("青空マート（Google Maps）")
            picture("9-nearby")
        }
        repeat(RehearsalApplication.AI.requestCount) {
            val sent = RehearsalApplication.AI.takeRequest().body?.utf8().orEmpty()
            assertFalse("35.66" in sent || "139.7" in sent)
        }
    }

    private fun standInShibuya(app: RehearsalApplication) {
        shadowOf(app).grantPermissions(
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION
        )
        val manager = shadowOf(app.getSystemService(LocationManager::class.java))
        manager.setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        manager.simulateLocation(
            Location(LocationManager.NETWORK_PROVIDER).apply {
                latitude = 35.6600
                longitude = 139.7000
                accuracy = 20f
                time = System.currentTimeMillis()
                elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
            }
        )
    }

    /** 話し始めたら足場に立ち、画面を閉じても会話が続き、通知の「終える」で足場ごと片付くこと。 */
    @Test
    fun talkGoesOnOutsideTheScreen() {
        val app = ApplicationProvider.getApplicationContext<RehearsalApplication>()
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        val soma = app.body.soma
        val world = { soma.world.value }
        ActivityScenario.launch(MainActivity::class.java).use { screen ->
            soma.feel(Event.Sensed { it.copy(online = true) })
            soma.feel(Event.Wished(Wish.Consent))
            soma.feel(Event.Wished(Wish.SaveKey(ApiKey("sk-ant-test-1234"))))
            until { world().self.apiKey != null }
            soma.feel(Event.Wished(Wish.FinishSetup))
            hearAsPhoneOfThisAge(app)
            soma.feel(Event.Wished(Wish.OpenTalk))
            until { world().voice.on }

            val asked = shadowOf(app).nextStartedService
            assertEquals(StandingService::class.java.name, asked.component?.className)
            val service = Robolectric.buildService(StandingService::class.java, asked)
                .create().startCommand(0, 1)
            until { world().senses.rooted }

            screen.moveToState(Lifecycle.State.CREATED)
            until { !world().senses.visible }
            assertTrue(world().voice.on)

            service.get().onStartCommand(Intent(StandingService.END), 0, 2)
            until { !world().voice.on }
            until { shadowOf(service.get()).isStoppedBySelf }
            service.destroy()
            until { !world().senses.rooted }
        }
    }
}
