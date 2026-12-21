package com.titaniumPolitics.game

import com.titaniumPolitics.game.core.GameState
import com.titaniumPolitics.game.core.Meeting
import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.debugTools.Logger
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.nio.file.Files
import java.util.Locale

class ElectionTestSceneTest {
    @Test
    fun electionStartsBeforeNominationsWithPlayerInFourCandidatePool() {
        val state = Json.decodeFromString(
            GameState.serializer(),
            File("../assets/saveElectionStart.json").readText()
        )
        state.workingDirectory = Files.createTempDirectory("election-start-scene-test").toFile().path
        Logger.gState = state
        Logger.init()
        try {
            ReadOnly.setLocale(Locale.ENGLISH)
            state.injectDependency()

            val meeting = state.ongoingMeetings.values.single()
            val candidates = setOf("Rui", "Krailin", "Vaeme", "Yuhoa")
            val attendees = candidates + "ctrler"

            assertEquals("Rui", state.playerName)
            assertEquals(Meeting.MeetingType.DIVISION_LEADER_ELECTION, meeting.type)
            assertEquals(candidates, state.parties["infrastructure"]!!.members)
            assertNull(state.parties["infrastructure"]!!.leader)
            assertEquals(attendees, meeting.scheduledCharacters)
            assertEquals(attendees, meeting.currentCharacters)
            assertEquals("ctrler", meeting.currentSpeaker)
            assertTrue(meeting.agendas.isEmpty())
            assertNull(meeting.nominationFinishedTime)
            assertTrue(meeting.voteResults.isEmpty())
            assertSame(meeting, state.player.currentMeeting)
            assertEquals("infrastructureHeadquarters", state.player.place.name)
        } finally {
            state.destroy()
        }
    }
}
