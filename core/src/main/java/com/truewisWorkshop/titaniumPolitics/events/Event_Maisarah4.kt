package com.titaniumPolitics.game.events

import com.titaniumPolitics.game.core.InformationType
import com.titaniumPolitics.game.core.Meeting
import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.ui.Quest
import com.titaniumPolitics.game.ui.widget.SimpleTextTooltipUI
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Serializable
class Event_Maisarah4(val searchFrom: Int) : EventObject(ReadOnly.questProp("Maisarah4-name"), true), IQuestEventObject {
    private fun recentMiningEvidenceCount() =
        parent.player.preparedInfoKeys.mapNotNull { parent.informations[it] }.count { info ->
            info.type in listOf(InformationType.ACCIDENT, InformationType.CASUALTY) &&
                info.creationTime > searchFrom &&
                (info.tgtPlace == "miningHeadquarters" || info.tgtPlace.startsWith("mine"))
        }
    private fun hasCasualtyEvidence() =
        parent.player.preparedInfoKeys.mapNotNull { parent.informations[it] }.any { info ->
            info.creationTime > searchFrom &&
                info.type == InformationType.CASUALTY &&
                (info.tgtPlace == "miningHeadquarters" || info.tgtPlace.startsWith("mine"))
        }

    @Transient
    override val quest = Quest(
        ReadOnly.questProp("Maisarah4-title"),
        ReadOnly.questProp("Maisarah4-desc"),
        tgtPlace = "miningHeadquarters",
        tgtCharacters = listOf("Maisarah"),
        getTooltip = {
            SimpleTextTooltipUI("Recent mining evidence: ${recentMiningEvidenceCount()}/2")
        }
    )
    override val rewardProgressions = listOf(
        "NewAgenda-AppointMeeting",
        "NewAgenda-Nominate",
        "NewAgenda-PolicyChange",
    )

    override fun exec(a: Int, b: Int) {
        if (parent.player.place.name == "miningHeadquarters" &&
            parent.player.currentMeeting?.currentCharacters?.contains("Maisarah") == true &&
            parent.player.currentMeeting?.type == Meeting.MeetingType.DIVISION_DAILY_CONFERENCE &&
            recentMiningEvidenceCount() >= 2 &&
            hasCasualtyEvidence() &&
            parent.getMutuality("Maisarah", parent.playerName) >= 40.0
        ) {
            onPlayDialogue("Maisarah4")
            rewardProgressions.forEach { parent.unlockProgression(it) }
            deactivate()
        }
    }
}



