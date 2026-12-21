package com.titaniumPolitics.game.ui.meeting

import com.titaniumPolitics.game.core.InformationType
import kotlin.math.cos

internal object MeetingInformationVisuals {
    const val FLOW_PERIOD = 2.4f
    const val UNKNOWN_ICON = "EnvelopeQuestionGrunge"

    fun icon(type: InformationType): String = when (type) {
        InformationType.ACTION -> "HandRightGrunge"
        InformationType.RESOURCES -> "LightGrunge"
        InformationType.CASUALTY -> "SkullGrunge"
        InformationType.APPARATUS -> "CogGrunge"
        InformationType.HUMAN_RESOURCES -> "UserGrunge"
        InformationType.MUTUALITY -> "HeartGrunge"
        InformationType.PARTY_MUTUALITY -> "ChatGrunge"
        InformationType.TRAIT -> "StarGrunge"
        InformationType.SOUND -> "SpeakerHighGrunge"
        InformationType.ACCIDENT -> "WarningGrunge"
    }

    fun armAlpha(position: Float, elapsed: Float): Float {
        val phase = position - elapsed / FLOW_PERIOD
        val wave = (cos(phase * 2f * Math.PI).toFloat() + 1f) / 2f
        return 0.18f + 0.64f * wave * wave
    }
}
