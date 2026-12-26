package io.github.koyatofu.astr

import android.app.Application
import android.content.Context
import io.github.koyatofu.astr.body.Body

open class AstrApplication : Application() {
    lateinit var body: Body
        private set

    override fun onCreate() {
        super.onCreate()
        body = grow()
        body.wakeUp()
    }

    /** 体を作る。テストでは、鍵と AI の相手を差し替える。 */
    protected open fun grow() = Body(this)
}

/** アプリに 1 つだけの体。画面や OS の入口から使う。 */
val Context.body: Body get() = (applicationContext as AstrApplication).body
