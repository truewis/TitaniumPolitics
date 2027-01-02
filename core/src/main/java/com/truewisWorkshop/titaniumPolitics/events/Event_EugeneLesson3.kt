package com.titaniumPolitics.game.events

import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.core.Meeting
import com.titaniumPolitics.game.ui.Quest
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/**
 * Eugene's third and final political practice lesson.
 * Requires even higher mutual trust with Eugene (mutuality >= 65).
 * Completing this lesson unlocks advanced agenda progressions,
 * allowing the player to propose meeting agendas beyond simple praise.
 */
@Serializable
class Event_EugeneLesson3 : EventObject(ReadOnly.questProp("EugeneLesson3-name"), true), IQuestEventObject {

    @Transient
    override val quest = Quest(
        ReadOnly.questProp("EugeneLesson3-title"),
        ReadOnly.questProp("EugeneLesson3-desc"),
        tgtPlace = "educationHeadquarters",
        tgtCharacters = listOf("Eugene"),
    )
    override val rewardProgressions = listOf(
        "NewAgenda-ProofOfWork",
        "NewAgenda-Denounce",
        "NewAgenda-PraiseParty",
        "NewAgenda-DenounceParty",
        "NewAgenda-Promise",
    )

    override fun exec(a: Int, b: Int) {
        if (parent.player.place.name == "educationHeadquarters" &&
            parent.player.currentMeeting?.currentCharacters?.contains("Eugene") == true &&
            parent.player.currentMeeting?.type == Meeting.MeetingType.DIVISION_DAILY_CONFERENCE &&
            parent.getMutuality("Eugene", parent.playerName) >= 65.0
        ) {
            onPlayDialogue("EugeneAndPoliticalPractices3")
            rewardProgressions.forEach { parent.unlockProgression(it) }
            deactivate()
        }
    }

}


