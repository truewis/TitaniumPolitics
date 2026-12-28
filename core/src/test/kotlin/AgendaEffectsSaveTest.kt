package com.titaniumPolitics.game

import com.titaniumPolitics.game.core.GameState
import com.titaniumPolitics.game.core.GameSaveStorage
import com.titaniumPolitics.game.core.MeetingAgenda
import com.titaniumPolitics.game.core.AgendaType
import com.titaniumPolitics.game.core.Information
import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.core.gameActions.AddInfo
import com.titaniumPolitics.game.core.gameActions.NewAgenda
import com.titaniumPolitics.game.debugTools.Logger
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.SerializationException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.util.Locale
import kotlin.math.abs

class AgendaEffectsSaveTest {
    @Test
    fun resolutionNotificationsAreEmittedOnceAfterEffectsAndRemoval() {
        val state = GameSaveStorage.decodeSavedGame(
            File("../saves/fixtures/saveAgendaEffectsInteger.json").readText()
        )
        state.workingDirectory = File("build/agenda-resolution-notification-test").apply { mkdirs() }.path
        Logger.gState = state
        Logger.init()
        try {
            state.injectDependency()
            val meeting = state.player.currentMeeting!!
            meeting.agendas.clear()
            val passed = MeetingAgenda(AgendaType.PROOF_OF_WORK, state.playerName, persuasiveness = 3)
            val rejected = MeetingAgenda(AgendaType.PROOF_OF_WORK, state.playerName, persuasiveness = -1)
            meeting.agendas.addAll(listOf(passed, rejected))
            val notices = mutableListOf<Pair<MeetingAgenda, Boolean>>()
            state.onAgendaResolved += { actualMeeting, agenda, accepted ->
                assertTrue(actualMeeting === meeting)
                assertTrue(meeting.agendas.none { it === agenda })
                assertTrue(if (accepted) meeting.passedAgendas.any { it == agenda }
                    else meeting.ignoredAgendas.any { it == agenda })
                notices.add(agenda to accepted)
            }
            meeting.resolveAgendasByPersuasiveness(state)
            assertEquals(listOf(passed to true, rejected to false), notices)
            meeting.resolveAgendasByPersuasiveness(state)
            assertEquals(2, notices.size)
        } finally {
            state.destroy()
        }
    }

    @Test
    fun resolutionNotificationSeesEvidenceSharedWithMeetingParticipants() {
        val state = GameSaveStorage.decodeSavedGame(
            File("../saves/fixtures/saveAgendaEffectsInteger.json").readText()
        )
        state.workingDirectory = File("build/agenda-resolution-evidence-test").apply { mkdirs() }.path
        Logger.gState = state
        Logger.init()
        try {
            state.injectDependency()
            val meeting = state.player.currentMeeting!!
            val agenda = meeting.currentAgenda!!
            val speaker = state.characters.getValue(meeting.currentSpeaker!!)
            val presented = meeting.agendas.flatMap { it.informationKeys }.toSet()
            val entry = state.informations.entries.first { (key, info) ->
                state.playerName in info.knownTo && key !in presented &&
                    agenda.effectivity(state, meeting, info, speaker).first != 0
            }
            val action = AddInfo(speaker.name, speaker.place.name, entry.key, state)
            val delta = action.effectivity()
            agenda.persuasiveness = if (delta > 0) agenda.passThreshold - 1 else agenda.rejectThreshold + 1
            entry.value.knownTo.removeAll(meeting.currentCharacters - speaker.name)
            var called = false
            state.onAgendaResolved += { _, actualAgenda, _ ->
                if (actualAgenda === agenda) {
                    called = true
                    assertTrue(entry.value.knownTo.containsAll(meeting.currentCharacters))
                    assertTrue(entry.key in agenda.informationKeys)
                }
            }
            action.execute()
            assertTrue(called)
        } finally {
            state.destroy()
        }
    }

    @Test
    fun oldActiveMeetingIsRejectedButNewMeetingRoundTrips() {
        val oldSave = File("../saves/fixtures/saveAgendaEffects.json").readText()
        assertThrows(GameSaveStorage.LegacyActiveMeetingException::class.java) {
            GameSaveStorage.decodeSavedGame(oldSave)
        }
        val oldRoot = Json.parseToJsonElement(oldSave).jsonObject
        val inactiveSave = JsonObject(oldRoot + ("_ongoingMeetings" to JsonObject(emptyMap())))
        assertTrue(GameSaveStorage.decodeSavedGame(inactiveSave.toString()).ongoingMeetings.isEmpty())
        val state = GameSaveStorage.decodeSavedGame(
            File("../saves/fixtures/saveAgendaEffectsInteger.json").readText()
        )
        val meeting = state.ongoingMeetings.values.single()
        meeting.informationEffectivities["example"] = -3
        val restored = GameSaveStorage.decodeSavedGame(Json.encodeToString(GameState.serializer(), state))
            .ongoingMeetings.values.single()
        assertEquals(2, restored.agendaRulesVersion)
        assertEquals(3, restored.currentAttention)
        assertEquals(75, restored.legacyMutualityAttention)
        assertEquals(-3, restored.informationEffectivities["example"])
    }

    @Test
    fun historicalAgendaStrengthsCanBeRead() {
        assertEquals(2, Json.decodeFromString(MeetingAgenda.serializer(),
            """{"type":"PRAISE","author":"a","persuasiveness":2.75}""").persuasiveness)
        assertEquals(-2, Json.decodeFromString(MeetingAgenda.serializer(),
            """{"type":"PRAISE","author":"a","persuasiveness":-2.75}""").persuasiveness)
        assertThrows(SerializationException::class.java) {
            Json.decodeFromString(MeetingAgenda.serializer(),
                """{"type":"PRAISE","author":"a","persuasiveness":"2"}""")
        }
    }

    @Test
    fun agendaThresholdsAreSpecificToDifficulty() {
        val easy = MeetingAgenda(AgendaType.PRAISE, "a")
        val hard = MeetingAgenda(AgendaType.POLICY_CHANGE, "a")
        assertEquals(3, easy.passThreshold)
        assertEquals(-1, easy.rejectThreshold)
        assertEquals(8, hard.passThreshold)
        assertEquals(-4, hard.rejectThreshold)
        hard.applyPersuasivenessDelta("a", 7)
        assertTrue(!hard.isConstructed())
        hard.applyPersuasivenessDelta("a", 1)
        assertTrue(hard.isConstructed())
    }

    @Test
    fun legacyScheduledAndOngoingCopiesReceiveTheSameNumber() {
        val source = Json.decodeFromString(
            GameState.serializer(),
            File("../saves/fixtures/saveAgendaEffects.json").readText()
        )
        val original = source.ongoingMeetings.values.single()
        source.addScheduledMeeting(original)
        original.displayIndex = 0
        val restored = Json.decodeFromString(
            GameState.serializer(),
            Json.encodeToString(GameState.serializer(), source)
        )
        restored.workingDirectory = File("build/agenda-effects-migration-test").apply { mkdirs() }.path
        Logger.gState = restored
        Logger.init()
        try {
            restored.injectDependency()
            val scheduled = restored.scheduledMeetings[original.ID]!!
            val ongoing = restored.ongoingMeetings[original.ID]!!
            assertTrue(scheduled.displayIndex > 0)
            assertEquals(scheduled.displayIndex, ongoing.displayIndex)
            assertEquals(restored.meetingDisplayName(scheduled), restored.meetingDisplayName(ongoing))
        } finally {
            restored.destroy()
        }
    }

    @Test
    fun agendaEffectsSaveLoadsWithSupportAndAttackEvidence() {
        val workingDirectory = File("build/agenda-effects-save-test").apply { mkdirs() }
        var gameState: GameState? = null

        try {
            val state = GameSaveStorage.decodeSavedGame(
                File("../saves/fixtures/saveAgendaEffectsInteger.json").readText()
            )
            gameState = state
            state.workingDirectory = workingDirectory.path
            Logger.gState = state
            Logger.init()
            ReadOnly.setLocale(Locale.ENGLISH)
            state.injectDependency()

            val meeting = state.player.currentMeeting
            assertNotNull(meeting)
            meeting!!
            val agenda = meeting.currentAgenda
            assertNotNull(agenda)
            agenda!!
            val speaker = state.characters[meeting.currentSpeaker]
            assertNotNull(speaker)
            speaker!!
            assertEquals(state.playerName, speaker.name)
            assertEquals(meeting.place, speaker.place.name)
            assertTrue(meeting.currentCharacters.all { state.characters.getValue(it).place.name == meeting.place })

            val presentedKeys = meeting.agendas.flatMap { it.informationKeys }.toSet()
            val availableInfo = state.informations.filter { (key, info) ->
                key in speaker.preparedInfoKeys &&
                        state.playerName in info.knownTo &&
                        key !in presentedKeys &&
                        agenda.effectivity(state, meeting, info, speaker).first != 0
            }
            val effectivities = availableInfo.map { (key, info) ->
                assertTrue(AddInfo(speaker.name, speaker.place.name, key, state).isValid())
                agenda.effectivity(state, meeting, info, speaker).first
            }

            assertTrue(effectivities.any { it > 0 }, "Expected available evidence supporting the agenda")
            assertTrue(effectivities.any { it < 0 }, "Expected available evidence attacking the agenda")

            val proposal = NewAgenda(speaker.name, speaker.place.name, state).apply { this.agenda = agenda }
            val oldMutuality = proposal.deltaWill().toList()
            meeting.currentAttention = 0
            assertEquals(oldMutuality, proposal.deltaWill().toList())
            meeting.currentAttention = 3

            for (evidence in listOf(
                availableInfo.entries.first { agenda.effectivity(state, meeting, it.value, speaker).first > 0 },
                availableInfo.entries.first { agenda.effectivity(state, meeting, it.value, speaker).first < 0 }
            )) {
                val info = evidence.value
                val raw = agenda.mutualityEffectivity(state, meeting, info, speaker)
                val sign = if (raw > 0) 1 else -1
                val base = (abs(raw) / 2).toInt()
                assertTrue(base > 0)
                speaker.preparedInfoKeys.remove(evidence.key)
                assertEquals(sign * (base + meeting.currentAttention),
                    agenda.effectivity(state, meeting, info, speaker).first)
                speaker.preparedInfoKeys.add(evidence.key)
                assertEquals(sign * (base + 1 + meeting.currentAttention),
                    agenda.effectivity(state, meeting, info, speaker).first)
            }
            val irrelevant = Information().apply { knownTo.add(speaker.name) }
            state.addInformation(irrelevant)
            speaker.preparedInfoKeys.add(irrelevant.name)
            assertEquals(0, agenda.effectivity(state, meeting, irrelevant, speaker).first)
            assertTrue(!AddInfo(speaker.name, speaker.place.name, irrelevant.name, state).isValid())

            val evidence = availableInfo.entries.first()
            val action = AddInfo(speaker.name, speaker.place.name, evidence.key, state)
            val preview = action.effectivity()
            val expectedMutuality = agenda.mutualityEffectivity(state, meeting, evidence.value, speaker)
            assertEquals(expectedMutuality, action.deltaWill().first { it.reasonKey == "AddInfo" }.value, 1e-10)
            action.execute()
            assertEquals(speaker.name, meeting.informationPresenters[evidence.key])
            assertEquals(preview, meeting.informationEffectivities[evidence.key])
            val restoredMeeting = Json.decodeFromString(
                com.titaniumPolitics.game.core.Meeting.serializer(),
                Json.encodeToString(com.titaniumPolitics.game.core.Meeting.serializer(), meeting)
            )
            assertEquals(speaker.name, restoredMeeting.informationPresenters[evidence.key])
            assertEquals(preview, restoredMeeting.informationEffectivities[evidence.key])
        } finally {
            gameState?.destroy() ?: Logger.close()
        }
    }
}
