package com.titaniumPolitics.game.events

import com.titaniumPolitics.game.core.InformationType
import com.titaniumPolitics.game.core.Meeting
import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.core.gameActions.InvestigateAccidentScene
import com.titaniumPolitics.game.ui.Quest
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Serializable
class Event_Lynn2 : EventObject(ReadOnly.questProp("Lynn2-name"), true), IQuestEventObject {
    private fun hasWarehouseAccidentInfoFromHans(): Boolean {
        return parent.informations.values.any { info ->
            parent.playerName in info.knownTo &&
                ((info.type == InformationType.ACCIDENT && info.author == "Hans") ||
                    (info.type == InformationType.ACTION && info.author == "Hans" && info.action is InvestigateAccidentScene))
        }
    }

    @Transient
    override val quest = Quest(
        ReadOnly.questProp("Lynn2-name"),
        "",
        tgtPlace = "outerBarrierEast",
        tgtCharacters = listOf("Lynn"),
    )

    override fun exec(a: Int, b: Int) {
        if (parent.player.place.name == "outerBarrierEast" &&
            parent.player.currentMeeting?.currentCharacters?.contains("Lynn") == true &&
            parent.player.currentMeeting?.type == Meeting.MeetingType.TALK &&
            hasWarehouseAccidentInfoFromHans()
        ) {
            onPlayDialogue("Lynn2")
            parent.eventSystem.add(Event_Lynn3())
            deactivate()
        }
    }
}
