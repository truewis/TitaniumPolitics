package com.titaniumPolitics.game.core

import com.titaniumPolitics.game.core.gameActions.PrepareInfo
import com.titaniumPolitics.game.core.gameActions.Wait
import com.titaniumPolitics.game.debugTools.Logger
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.Collections
import java.util.Comparator
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class BackgroundAgentInferenceTest {
    @Test
    fun inferenceCopyPreservesLiveValuesWithoutSharingMutableObjects() = withInitializedGameState { state ->
        val place = state.places.values.first { it.apparatuses.isNotEmpty() }
        val apparatus = place.apparatuses.first()
        apparatus.plannedWorker = apparatus.idealWorker + 3
        val originalResources = place.resources["ration"]

        val copy = state.copyForAgentInference()

        assertNotSame(state, copy)
        assertNotSame(place, copy.places[place.name])
        assertEquals(apparatus.plannedWorker, copy.places[place.name]!!.apparatuses.first().plannedWorker)
        assertSame(copy, copy.places[place.name]!!.parent)
        assertSame(copy, copy.characters[state.playerName]!!.parent)
        assertSame(copy, copy.parties.values.first().parent)
        copy.places[place.name]!!.resources["ration"] = originalResources + 1
        assertEquals(originalResources, place.resources["ration"])
    }

    @Test
    fun consumesBackgroundDecisionAndCommitsItsAgentState() = withInitializedGameState { state ->
        val characterName = eligibleCharacter(state)
        val originalAgent = state.nonPlayerAgents[characterName]
        val inference = BackgroundAgentInference(workerCount = 1)

        try {
            inference.schedule(state)
            var synchronousCalls = 0
            val action = inference.chooseAction(state, characterName) {
                synchronousCalls++
                Wait(characterName, state.characters[characterName]!!.place.name)
            }

            assertEquals(0, synchronousCalls)
            assertSame(state, action.parent)
            assertTrue(action.isValid())
            assertNotSame(originalAgent, state.nonPlayerAgents[characterName])
        } finally {
            inference.close()
        }
    }

    @Test
    fun schedulesPreviouslySlowerCharactersFirst() = withInitializedGameState { state ->
        val selectedNames = state.characters.values
            .filter {
                it.name != state.playerName &&
                    it.alive &&
                    it.health > 0.0 &&
                    it.frozen <= 1 &&
                    it.currentMeeting == null &&
                    state.nonPlayerAgents[it.name] != null
            }
            .take(2)
            .map { it.name }
        assertEquals(2, selectedNames.size)
        state.characters.values
            .filterNot { it.name in selectedNames }
            .forEach { it.health = 0.0 }

        val inferenceOrder = Collections.synchronizedList(mutableListOf<String>())
        val inference = BackgroundAgentInference(workerCount = 1) { snapshot, name ->
            inferenceOrder += name
            Thread.sleep(if (name == selectedNames[0]) 5L else 100L)
            Wait(name, snapshot.characters[name]!!.place.name).apply { injectParent(snapshot) }
        }

        try {
            inference.schedule(state)
            selectedNames.forEach { name ->
                inference.chooseAction(state, name) {
                    error("Expected a background decision for $name")
                }
            }

            inferenceOrder.clear()
            inference.schedule(state)
            selectedNames.forEach { name ->
                inference.chooseAction(state, name) {
                    error("Expected a background decision for $name")
                }
            }

            assertEquals(listOf(selectedNames[1], selectedNames[0]), inferenceOrder.toList())
        } finally {
            inference.close()
        }
    }

    @Test
    fun recomputesWhenBackgroundActionIsInvalidAgainstLiveState() = withInitializedGameState { state ->
        val characterName = eligibleCharacter(state)
        val character = state.characters[characterName]!!
        val info = Information(
            author = characterName,
            creationTime = state.time,
            type = InformationType.RESOURCES,
            tgtTime = state.time,
            tgtPlace = character.place.name
        ).apply {
            knownTo += characterName
        }
        state.addInformation(info)
        val informationKey = AtomicReference<String>()
        val inferenceStarted = CountDownLatch(1)
        val originalAgent = state.nonPlayerAgents[characterName]
        val inference = BackgroundAgentInference(workerCount = 1) { snapshot, name ->
            val key = snapshot.informations.keys.first { it == info.name && name in snapshot.informations[it]!!.knownTo }
            informationKey.set(key)
            inferenceStarted.countDown()
            PrepareInfo(name, "home_$name", snapshot).apply {
                newSetOfPrepInfoKeys += key
            }
        }

        try {
            inference.schedule(state)
            assertTrue(inferenceStarted.await(5, TimeUnit.SECONDS))
            state.informations[informationKey.get()]!!.knownTo.remove(characterName)
            var synchronousCalls = 0
            val fallback = Wait(characterName, character.place.name).apply { injectParent(state) }

            val action = inference.chooseAction(state, characterName) {
                synchronousCalls++
                fallback
            }

            assertSame(fallback, action)
            assertEquals(1, synchronousCalls)
            assertSame(originalAgent, state.nonPlayerAgents[characterName])
        } finally {
            inference.close()
        }
    }

    @Test
    fun meetingCharacterUsesSynchronousInference() = withInitializedGameState { state ->
        val characterName = eligibleCharacter(state)
        val character = state.characters[characterName]!!
        val meeting = Meeting(
            time = state.time,
            type = Meeting.MeetingType.TALK,
            scheduledCharacters = hashSetOf(characterName),
            place = character.place.name,
            currentCharacters = hashSetOf(characterName)
        )
        state.addOngoingMeeting(meeting)
        val inferenceCalls = AtomicInteger()
        val inference = BackgroundAgentInference(workerCount = 1) { snapshot, name ->
            if (name == characterName) inferenceCalls.incrementAndGet()
            Wait(name, snapshot.characters[name]!!.place.name).apply { injectParent(snapshot) }
        }

        try {
            inference.schedule(state)
            var synchronousCalls = 0
            val action = inference.chooseAction(state, characterName) {
                synchronousCalls++
                Wait(characterName, character.place.name)
            }

            assertEquals(0, inferenceCalls.get())
            assertEquals(1, synchronousCalls)
            assertTrue(action is Wait)
        } finally {
            inference.close()
            state.removeOngoingMeeting(meeting.ID)
        }
    }

    private fun eligibleCharacter(state: GameState): String =
        state.characters.values.first {
            it.name != state.playerName &&
                it.alive &&
                it.health > 0.0 &&
                it.frozen <= 1 &&
                it.currentMeeting == null &&
                state.nonPlayerAgents[it.name] != null
        }.name

    private fun withInitializedGameState(test: (GameState) -> Unit) {
        val workingDirectory = Files.createTempDirectory("background-agent-inference-test")
        var state: GameState? = null
        CharacterGenerator.generatedNames.clear()
        try {
            val initializedState = Json.decodeFromString(
                GameState.serializer(),
                File("../assets/json/init.json").readText()
            )
            state = initializedState
            initializedState.workingDirectory = workingDirectory.toString()
            Logger.gState = initializedState
            Logger.init()
            ReadOnly.setLocale(Locale.ENGLISH)
            initializedState.initialize()
            test(initializedState)
        } finally {
            try {
                state?.destroy()
            } finally {
                CharacterGenerator.generatedNames.clear()
                Files.walk(workingDirectory).use { paths ->
                    paths.sorted(Comparator.reverseOrder<Path>())
                        .forEach { Files.deleteIfExists(it) }
                }
            }
        }
    }
}
