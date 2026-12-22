package com.titaniumPolitics.game

import com.titaniumPolitics.game.core.GameState
import com.titaniumPolitics.game.core.AgendaType
import com.titaniumPolitics.game.core.MeetingAgenda
import com.titaniumPolitics.game.core.Meeting
import com.titaniumPolitics.game.core.NPCRoutines.AttendDivisionElectionRoutine
import com.titaniumPolitics.game.core.NPCRoutines.Routine
import com.titaniumPolitics.game.core.NPCRoutines.WorkAnonRoutine
import com.titaniumPolitics.game.core.NonPlayerAgent
import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.core.gameActions.NewAgenda
import com.titaniumPolitics.game.core.gameActions.StartMeeting
import com.titaniumPolitics.game.core.gameActions.Wait
import com.titaniumPolitics.game.debugTools.Logger
import org.junit.jupiter.api.Assertions.assertFalse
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
        val state = loadElectionState()
        try {
            val meeting = state.ongoingMeetings.values.single()
            val candidates = setOf("Rui", "Krailin", "Vaeme", "Yuhoa")
            val attendees = candidates + "ctrler"
            val division = state.parties["infrastructure"]!!

            assertEquals("Rui", state.playerName)
            assertEquals(Meeting.MeetingType.DIVISION_LEADER_ELECTION, meeting.type)
            assertTrue(candidates.all { it in division.members })
            assertTrue("infrastructure-Anon-outerBarrierEast" in division.members)
            assertEquals(candidates, meeting.scheduledCharacters.intersect(division.members) - "ctrler")
            assertNull(division.leader)
            assertEquals(attendees, meeting.scheduledCharacters)
            assertEquals(attendees, meeting.currentCharacters)
            assertEquals("ctrler", meeting.currentSpeaker)
            assertTrue(meeting.agendas.isEmpty())
            assertNull(meeting.nominationFinishedTime)
            assertTrue(meeting.voteResults.isEmpty())
            assertSame(meeting, state.player.currentMeeting)
            assertEquals("infrastructureHeadquarters", state.player.place.name)

            val excludedStaffNomination = NewAgenda("ctrler", meeting.place, state).apply {
                agenda = MeetingAgenda(
                    AgendaType.NOMINATE,
                    author = "ctrler",
                    subjectParams = hashMapOf("character" to "infrastructure-Anon-outerBarrierEast")
                )
            }
            assertFalse(excludedStaffNomination.isValid())

            val vaeme = state.nonPlayerAgents["Vaeme"] as NonPlayerAgent
            vaeme.chooseAction()
            assertTrue(vaeme.routines.any {
                it is AttendDivisionElectionRoutine && it.meetingName == state.meetingName(meeting)
            })
        } finally {
            state.destroy()
        }
    }

    @Test
    fun startingElectionAddsAttendanceRoutinesForCurrentNpcAttendees() {
        val state = loadElectionState()
        try {
            val meeting = state.ongoingMeetings.values.single()
            state.removeOngoingMeeting(meeting.ID)
            meeting.currentCharacters.clear()
            meeting.currentSpeaker = null
            state.addScheduledMeeting(meeting)

            val startMeeting = StartMeeting("ctrler", meeting.place, state)
            assertTrue(startMeeting.isValid())
            startMeeting.execute()

            meeting.currentCharacters
                .filter { it in meeting.scheduledCharacters && it != state.playerName }
                .forEach { attendee ->
                    val agent = state.nonPlayerAgents[attendee] as NonPlayerAgent
                    assertTrue(agent.routines.any {
                        it is AttendDivisionElectionRoutine && it.meetingName == state.meetingName(meeting)
                    })
                }
        } finally {
            state.destroy()
        }
    }

    @Test
    fun nonSpeakerWithoutMeetingRoutineWaitsWhenUnableToLeaveElection() {
        val state = loadElectionState()
        try {
            val agent = state.nonPlayerAgents["Vaeme"] as NonPlayerAgent

            val action = agent.blockExecution(listOf(WorkAnonRoutine("outerBarrierEast")))

            assertTrue(action is Wait)
        } finally {
            state.destroy()
        }
    }

    @Test
    fun failedWorkTravelWaitsInsteadOfRetryingInTheSameDecision() {
        val state = loadElectionState()
        try {
            val workerName = "infrastructure-Anon-outerBarrierEast"
            val worker = state.characters[workerName]!!
            state.parties["infrastructure"]!!.removeMember(workerName)
            assertFalse(state.places["infrastructureHeadquarters"]!!.isAuthorized(workerName))

            val workWill = ReadOnly.const("DowntimeWill") + 1.0
            val currentWill = state.getMutuality(workerName)
            if (currentWill < workWill) {
                state.setMutuality(workerName, delta = workWill - currentWill, reasonKey = "test")
            }
            assertTrue(Routine.isWorkCondition(workerName, worker.place.name, "outerBarrierEast", state))

            val agent = state.nonPlayerAgents[workerName] as NonPlayerAgent
            agent.routines.clear()
            agent.routines.add(WorkAnonRoutine("outerBarrierEast"))

            val action = agent.chooseAction()

            assertTrue(action is Wait)
            assertTrue(agent.routines.isEmpty())
        } finally {
            state.destroy()
        }
    }

    private fun loadElectionState(): GameState {
        val state = Json.decodeFromString(
            GameState.serializer(),
            File("../saves/fixtures/saveElectionStart.json").readText()
        )
        state.workingDirectory = Files.createTempDirectory("election-start-scene-test").toFile().path
        Logger.gState = state
        Logger.init()
        ReadOnly.setLocale(Locale.ENGLISH)
        state.injectDependency()
        return state
    }
}
