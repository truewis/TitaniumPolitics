package com.titaniumPolitics.game

import com.titaniumPolitics.game.core.GameState
import com.titaniumPolitics.game.core.Meeting
import com.titaniumPolitics.game.core.EventSystem
import com.titaniumPolitics.game.core.AgendaType
import com.titaniumPolitics.game.core.MeetingAgenda
import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.core.gameActions.JoinMeeting
import com.titaniumPolitics.game.core.gameActions.Wait
import com.titaniumPolitics.game.debugTools.Logger
import com.titaniumPolitics.game.events.Event_ImprovisedMeetingObjective
import com.titaniumPolitics.game.events.Event_Hans1
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.Comparator
import java.util.Locale

class MeetingObjectiveTest {
    @Test
    fun joiningMeetingCreatesOneImprovisedObjective() {
        val workingDirectory = Files.createTempDirectory("meeting-objective-test")
        var gameState: GameState? = null

        try {
            val state = Json.decodeFromString(
                GameState.serializer(),
                File("../assets/json/init.json").readText()
            )
            gameState = state
            state.workingDirectory = workingDirectory.toString()
            Logger.gState = state
            Logger.init()
            ReadOnly.setLocale(Locale.ENGLISH)
            state.initialize()

            val player = state.player
            val meeting = Meeting(
                time = state.time,
                type = Meeting.MeetingType.TALK,
                scheduledCharacters = hashSetOf(state.playerName),
                place = player.place.name
            )
            state.addOngoingMeeting(meeting)

            val joinMeeting = JoinMeeting(state.playerName, meeting.place, state)
            assertTrue(joinMeeting.isValid())
            joinMeeting.execute()
            val outcomes = mutableListOf<Pair<String, Boolean>>()
            state.eventSystem.onQuestResolved += { quest, success ->
                assertFalse(state.eventSystem.activeQuests.contains(quest))
                outcomes.add(quest.name to success)
            }
            state.eventSystem.registerMeetingObjective(meeting)
            assertEquals(1, state.eventSystem.activeQuests.count { it.isImprovised && it.meetingId == meeting.ID })
            state.eventSystem.failMeetingObjectivesForMeeting(meeting)
            assertEquals(listOf(false), outcomes.map { it.second })
            state.eventSystem.failMeetingObjectivesForMeeting(meeting)
            assertEquals(1, outcomes.size)

            val other = state.activeCharacters.keys.first {
                it != state.playerName && "robot" !in state.characters.getValue(it).trait
            }
            state.setMutuality(state.playerName, other, 100.0)
            state.setMutuality(other, state.playerName, 100.0)
            player.hunger = 50.0
            player.thirst = 50.0
            meeting.currentCharacters.add(other)
            state.eventSystem.registerMeetingObjective(meeting)
            state.characters.keys.forEach { character ->
                listOf(AgendaType.PRAISE, AgendaType.DENOUNCE, AgendaType.FIRE_MANAGER).forEach { type ->
                    meeting.agendas.add(MeetingAgenda(type, state.playerName, hashMapOf("character" to character)))
                }
            }
            state.onMeetingAction.forEach { it(Wait(state.playerName, meeting.place, state)) }
            assertEquals(listOf(false, true), outcomes.map { it.second })

            meeting.agendas.clear()
            state.eventSystem.registerMeetingObjective(meeting)
            state.time += 1

            val objectives = state.eventSystem.activeQuests.filter {
                it.isImprovised && it.meetingId == meeting.ID
            }
            assertEquals(1, objectives.size)
            assertTrue(objectives.single().event is Event_ImprovisedMeetingObjective)

            val serializedEventSystem = Json.encodeToString(
                EventSystem.serializer(),
                state.eventSystem
            )
            assertTrue(serializedEventSystem.contains(meeting.ID))
        } finally {
            try {
                gameState?.destroy()
            } finally {
                Files.walk(workingDirectory).use { paths ->
                    paths.sorted(Comparator.reverseOrder<Path>())
                        .forEach { Files.deleteIfExists(it) }
                }
            }
        }
    }

    @Test
    fun questResolutionNotifiesOnceWithRecordedOutcome() {
        ReadOnly.setLocale(Locale.ENGLISH)
        val state = GameState()
        state.eventSystem.injectParent(state)
        val results = mutableListOf<Pair<String, Boolean>>()
        val added = mutableListOf<String>()
        state.eventSystem.onQuestAdded += { added.add(it.name) }
        state.eventSystem.onQuestResolved += { quest, success ->
            assertFalse(quest in state.eventSystem.activeQuests)
            assertEquals(state.time, quest.completionTime)
            results.add(quest.name to success)
        }
        for (success in listOf(true, false)) {
            val event = Event_Hans1()
            event.injectParent(state)
            event.injectParent(state)
            event.deactivate(success)
            event.deactivate(success)
        }
        assertEquals(listOf(true, false), results.map { it.second })
        assertEquals(2, added.size)
        assertEquals(1, state.eventSystem.successfulQuests.size)
        assertEquals(1, state.eventSystem.failedQuests.size)
    }
}
