package com.titaniumPolitics.game.events

import com.titaniumPolitics.game.core.InformationType
import com.titaniumPolitics.game.core.Meeting
import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.ui.Quest
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Serializable
class Event_Hans4(val searchFrom: Int) : EventObject(ReadOnly.questProp("Hans4-name"), true), IQuestEventObject {
    private fun preparedAccidentInfoCount() =
        parent.player.preparedInfoKeys.mapNotNull { parent.informations[it] }.count { info ->
            info.creationTime > searchFrom &&
                info.type == InformationType.ACCIDENT &&
                info.tgtPlace == "outerBarrierEast"
        }

    @Transient
    override val quest = Quest(
        ReadOnly.questProp("Hans4-title"),
        ReadOnly.questProp("Hans4-desc"),
        tgtPlace = "outerBarrierEast",
        tgtCharacters = listOf("Hans"),
    )
    override val rewardProgressions = listOf("InvestigateAccident")

    override fun exec(a: Int, b: Int) {
        if (parent.player.place.name == "outerBarrierEast" &&
            parent.player.currentMeeting?.currentCharacters?.contains("Hans") == true
            && preparedAccidentInfoCount() >= 2
            && parent.player.currentMeeting?.type == Meeting.MeetingType.TALK
            && parent.getMutuality("Hans", parent.playerName) >= 30.0
        ) {
            onPlayDialogue("Hans4")
            rewardProgressions.forEach { parent.unlockProgression(it) }
            deactivate()
        }
    }
}
