package io.github.koyatofu.astr.body

import io.github.koyatofu.astr.mind.Event
import io.github.koyatofu.astr.mind.Posture

/**
 * 器官。心が宣言した形と、今の自分の差を、自分で埋める。
 *
 * [take] は、形が変わるたびにメインスレッドで呼ばれる。同じ形を何度渡しても、何も起きてはいけない。
 * 結果は [Nerve] で心に返す。器官どうしは、互いを知らない。
 */
fun interface Organ {
    fun take(posture: Posture)
}

/** 出来事を心へ伝える。どのスレッドから呼んでもよい。 */
fun interface Nerve {
    fun feel(event: Event)
}
