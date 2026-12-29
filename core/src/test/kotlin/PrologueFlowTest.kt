package com.titaniumPolitics.game

import com.titaniumPolitics.game.core.EventSystem
import com.titaniumPolitics.game.core.GameState
import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.core.gameActions.Arrest
import com.titaniumPolitics.game.debugTools.Logger
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.nio.file.Files
import java.util.Locale

class PrologueFlowTest {
    private fun loadState(): GameState {
        val workDir = Files.createTempDirectory("prologue-flow-test").toString()
        return Json.decodeFromString(
            GameState.serializer(),
            File("../assets/json/init.json").readText()
        ).also {
            it.workingDirectory = workDir
            Logger.gState = it
            Logger.init()
            ReadOnly.setLocale(Locale.ENGLISH)
            it.initialize()
        }
    }

    @Test
    fun prologueMovesRuiToAccidentSiteNotRescueStation() {
        val state = loadState()

        // First tick executes Event_PrologueAlinaAccident.
        state.time += 1
        assertEquals("outerBarrierEast", state.characters["Rui"]!!.place.name)

        // Subsequent prologue steps do not auto-transport Rui to rescue stations.
        repeat(30) { state.time += 1 }
        assertFalse(state.characters["Rui"]!!.place.name.startsWith("rescueStation"))
    }

    @Test
    fun prologueCtrlerCallRegistersYuhoaArrestRequestAndPlaysDialogueOnCompletion() {
        val state = loadState()
        val dialogues = mutableListOf<String>()
        val listener: (String) -> Unit = { dialogues += it }
        EventSystem.onPlayDialogue += listener
        try {
            state.time += 1 // Prologue accident starts.
            state.player.forceMoveToPlace("squareSouth")
            state.time += 1 // PrologueCtrlerCall should register the arrest request.

            val arrestRequest = state.requests.values.single {
                it.origin == "event.PrologueCtrlerCall.arrest"
            }
            val action = arrestRequest.action as Arrest
            assertEquals("Yuhoa", action.sbjCharacter)
            assertEquals(state.playerName, action.who)
            assertEquals("safetyHeadquarters", action.destinationPlace)

            arrestRequest.completed = true
            state.time += 1 // Prologue dialogue and follow-up event should trigger now.
            assertTrue("Prologue1" in dialogues)
            state.player.forceMoveToPlace("safetyHeadquarters")
            state.time += 1
            assertTrue("Prologue2" in dialogues)
        } finally {
            EventSystem.onPlayDialogue.remove(listener)
        }
    }

    @Test
    fun arrestToSafetyHeadquartersSetsUnderArrestBlockForPlayerDuration() {
        val state = loadState()
        state.player.forceMoveToPlace("squareSouth")
        state.characters["Yuhoa"]!!.forceMoveToPlace("squareSouth")
        val distance = state.places["squareSouth"]!!.distanceTo("safetyHeadquarters") ?: 1
        val expectedDuration = ReadOnly.constInt("MoveDuration") * distance

        Arrest(
            sbjCharacter = "Yuhoa",
            tgtPlace = "squareSouth",
            who = state.playerName,
            destinationPlace = "safetyHeadquarters"
        ).apply {
            injectParent(state)
            execute()
        }

        assertEquals("safetyHeadquarters", state.player.place.name)
        assertEquals("safetyHeadquarters", state.characters["Yuhoa"]!!.place.name)
        assertEquals("UnderArrest", state.playerBlockingStatus)
        assertEquals(state.time + expectedDuration, state.playerBlockingUntilTime)
        assertTrue(state.player.frozen >= expectedDuration)
        assertTrue(state.characters["Yuhoa"]!!.frozen >= expectedDuration)
    }
}
