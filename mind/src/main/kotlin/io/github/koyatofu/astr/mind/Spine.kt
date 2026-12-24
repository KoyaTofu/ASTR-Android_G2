package io.github.koyatofu.astr.mind

/** 反射。体の形を、鳴らす・黙る・閉じるの向きにだけ曲げる。 */
typealias Reflex = (Posture) -> Posture

/**
 * 脊髄。この刺激が来たら、心を待たずに、必ずこう動く。決まった反射がなければ null。
 *
 * 載せるのは、判断の要らないものだけ。世界を受け取らないので、様子を見て動きを変えることは書けない。
 * 様子で意味が変わる刺激（[Event.Called] など）は、ここに載せずに心に任せる。
 */
fun reflexOf(event: Event): Reflex? = when (event) {
    is Event.Rang -> { shape -> shape.copy(ringing = shape.ringing + event.id) }

    is Event.Wished -> when (val wish = event.wish) {
        is Wish.StopTimer -> { shape ->
            shape.copy(ringing = if (wish.id == null) emptySet() else shape.ringing - wish.id)
        }

        Wish.StopSpeaking -> { shape -> shape.copy(mouth = null) }

        Wish.EndVoice -> { shape -> shape.copy(ear = Ear.Closed, mouth = null) }

        is Wish.BeQuiet -> { shape ->
            shape.copy(sealed = true, ear = Ear.Closed, mouth = null)
        }

        else -> null
    }

    else -> null
}
