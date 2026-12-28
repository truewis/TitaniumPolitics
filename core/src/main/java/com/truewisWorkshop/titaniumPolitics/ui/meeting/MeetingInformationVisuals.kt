package com.titaniumPolitics.game.ui.meeting

import com.titaniumPolitics.game.core.InformationType
import com.titaniumPolitics.game.core.Information
import com.titaniumPolitics.game.core.GameState
import com.titaniumPolitics.game.core.ReadOnly
import kotlin.math.cos

internal object MeetingInformationVisuals {
    const val FLOW_PERIOD = 2.4f
    const val UNKNOWN_ICON = "EnvelopeQuestionGrunge"

    fun icon(type: InformationType): String = when (type) {
        InformationType.ACTION -> "HandRightGrunge"
        InformationType.RESOURCES -> "BasketGrunge"
        InformationType.CASUALTY -> "SkullGrunge"
        InformationType.APPARATUS -> "CogGrunge"
        InformationType.HUMAN_RESOURCES -> "UserGrunge"
        InformationType.MUTUALITY -> "HeartGrunge"
        InformationType.PARTY_MUTUALITY -> "ChatGrunge"
        InformationType.TRAIT -> "StarGrunge"
        InformationType.SOUND -> "SpeakerHighGrunge"
        InformationType.ACCIDENT -> "WarningGrunge"
    }

    fun listLines(info: Information): List<String> = buildList {
        add(ReadOnly.prop("InfoBubbleUI-type-${info.type}"))
        if (info.tgtPlace.isNotEmpty())
            add(ReadOnly.prop("InformationDetail-place").format(ReadOnly.placeProp(info.tgtPlace)))
        info.tgtCharacter?.let {
            add(ReadOnly.prop("InformationDetail-character").format(ReadOnly.charProp(it)))
        }
        info.auxCharacter?.let {
            add(ReadOnly.prop("InformationDetail-other-character").format(ReadOnly.charProp(it)))
        }
        info.tgtParty?.let { add(ReadOnly.prop("InformationDetail-party").format(partyName(it))) }
        add(ReadOnly.prop("AddInfoUI-createdAt").format(GameState.formatTime(info.creationTime)))
    }

    fun description(info: Information): String = buildList {
        add(ReadOnly.prop("InfoBubbleUI-type-${info.type}"))
        info.action?.let {
            add(ReadOnly.prop("InfoBubbleUI-tooltip-action").format(ReadOnly.prop(it::class.simpleName!!)))
        }
        info.tgtCharacter?.let {
            add(ReadOnly.prop("InfoBubbleUI-tooltip-character").format(ReadOnly.charProp(it)))
        }
        info.auxCharacter?.let {
            add(ReadOnly.prop("InformationDetail-other-character").format(ReadOnly.charProp(it)))
        }
        info.tgtParty?.let { add(ReadOnly.prop("InformationDetail-party").format(partyName(it))) }
        info.auxParty?.let { add(ReadOnly.prop("InformationDetail-other-party").format(partyName(it))) }
        if (info.tgtPlace.isNotEmpty())
            add(ReadOnly.prop("InfoBubbleUI-tooltip-place").format(ReadOnly.placeProp(info.tgtPlace)))
        info.tgtApparatusName?.let {
            add(ReadOnly.prop("InfoBubbleUI-tooltip-apparatus").format(ReadOnly.appProp(it)))
        }
        if (info.type == InformationType.CASUALTY || info.type == InformationType.HUMAN_RESOURCES ||
            info.type == InformationType.MUTUALITY || info.type == InformationType.PARTY_MUTUALITY
        ) add(ReadOnly.prop("InfoBubbleUI-tooltip-amount").format(info.amount))
        info.resources.toHashMap().entries.sortedBy { it.key }.forEach { (name, amount) ->
            add(ReadOnly.prop("InfoBubbleUI-tooltip-resource").format(ReadOnly.itemProp(name), amount))
        }
    }.joinToString(" | ")

    private fun partyName(name: String): String =
        ReadOnly.getAllPropsFromBundle("ui").getProperty(name, name)

    fun armAlpha(position: Float, elapsed: Float): Float {
        val phase = position - elapsed / FLOW_PERIOD
        val wave = (cos(phase * 2f * Math.PI).toFloat() + 1f) / 2f
        return 0.18f + 0.64f * wave * wave
    }
}
