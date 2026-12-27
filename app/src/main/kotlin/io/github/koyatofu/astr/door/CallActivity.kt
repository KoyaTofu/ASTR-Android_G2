package io.github.koyatofu.astr.door

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import io.github.koyatofu.astr.MainActivity
import io.github.koyatofu.astr.body
import io.github.koyatofu.astr.mind.Door
import io.github.koyatofu.astr.mind.Event
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 何も描かない入口。タイルと、既定のアシスタントとして呼ばれたときに、一瞬だけ開く。
 *
 * OS は、見えている画面からでないとマイクの足場を作らせない。足場に立てたら、すぐ消える。
 */
class CallActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val door = if (intent.action == TILE) Door.TILE else Door.ASSISTANT
        lifecycleScope.launch {
            withResumed { }
            val soma = body.soma
            val before = soma.world.first { it.born }.voice.on
            val world = soma.feelAndWait(Event.Called(door))
            if (world.voice.on) {
                withTimeoutOrNull(STAND_LIMIT) { soma.world.first { it.senses.rooted } }
            } else if (!before) {
                // 話し始められなかった。理由と、直し方を画面で見せる
                startActivity(Intent(this@CallActivity, MainActivity::class.java))
            }
            finish()
        }
    }

    companion object {
        const val TILE = "io.github.koyatofu.astr.TILE"
        private val STAND_LIMIT = 2.seconds
    }
}
