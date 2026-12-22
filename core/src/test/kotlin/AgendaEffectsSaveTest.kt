package com.titaniumPolitics.game

import com.titaniumPolitics.game.core.GameState
import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.core.gameActions.AddInfo
import com.titaniumPolitics.game.debugTools.Logger
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.util.Locale

class AgendaEffectsSaveTest {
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
            val state = Json.decodeFromString(
                GameState.serializer(),
                File("../saves/fixtures/saveAgendaEffects.json").readText()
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

            val presentedKeys = meeting.agendas.flatMap { it.informationKeys }.toSet()
            val availableInfo = state.informations.filter { (key, info) ->
                key in speaker.preparedInfoKeys &&
                        state.playerName in info.knownTo &&
                        key !in presentedKeys &&
                        agenda.effectivity(state, meeting, info, speaker).first != 0.0
            }
            val effectivities = availableInfo.map { (key, info) ->
                assertTrue(AddInfo(speaker.name, speaker.place.name, key, state).isValid())
                agenda.effectivity(state, meeting, info, speaker).first
            }

            assertTrue(effectivities.any { it > 0.0 }, "Expected available evidence supporting the agenda")
            assertTrue(effectivities.any { it < 0.0 }, "Expected available evidence attacking the agenda")

            val evidence = availableInfo.entries.first()
            evidence.value.life *= 0.01
            AddInfo(speaker.name, speaker.place.name, evidence.key, state).execute()
            assertEquals(speaker.name, meeting.informationPresenters[evidence.key])
            val restoredMeeting = Json.decodeFromString(
                com.titaniumPolitics.game.core.Meeting.serializer(),
                Json.encodeToString(com.titaniumPolitics.game.core.Meeting.serializer(), meeting)
            )
            assertEquals(speaker.name, restoredMeeting.informationPresenters[evidence.key])
        } finally {
            gameState?.destroy() ?: Logger.close()
        }
    }
}
