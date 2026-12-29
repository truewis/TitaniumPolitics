package com.titaniumPolitics.game

import com.titaniumPolitics.game.core.GameState
import com.titaniumPolitics.game.core.GameSaveStorage
import com.titaniumPolitics.game.core.MeetingAgenda
import com.titaniumPolitics.game.core.MeetingAttention
import com.titaniumPolitics.game.core.AgendaType
import com.titaniumPolitics.game.core.Information
import com.titaniumPolitics.game.core.InformationType
import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.core.Resources
import com.titaniumPolitics.game.core.SpeechInterpreter
import com.titaniumPolitics.game.core.gameActions.AddInfo
import com.titaniumPolitics.game.core.gameActions.EndMeeting
import com.titaniumPolitics.game.core.gameActions.Intercept
import com.titaniumPolitics.game.core.gameActions.LeaveMeeting
import com.titaniumPolitics.game.core.gameActions.NewAgenda
import com.titaniumPolitics.game.core.gameActions.Repair
import com.titaniumPolitics.game.core.gameActions.UnofficialResourceTransfer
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
    private fun withAttentionFixture(block: (GameState) -> Unit) {
        val state = GameSaveStorage.decodeSavedGame(
            File("../saves/fixtures/saveAgendaEffectsInteger.json").readText()
        )
        state.workingDirectory = File("build/agenda-attention-test").apply { mkdirs() }.path
        Logger.gState = state
        Logger.init()
        try {
            state.injectDependency()
            block(state)
        } finally {
            state.destroy()
        }
    }

    @Test
    fun meetingDepartureCallbacksRunBeforePlayerAndNpcLeave() {
        for (isPlayer in listOf(true, false)) withAttentionFixture { state ->
            val meeting = state.player.currentMeeting!!
            val name = if (isPlayer) state.playerName else meeting.currentCharacters.first { it != state.playerName }
            val action = LeaveMeeting(name, meeting.place, state)
            val lines = mutableListOf<String>()
            state.onBeforeMeetingDeparture += { actualMeeting, actualAction ->
                assertTrue(actualMeeting === meeting)
                assertTrue(actualAction === action)
                assertTrue(name in meeting.currentCharacters)
                assertTrue(state.characters.getValue(name).currentMeeting === meeting)
                lines += SpeechInterpreter.actionLines(actualAction, state, actualMeeting).single().text
            }
            assertTrue(action.isValid())
            action.execute()
            assertEquals(listOf(ReadOnly.scriptForCharacter(name, "LeaveMeeting")), lines)
            assertTrue(name !in meeting.currentCharacters)
        }
    }

    @Test
    fun meetingEndCallbackRunsBeforeMeetingDisappears() = withAttentionFixture { state ->
        val meeting = state.player.currentMeeting!!
        val action = EndMeeting(meeting.currentSpeaker!!, meeting.place, state)
        var calls = 0
        state.onBeforeMeetingDeparture += { actualMeeting, actualAction ->
            assertTrue(actualMeeting === meeting)
            assertTrue(actualAction === action)
            assertTrue(state.player.currentMeeting === meeting)
            calls++
        }
        assertTrue(action.isValid())
        action.execute()
        assertEquals(1, calls)
        assertTrue(state.player.currentMeeting == null)
    }

    @Test
    fun proposalsChangeAttentionAndClampAtBothEnds() = withAttentionFixture { state ->
        val meeting = state.player.currentMeeting!!
        val speaker = state.characters.getValue(meeting.currentSpeaker!!)
        for ((type, start, expected) in listOf(
            Triple(AgendaType.PRAISE, 2, 1),
            Triple(AgendaType.DENOUNCE, 2, 3),
            Triple(AgendaType.PRAISE, 0, 0),
            Triple(AgendaType.DENOUNCE, 4, 4)
        )) {
            meeting.agendas.clear()
            meeting.currentAttention = start
            val preview = MeetingAttention.agendaPreview(start, type)
            NewAgenda(speaker.name, speaker.place.name, state).apply {
                agenda = MeetingAgenda(type, speaker.name)
            }.executeProposal()
            assertEquals(expected, meeting.currentAttention, "$type at $start")
            assertEquals(preview.after, meeting.currentAttention)
        }
    }

    @Test
    fun interceptionAndInterestingProposalBothIncreaseAttention() = withAttentionFixture { state ->
        val meeting = state.player.currentMeeting!!
        val originalSpeaker = meeting.currentSpeaker!!
        val interrupter = state.characters.getValue(meeting.currentCharacters.first { it != originalSpeaker })
        meeting.currentAttention = 1
        val action = Intercept(interrupter.name, interrupter.place.name, state).apply {
            newAgenda = MeetingAgenda(
                AgendaType.DENOUNCE, interrupter.name, hashMapOf("character" to originalSpeaker)
            )
        }
        val preview = MeetingAttention.agendaPreview(meeting.currentAttention, action.newAgenda!!.type, intercept = true)
        assertTrue(action.isValid())
        action.execute()
        assertEquals(3, meeting.currentAttention)
        assertEquals(preview.after, meeting.currentAttention)
        assertEquals(AgendaType.DENOUNCE, meeting.currentAgenda!!.type)
    }

    @Test
    fun rejectingAnAgendaStacksBonusesBeforeClampingAndNotifiesObservers() = withAttentionFixture { state ->
        val meeting = state.player.currentMeeting!!
        val agenda = meeting.currentAgenda!!
        val speaker = state.characters.getValue(meeting.currentSpeaker!!)
        assertEquals(AgendaType.REQUEST, agenda.type)
        meeting.currentAttention = 0
        val entry = state.informations.entries.first { (key, info) ->
            speaker.name in info.knownTo && key !in agenda.informationKeys &&
                agenda.effectivity(state, meeting, info, speaker).first < 0
        }
        val action = AddInfo(speaker.name, speaker.place.name, entry.key, state)
        val effectivityBeforeAction = action.effectivity()
        agenda.persuasiveness = agenda.rejectThreshold + 1
        val attentionPreview = MeetingAttention.informationPreview(meeting.currentAttention, agenda, effectivityBeforeAction)
        var notified = false
        state.onAgendaResolved += { _, actualAgenda, accepted ->
            if (actualAgenda === agenda) {
                assertTrue(!accepted)
                assertEquals(1, meeting.currentAttention)
                assertEquals(attentionPreview.after, meeting.currentAttention)
                notified = true
            }
        }
        action.execute()
        assertTrue(notified)
        assertEquals(1, meeting.currentAttention)
        assertEquals(effectivityBeforeAction, meeting.informationEffectivities[entry.key])
    }

    @Test
    fun opposingABoringAgendaWithoutRejectingItDoesNotChangeAttention() = withAttentionFixture { state ->
        val meeting = state.player.currentMeeting!!
        val speaker = state.characters.getValue(meeting.currentSpeaker!!)
        val candidate = meeting.currentCharacters.first { it != speaker.name }
        val agenda = MeetingAgenda(AgendaType.PRAISE, speaker.name, hashMapOf("character" to candidate))
        meeting.agendas.clear()
        meeting.agendas.add(agenda)
        meeting.setCurrentAgenda(agenda)
        meeting.currentAttention = 0
        val info = Information(
            author = "external-source", creationTime = state.time, type = InformationType.ACTION, tgtTime = state.time,
            tgtPlace = meeting.place, tgtCharacter = candidate,
            action = UnofficialResourceTransfer(candidate, meeting.place, meeting.place, false, Resources())
        ).apply { knownTo.add(speaker.name) }
        state.addInformation(info)
        val action = AddInfo(speaker.name, speaker.place.name, info.name, state)
        assertTrue(action.effectivity() in -2..-1)
        agenda.persuasiveness = agenda.passThreshold - 1
        action.execute()
        assertTrue(meeting.agendas.any { it === agenda })
        assertEquals(0, meeting.currentAttention)
    }

    @Test
    fun rejectingAnInterestingAgendaAddsAllThreeAttentionPoints() = withAttentionFixture { state ->
        val meeting = state.player.currentMeeting!!
        val speaker = state.characters.getValue(meeting.currentSpeaker!!)
        val candidate = meeting.currentCharacters.first { it != speaker.name }
        val agenda = MeetingAgenda(AgendaType.DENOUNCE, speaker.name, hashMapOf("character" to candidate))
        meeting.agendas.clear()
        meeting.agendas.add(agenda)
        meeting.setCurrentAgenda(agenda)
        meeting.currentAttention = 0
        val info = Information(
            creationTime = state.time,
            type = InformationType.ACTION,
            tgtTime = state.time,
            tgtPlace = meeting.place,
            tgtCharacter = candidate,
            action = Repair(candidate, meeting.place, "test-apparatus")
        ).apply { knownTo.add(speaker.name) }
        state.addInformation(info)
        val action = AddInfo(speaker.name, speaker.place.name, info.name, state)
        assertTrue(action.effectivity() < 0)
        action.execute()
        assertEquals(3, meeting.currentAttention)
        assertTrue(meeting.ignoredAgendas.any { it == agenda })
    }

    @Test
    fun supportingABoringAgendaLowersAttentionAfterComputingEffectivity() = withAttentionFixture { state ->
        val meeting = state.player.currentMeeting!!
        val agenda = meeting.currentAgenda!!
        val speaker = state.characters.getValue(meeting.currentSpeaker!!)
        assertEquals(AgendaType.REQUEST, agenda.type)
        meeting.currentAttention = 4
        val entry = state.informations.entries.first { (key, info) ->
            speaker.name in info.knownTo && key !in agenda.informationKeys &&
                agenda.effectivity(state, meeting, info, speaker).first > 0
        }
        val action = AddInfo(speaker.name, speaker.place.name, entry.key, state)
        val preview = action.effectivity()
        action.execute()
        assertEquals(3, meeting.currentAttention)
        assertEquals(preview, meeting.informationEffectivities[entry.key])
    }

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
