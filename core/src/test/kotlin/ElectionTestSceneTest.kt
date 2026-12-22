package com.titaniumPolitics.game

import com.titaniumPolitics.game.core.GameState
import com.titaniumPolitics.game.core.AgendaType
import com.titaniumPolitics.game.core.MeetingAgenda
import com.titaniumPolitics.game.core.Meeting
import com.titaniumPolitics.game.core.NPCRoutines.AttendDivisionElectionRoutine
import com.titaniumPolitics.game.core.NPCRoutines.AddInfoToAgendaRoutine
import com.titaniumPolitics.game.core.NPCRoutines.LeadDivisionElectionRoutine
import com.titaniumPolitics.game.core.NPCRoutines.Routine
import com.titaniumPolitics.game.core.NPCRoutines.WorkAnonRoutine
import com.titaniumPolitics.game.core.NonPlayerAgent
import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.core.gameActions.NewAgenda
import com.titaniumPolitics.game.core.gameActions.StartMeeting
import com.titaniumPolitics.game.core.gameActions.Wait
import com.titaniumPolitics.game.core.gameActions.FinishNomination
import com.titaniumPolitics.game.core.gameActions.StartVoting
import com.titaniumPolitics.game.core.gameActions.AddInfo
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
    fun attendeesHaveTwoPrivatePreparedPiecesRelevantToNominations() {
        val state = loadElectionState()
        try {
            val meeting = state.ongoingMeetings.values.single()
            val seen = mutableSetOf<String>()
            meeting.currentCharacters.forEach { name ->
                val character = state.characters[name]!!
                assertEquals(2, character.preparedInfoKeys.size, name)
                character.preparedInfoKeys.forEach { key ->
                    assertTrue(seen.add(key), key)
                    val info = state.informations[key]!!
                    assertEquals(setOf(name), info.knownTo)
                    assertTrue(name in info.rememberedBy)
                    val agenda = MeetingAgenda(
                        AgendaType.NOMINATE, "ctrler", hashMapOf("character" to info.auxCharacter!!)
                    )
                    assertTrue(agenda.effectivity(state, meeting, info, character).first != 0.0, key)
                }
            }
            assertEquals(10, seen.size)
        } finally {
            state.destroy()
        }
    }

    @Test
    fun electionAttendeesPresentPreparedEvidenceForCurrentNominee() {
        for (name in listOf("Krailin", "Vaeme", "Yuhoa")) {
            val state = loadElectionState()
            try {
                val meeting = state.ongoingMeetings.values.single()
                listOf("Krailin", "Vaeme", "Rui").forEach { nominee ->
                    meeting.agendas.add(
                        MeetingAgenda(AgendaType.NOMINATE, "ctrler", hashMapOf("character" to nominee))
                    )
                }
                meeting.setCurrentAgenda(meeting.agendas.last())
                meeting.nominationFinishedTime = state.time
                meeting.currentSpeaker = name

                val action = (state.nonPlayerAgents[name] as NonPlayerAgent).chooseAction()
                assertTrue(action is AddInfo, "$name chose $action")
                action as AddInfo
                assertTrue(action.isValid(), "$name: ${action.invalidReason}")
                assertEquals("Rui", state.informations[action.infoKey]!!.auxCharacter)
                assertTrue(if (name == "Krailin") action.effectivity() < 0 else action.effectivity() > 0)
                action.execute()
                assertTrue(action.infoKey in meeting.agendas.last().informationKeys)
            } finally {
                state.destroy()
            }
        }
    }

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
                    if (attendee == "ctrler") {
                        assertTrue(agent.routines.any {
                            it is LeadDivisionElectionRoutine && it.meetingName == state.meetingName(meeting)
                        })
                    } else {
                        assertTrue(agent.routines.any {
                            it is AttendDivisionElectionRoutine && it.meetingName == state.meetingName(meeting)
                        })
                    }
                }
        } finally {
            state.destroy()
        }
    }

    @Test
    fun nominationsRemainAvailableUntilClosedAndControllerStartsVoting() {
        val state = loadElectionState()
        try {
            val meeting = state.ongoingMeetings.values.single()
            val controller = state.nonPlayerAgents["ctrler"] as NonPlayerAgent
            state.time = meeting.startTime + 1

            val first = controller.chooseAction() as NewAgenda
            assertTrue(first.isValid())
            assertTrue(first.agenda.subjectParams["character"] in meeting.scheduledCharacters)
            first.execute()
            assertTrue(controller.routines.any { it is LeadDivisionElectionRoutine })

            val duplicate = NewAgenda("ctrler", meeting.place, state).apply { agenda = first.agenda }
            assertFalse(duplicate.isValid())
            assertEquals(ReadOnly.prop("newAgenda-DuplicateNominee"), duplicate.invalidReason)

            val second = controller.chooseAction() as NewAgenda
            assertTrue(second.isValid())
            assertTrue(second.agenda.subjectParams["character"] != first.agenda.subjectParams["character"])
            second.execute()
            val third = controller.chooseAction() as NewAgenda
            assertTrue(third.isValid())
            third.execute()

            val finish = controller.chooseAction()
            assertTrue(finish is FinishNomination)
            assertTrue(finish.isValid())
            finish.execute()
            assertEquals(state.time, meeting.nominationFinishedTime)

            meeting.clearCurrentAgenda()
            val closed = NewAgenda("ctrler", meeting.place, state).apply {
                agenda = MeetingAgenda(AgendaType.NOMINATE, "ctrler", hashMapOf("character" to "Rui"))
            }
            assertFalse(closed.isValid())

            state.time = meeting.nominationFinishedTime!! + (3600.0 / ReadOnly.DT).toInt()
            val earlyVote = StartVoting("ctrler", meeting.place, state)
            assertFalse(earlyVote.isValid())
            state.time = meeting.nominationFinishedTime!! + (3600.0 / ReadOnly.DT).toInt() + 1
            val vote = controller.chooseAction()
            assertTrue(vote is StartVoting)
            assertTrue(vote.isValid())
            vote.execute()
            assertTrue(meeting.voteResults.isNotEmpty())
            assertTrue(state.parties["infrastructure"]!!.leader in meeting.voteResults)
        } finally {
            state.destroy()
        }
    }

    @Test
    fun attendeeSupportsPreferredNomineeAndOpposesAnotherOnce() {
        val state = loadElectionState()
        try {
            val meeting = state.ongoingMeetings.values.single()
            meeting.currentSpeaker = "Vaeme"
            val nominees = listOf("Rui", "Krailin")
                .sortedByDescending { state.getMutuality("Vaeme", it) }
            val agendas = nominees.map {
                MeetingAgenda(AgendaType.NOMINATE, "ctrler", hashMapOf("character" to it))
                    .also(meeting.agendas::add)
            }
            meeting.nominationFinishedTime = state.time

            agendas.forEachIndexed { index, agenda ->
                meeting.setCurrentAgenda(agenda)
                val routine = AttendDivisionElectionRoutine(state.meetingName(meeting)).apply { injectParent(state) }
                val response = routine.newIMeetingRoutineCondition("Vaeme", meeting.place, emptyList())
                assertTrue(response is AddInfoToAgendaRoutine)
                assertEquals(index == 0, (response as AddInfoToAgendaRoutine).support)
                assertNull(routine.newIMeetingRoutineCondition("Vaeme", meeting.place, emptyList()))
            }
        } finally {
            state.destroy()
        }
    }

    @Test
    fun attendeeNominatesAnInvitedMemberAfterMeetingStarts() {
        val state = loadElectionState()
        try {
            val meeting = state.ongoingMeetings.values.single()
            state.time = meeting.startTime + 1
            meeting.currentSpeaker = "Vaeme"
            val action = (state.nonPlayerAgents["Vaeme"] as NonPlayerAgent).chooseAction()
            assertTrue(action is NewAgenda)
            action as NewAgenda
            assertTrue(action.isValid())
            assertTrue(action.agenda.subjectParams["character"] in meeting.scheduledCharacters)
            assertTrue(action.agenda.subjectParams["character"] in state.parties["infrastructure"]!!.members)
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
