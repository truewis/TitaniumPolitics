package com.titaniumPolitics.game

import com.titaniumPolitics.game.core.GameState
import com.titaniumPolitics.game.core.Meeting
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MeetingDisplayTest {
    @Test
    fun meetingNumbersSurviveSaveAndDoNotReplaceMeetingIds() {
        val state = GameState()
        val first = Meeting(10, Meeting.MeetingType.TALK, hashSetOf(), "farm")
        val second = Meeting(20, Meeting.MeetingType.TALK, hashSetOf(), "farm")
        state.addScheduledMeeting(first)
        state.addOngoingMeeting(first)
        state.addScheduledMeeting(second)

        assertEquals(1, first.displayIndex)
        assertEquals(2, second.displayIndex)
        assertEquals(first.ID, state.meetingName(first))
        assertNotEquals(first.ID, state.meetingDisplayName(first))
        assertTrue(state.meetingDisplayName(first).contains("#1"))

        val restored = Json.decodeFromString(GameState.serializer(), Json.encodeToString(GameState.serializer(), state))
        val restoredFirst = restored.ongoingMeetings[first.ID]!!
        assertEquals(1, restoredFirst.displayIndex)
        val third = Meeting(30, Meeting.MeetingType.TALK, hashSetOf(), "farm")
        restored.addScheduledMeeting(third)
        assertEquals(3, third.displayIndex)
        assertFalse(restored.scheduledMeetings.containsKey(restored.meetingDisplayName(third)))
    }

    @Test
    fun presenterIsSerializedWithMeeting() {
        val meeting = Meeting(10, Meeting.MeetingType.TALK, hashSetOf(), "farm")
        meeting.informationPresenters["evidence"] = "Rui"
        val restored = Json.decodeFromString(Meeting.serializer(), Json.encodeToString(Meeting.serializer(), meeting))
        assertEquals("Rui", restored.informationPresenters["evidence"])
    }
}
