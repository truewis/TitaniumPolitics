package com.titaniumPolitics.game.events

import com.titaniumPolitics.game.core.InformationType
import com.titaniumPolitics.game.core.Meeting
import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.ui.Quest
import com.titaniumPolitics.game.ui.widget.SimpleTextTooltipUI
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Serializable
class Event_Astinomis4 : EventObject(ReadOnly.questProp("Astinomis4-name"), true), IQuestEventObject {
    private fun recentSafetyEvidenceCount() =
        parent.player.preparedInfoKeys.mapNotNull { parent.informations[it] }.count { info ->
            info.type in listOf(InformationType.ACCIDENT, InformationType.CASUALTY) &&
                info.creationTime > parent.time - 168 * ReadOnly.IDTH
        }
    private fun recentCasualtyCount() =
        parent.player.preparedInfoKeys.mapNotNull { parent.informations[it] }.count { info ->
            info.type == InformationType.CASUALTY &&
                info.creationTime > parent.time - 168 * ReadOnly.IDTH
        }

    @Transient
    override val quest = Quest(
        ReadOnly.questProp("Astinomis4-title"),
        ReadOnly.questProp("Astinomis4-desc"),
        tgtPlace = "safetyHeadquarters",
        tgtCharacters = listOf("Astinomis"),
        getTooltip = {
            SimpleTextTooltipUI("Recent safety evidence: ${recentSafetyEvidenceCount()}/2")
        }
    )
    override val rewardProgressions = listOf("InvestigateAccident")

    override fun exec(a: Int, b: Int) {
        if (parent.player.place.name == "safetyHeadquarters" &&
            parent.player.currentMeeting?.currentCharacters?.contains("Astinomis") == true &&
            parent.player.currentMeeting?.type == Meeting.MeetingType.TALK &&
            parent.getMutuality("Astinomis", parent.playerName) >= 50.0 &&
            recentCasualtyCount() >= 1 &&
            recentSafetyEvidenceCount() >= 2
        ) {
            onPlayDialogue("Astinomis4")
            rewardProgressions.forEach { parent.unlockProgression(it) }
            deactivate()
        }
    }
}

