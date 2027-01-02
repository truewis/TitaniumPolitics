package com.titaniumPolitics.game.events

import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.core.Meeting
import com.titaniumPolitics.game.ui.Quest
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Serializable
class Event_Lynn4 : EventObject(ReadOnly.questProp("Lynn4-name"), true), IQuestEventObject {

    @Transient
    override val quest = Quest(
        ReadOnly.questProp("Lynn4-title"),
        ReadOnly.questProp("Lynn4-desc"),
        tgtPlace = "outerBarrierEast",
        tgtCharacters = listOf("Lynn"),
    )
    override val rewardProgressions = listOf("UnofficialResourceTransfer")

    override fun exec(a: Int, b: Int) {
        if (parent.player.place.name == "outerBarrierEast" &&
            parent.player.currentMeeting?.currentCharacters?.contains("Lynn") == true &&
            parent.player.currentMeeting?.type == Meeting.MeetingType.TALK &&
            parent.getMutuality("Lynn", parent.playerName) >= 30.0
        ) {
            onPlayDialogue("Lynn4")
            rewardProgressions.forEach { parent.unlockProgression(it) }
            deactivate()
        }
    }
}



