package com.titaniumPolitics.game.events

import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.core.Meeting
import com.titaniumPolitics.game.ui.Quest
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Serializable
class Event_EugeneLesson1 : EventObject(ReadOnly.questProp("EugeneLesson1-name"), true), IQuestEventObject {

    @Transient
    override val quest = Quest(
        ReadOnly.questProp("EugeneLesson1-title"),
        ReadOnly.questProp("EugeneLesson1-desc"),
        tgtPlace = "educationHeadquarters",
        tgtCharacters = listOf("Eugene"),
    )

    override fun exec(a: Int, b: Int) {
        if (parent.player.place.name == "educationHeadquarters" &&
            parent.player.currentMeeting?.currentCharacters?.contains("Eugene") == true
            && parent.player.currentMeeting?.type == Meeting.MeetingType.DIVISION_DAILY_CONFERENCE
        ) {
            onPlayDialogue("EugeneAndPoliticalPractices")
            parent.eventSystem.add(Event_EugeneLesson2())
            deactivate()
        }
    }

}
