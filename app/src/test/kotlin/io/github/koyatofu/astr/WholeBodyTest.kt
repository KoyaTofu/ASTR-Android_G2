package io.github.koyatofu.astr

import android.Manifest
import android.content.Intent
import android.graphics.Bitmap
import android.os.Looper
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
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
import io.github.koyatofu.astr.mind.Event
import io.github.koyatofu.astr.mind.Wish
import java.io.File
import java.time.Duration
import kotlin.time.Duration.Companion.seconds
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 鍵と AI の相手だけを差し替えた、本物の体。 */
class RehearsalApplication : AstrApplication() {
    override fun grow() = Body(this, PaperLock(), AI.url("/").toString())

    companion object {
        val AI = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest) = when (request.method) {
                    "GET" -> MockResponse(body = """{"id":"model"}""")

                    else -> MockResponse(
                        body = listOf(
                            """{"type":"content_block_delta","delta":""" +
                                """{"type":"text_delta","text":"やあ。今日は何をする？"}}""",
                            """{"type":"message_stop"}"""
                        ).joinToString("") { "data: $it\n\n" }
                    )
                }
            }
            start()
        }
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
