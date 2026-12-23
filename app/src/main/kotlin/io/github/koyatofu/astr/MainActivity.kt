package io.github.koyatofu.astr

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import io.github.koyatofu.astr.mind.Event
import io.github.koyatofu.astr.mind.KeyStatus
import io.github.koyatofu.astr.mind.Wish
import io.github.koyatofu.astr.ui.navigation.AstrNavHost
import io.github.koyatofu.astr.ui.theme.AstrTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // いつも暗い配色なので、スマホが明るい設定でも、時計などは明るい色で出す
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContent {
            val world by body.soma.world.collectAsStateWithLifecycle()
            AstrTheme { AstrNavHost(world) }
        }
    }

    // 画面が前に出るたびに、保存してある API キーを確かめる。使えると分かった後は確かめない
    override fun onStart() {
        super.onStart()
        lifecycleScope.launch {
            val world = body.soma.world.first { it.born }
            val known = world.self.apiKey == null || world.keyStatus == KeyStatus.Usable
            if (!known) body.soma.feel(Event.Wished(Wish.CheckKey))
        }
    }
}
