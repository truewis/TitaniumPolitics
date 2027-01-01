package com.titaniumPolitics.game.events

import com.titaniumPolitics.game.core.InformationType
import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.core.gameActions.OfficialResourceTransfer
import com.titaniumPolitics.game.ui.Quest
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Serializable
class Event_Lynn1 : EventObject(ReadOnly.questProp("Lynn1-name"), true), IQuestEventObject {
    private fun hasWorkplaceResourceInfoForLynn(): Boolean {
        val workplaceName = parent.getWorkplace("Lynn")?.name ?: return false
        return parent.informations.values.any { info ->
            parent.playerName in info.knownTo &&
                info.type == InformationType.RESOURCES &&
                info.tgtPlace == workplaceName
        }
    }

    private fun hasLynnOfficialTransferActionInfo(): Boolean {
        return parent.informations.values.any { info ->
            parent.playerName in info.knownTo &&
                info.type == InformationType.ACTION &&
                info.tgtCharacter == "Lynn" &&
                info.action is OfficialResourceTransfer
        }
    }

    @Transient
    override val quest = Quest(
        ReadOnly.questProp("Lynn1-name"),
        "",
        tgtPlace = "outerBarrierEast",
        tgtCharacters = listOf("Lynn"),
    )

    override fun exec(a: Int, b: Int) {
        if (parent.player.place.name == "outerBarrierEast" &&
            parent.player.currentMeeting?.currentCharacters?.contains("Lynn") == true &&
            hasWorkplaceResourceInfoForLynn() &&
            hasLynnOfficialTransferActionInfo()
        ) {
            onPlayDialogue("Lynn1")
            parent.eventSystem.add(Event_Lynn2())
            deactivate()
        }
    }
}
