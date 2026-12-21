package com.titaniumPolitics.game

import com.badlogic.gdx.ApplicationAdapter
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.assets.AssetManager
import com.badlogic.gdx.assets.loaders.SkinLoader
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator
import com.badlogic.gdx.scenes.scene2d.Stage
import com.badlogic.gdx.scenes.scene2d.ui.Skin
import com.badlogic.gdx.utils.I18NBundle
import com.badlogic.gdx.utils.ObjectMap
import com.badlogic.gdx.utils.ScreenUtils
import com.titaniumPolitics.game.core.GameEngine
import com.titaniumPolitics.game.core.GameState
import com.titaniumPolitics.game.core.Meeting
import com.titaniumPolitics.game.core.NonPlayerAgent
import com.titaniumPolitics.game.core.DowntimeTalkInstrumentation
import com.titaniumPolitics.game.core.ENABLE_HEADLESS_PERFORMANCE_PROFILING
import com.titaniumPolitics.game.core.PrivateMeetingAgendaPlannerInstrumentation
import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.core.ReadOnly.const
import com.titaniumPolitics.game.core.RequestInstrumentation
import com.titaniumPolitics.game.core.gameActions.AddInfo
import com.titaniumPolitics.game.debugTools.Logger
import com.titaniumPolitics.game.ui.CapsuleStage
import com.titaniumPolitics.game.ui.MainMenu
import kotlinx.serialization.json.Json
import ktx.scene2d.Scene2DSkin
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class TestEntryClass : ApplicationAdapter() {

    private data class MeetingProgress(
        var informationAdditions: Int = 0,
        var hadAgendaPass: Boolean = false
    )

    private data class CompletedMeeting(
        val type: Meeting.MeetingType,
        val informationAdditions: Int,
        val hadAgendaPass: Boolean
    )

    lateinit var gState: GameState
    val directory = "data" + Calendar.getInstance().time.toString("YYYYMMdd_HHmmss")
    private val meetingProgress = hashMapOf<String, MeetingProgress>()
    private val completedMeetings = arrayListOf<CompletedMeeting>()

    override fun create() {
        runFor2Days()
    }

    private fun Date.toString(format: String, locale: Locale = Locale.getDefault()): String {
        val formatter = SimpleDateFormat(format, locale)
        return formatter.format(this)
    }

    fun runFor2Days() {
        println("Working Directory = " + System.getProperty("user.dir"))
        RequestInstrumentation.start()
        DowntimeTalkInstrumentation.start()
        PrivateMeetingAgendaPlannerInstrumentation.start()
        gState = Json.Default.decodeFromString(
            GameState.serializer(), File("../assets/json/init.json").readText()
        ).also {
            //To run tests, control the player character with an agent.
            it.workingDirectory = directory
            it.nonPlayerAgents[it.playerName] = NonPlayerAgent()
            println("Loading complete.")
            Logger.gState = it
            Logger.init()
            ReadOnly.setLocale(Locale.KOREAN)
            it.initialize()
        }
        val fNameInit = "$directory/dataInit.json"
        gState.dump(fNameInit)
        gState.onStart.forEach { it() }
        val engine = GameEngine(gState)
        observeMeetingOutcomes(gState)
        val firstPhaseElapsed = engine.runUntil(2)
        if (ENABLE_HEADLESS_PERFORMANCE_PROFILING) {
            engine.printInferenceDecisionTimingReport("days-0-to-2", firstPhaseElapsed)
        }

        val fName = gState.dump()
        gState = Json.decodeFromString(
            GameState.serializer(),
            File(fName).readText()
        ).also {
            it.injectDependency()
            Logger.gState = it
            Logger.write("Reloading test complete.", Logger.LogLevel.INFO)
        }
        val engine2 = GameEngine(gState)
        observeMeetingOutcomes(gState)
        val secondPhaseElapsed = engine2.runUntil(5)
        if (ENABLE_HEADLESS_PERFORMANCE_PROFILING) {
            engine2.printInferenceDecisionTimingReport("days-2-to-5", secondPhaseElapsed)
        }
        reportMeetingOutcomes()
        RequestInstrumentation.writeReport(File(gState.workingDirectory))
        DowntimeTalkInstrumentation.writeReport(File(gState.workingDirectory))
        PrivateMeetingAgendaPlannerInstrumentation.writeReport(File(gState.workingDirectory))
        Gdx.app.exit()
    }

    private fun meetingMetricKey(meeting: Meeting): String =
        listOf(
            meeting.type.name,
            meeting.involvedParty.orEmpty(),
            meeting.time.toString(),
            meeting.place,
            meeting.scheduledCharacters.sorted().joinToString(",")
        ).joinToString("|")

    private fun observeMeetingOutcomes(state: GameState) {
        fun observe(meeting: Meeting) {
            val key = meetingMetricKey(meeting)
            val progress = meetingProgress.getOrPut(key) { MeetingProgress() }
            meeting.onMeetingEnded += {
                progress.hadAgendaPass = progress.hadAgendaPass || meeting.passedAgendas.isNotEmpty()
                completedMeetings += CompletedMeeting(
                    meeting.type,
                    progress.informationAdditions,
                    progress.hadAgendaPass
                )
                meetingProgress.remove(key)
            }
        }

        state.ongoingMeetings.values.forEach(::observe)
        state.onAddOngoingMeeting += ::observe
        state.onMeetingAction += { action ->
            state.ongoingMeetings.values.firstOrNull {
                action.sbjCharacter in it.currentCharacters
            }?.let { meeting ->
                val progress = meetingProgress.getOrPut(meetingMetricKey(meeting)) { MeetingProgress() }
                if (action is AddInfo) progress.informationAdditions++
                if (meeting.passedAgendas.isNotEmpty()) progress.hadAgendaPass = true
            }
        }
    }

    private fun reportMeetingOutcomes() {
        val total = completedMeetings.size
        if (total == 0) {
            println("Meeting metrics: no completed meetings.")
            return
        }

        val informationAdditions = completedMeetings.sumOf { it.informationAdditions }
        val meetingsWithInformation = completedMeetings.count { it.informationAdditions > 0 }
        val meetingsWithoutPassedAgendas = completedMeetings.count { !it.hadAgendaPass }
        println(
            "Meeting metrics: completed=$total, AddInfoActions=$informationAdditions, " +
                "meetingsWithInformation=$meetingsWithInformation " +
                "(${100.0 * meetingsWithInformation / total}%), " +
                "averageAddInfoActionsPerMeeting=${informationAdditions.toDouble() / total}, " +
                "meetingsWithoutAgendaPassing=$meetingsWithoutPassedAgendas " +
                "(${100.0 * meetingsWithoutPassedAgendas / total}%)."
        )
        completedMeetings.groupBy { it.type }.forEach { (type, meetings) ->
            val noPass = meetings.count { !it.hadAgendaPass }
            println(
                "Meeting metrics [$type]: completed=${meetings.size}, " +
                    "AddInfoActions=${meetings.sumOf { it.informationAdditions }}, " +
                    "withoutAgendaPassing=$noPass (${100.0 * noPass / meetings.size}%)."
            )
        }
    }

    fun GameEngine.runUntilElection() {
        //Start the game.
        Logger.write("Game started. Time: ${gameState.time}. Starting main loop.", Logger.LogLevel.INFO)
        //Main loop
        while (gameState.ongoingMeetings.none { it.value.type == Meeting.MeetingType.DIVISION_LEADER_ELECTION }) {
            gameLoop()
            gameState.debug()
            if (gameState.time % 1440 == 0)
                gState.dump(directory + "/data" + gState.time + ".json")
        }
    }

    fun GameEngine.runUntil(days: Int): Long {
        val runStarted = if (ENABLE_HEADLESS_PERFORMANCE_PROFILING) System.nanoTime() else 0L
        //Start the game.
        Logger.write("Game started. Time: ${gameState.time}. Starting main loop.", Logger.LogLevel.INFO)
        //Main loop
        while (gameState.time < days * const("lengthOfDay")) {
            gameLoop()
            gameState.debug()
            if (gameState.time % 1440 == 0)
                gState.dump(directory + "/data" + gState.time + ".json")
        }
        if (ENABLE_HEADLESS_PERFORMANCE_PROFILING) {
            val elapsed = System.nanoTime() - runStarted
            println("HEADLESS_RUN_UNTIL days=$days elapsedMs=${elapsed / 1_000_000.0}")
            return elapsed
        }
        return 0L
    }

    val missedMeetings = hashSetOf<String>()
    fun GameState.debug() {
        characters.forEach {
            it.value.health += 10 //For testing purposes, increase health of all characters by 10.
        }

        //If there are characters with zero will, print their names.
        val zeroWillCharacters = characters.filter { it.value.will <= 0.0 }
        if (zeroWillCharacters.isNotEmpty()) {
//            Logger.write(
//                "Characters with zero will: ${zeroWillCharacters.keys.joinToString(", ")}",
//                Logger.LogLevel.INFO
//            )
        }

        if (time % 60 == 0 && hour == 12)
            if (!characters.filter {
                    it.value.history.last().split(";")[0] == "sleep"
                }.keys.isEmpty()) {
                Logger.write("////////////////////////////////////////////////", Logger.LogLevel.INFO)
                characters.filter { it.value.history.last().split(";")[0] == "sleep" }
                    .forEach {
                        Logger.write(
                            "${it.key} is still asleep at noon: health:${it.value.health}, will:${it.value.will}, hunger:${it.value.hunger}, thirst:${it.value.thirst}",
                            Logger.LogLevel.INFO
                        )
                    }
                Logger.write("////////////////////////////////////////////////", Logger.LogLevel.INFO)
            }

        if (time % 60 == 0) {
            val suffocating = activeCharacters.filter { entry ->
                entry.value.place.gasPressure("oxygen") < const("CriticalOxygenPressure") || entry.value.place.gasPressure(
                    "carbonDioxide"
                ) / entry.value.place.gasPressure(
                    "oxygen"
                ) > const("CriticalCarbonDioxideRatio")
            }.keys
            if (!suffocating.isEmpty()) {
                Logger.write("!suffocating!:${suffocating}", Logger.LogLevel.CONDITION_VERBOSE)

            }
            val hot = activeCharacters.filter { entry ->
                entry.value.place.temperature - 300 /*[K]*/ !in -const("TemperatureDifferenceTolerance")..const("TemperatureDifferenceTolerance")
            }.keys

            //If temperature is extreme, take damage.
            if (!hot.isEmpty()
            ) {
//
                Logger.write("!under extreme temperature!:${hot}", Logger.LogLevel.CONDITION_VERBOSE)
            }

            val places = suffocating.map { gState.characters[it]!!.place.name }.toSet() +
                hot.map { gState.characters[it]!!.place.name }.toSet()
            if (places.isNotEmpty()) {
                Logger.write(
                    "Characters in places with extreme conditions: ${places.joinToString(", ")}",
                    Logger.LogLevel.CONDITION_VERBOSE
                )
            }

        }
    }


    override fun dispose() {
        GameEngineThreadHandler.stopEngine()
    }

}
