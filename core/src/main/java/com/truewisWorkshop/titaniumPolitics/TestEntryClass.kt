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

class TestEntryClass @JvmOverloads constructor(private val simulationDays: Int = 5) : ApplicationAdapter() {

    init {
        require(simulationDays >= 2) { "Headless simulation must run for at least two days." }
    }

    private data class MeetingProgress(
        var informationAdditions: Int = 0,
        var hadAgendaPass: Boolean = false
    )

    private data class CompletedMeeting(
        val type: Meeting.MeetingType,
        val informationAdditions: Int,
        val hadAgendaPass: Boolean
    )

    private data class AdHominemCounts(
        var supported: Int = 0,
        var refuted: Int = 0,
        var unclassified: Int = 0
    ) {
        val total: Int get() = supported + refuted + unclassified
    }

    lateinit var gState: GameState
    val directory = File(
        "../saves/runs/" + (if (simulationDays == 5) "data" else "data${simulationDays}days_") +
            Calendar.getInstance().time.toString("YYYYMMdd_HHmmss")
    ).path
    private val meetingProgress = hashMapOf<String, MeetingProgress>()
    private val completedMeetings = arrayListOf<CompletedMeeting>()
    private var totalAddInfoActions = 0
    private val adHominemByMeetingType = hashMapOf<Meeting.MeetingType, AdHominemCounts>()

    override fun create() {
        runSimulation()
    }

    private fun Date.toString(format: String, locale: Locale = Locale.getDefault()): String {
        val formatter = SimpleDateFormat(format, locale)
        return formatter.format(this)
    }

    private fun runSimulation() {
        println("Working Directory = " + System.getProperty("user.dir"))
        check(File(directory).mkdirs() || File(directory).isDirectory) {
            "Could not create headless run directory: ${File(directory).absolutePath}"
        }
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
        File(gState.workingDirectory, "addInfoActions.tsv").writeText(
            "time\tmeetingType\tspeaker\tinfoKey\tisAdHominem\tdirection\n"
        )
        gState.onStart.forEach { it() }
        traceTrades()
        val engine = GameEngine(gState)
        observeMeetingOutcomes(gState)
        val firstPhaseElapsed = engine.runUntil(2)
        if (ENABLE_HEADLESS_PERFORMANCE_PROFILING) {
            engine.printInferenceDecisionTimingReport("days-0-to-2", firstPhaseElapsed)
        }

        val fName = gState.dump()
        gState = com.titaniumPolitics.game.core.GameSaveStorage.decodeSavedGame(File(fName).readText()).also {
            it.injectDependency()
            Logger.gState = it
            Logger.write("Reloading test complete.", Logger.LogLevel.INFO)
        }
        val engine2 = GameEngine(gState)
        observeMeetingOutcomes(gState)
        val secondPhaseElapsed = engine2.runUntil(simulationDays)
        if (ENABLE_HEADLESS_PERFORMANCE_PROFILING) {
            engine2.printInferenceDecisionTimingReport("days-2-to-$simulationDays", secondPhaseElapsed)
        }
        reportMeetingOutcomes()
        reportAdHominemMetrics()
        RequestInstrumentation.writeReport(File(gState.workingDirectory))
        DowntimeTalkInstrumentation.writeReport(File(gState.workingDirectory))
        PrivateMeetingAgendaPlannerInstrumentation.writeReport(File(gState.workingDirectory))
        println("HEADLESS_COMPLETE days=$simulationDays time=${gState.time} directory=${File(directory).absolutePath}")
        Gdx.app.exit()
    }

    private fun traceTrades() {
        val trace = File(directory, "trade_trace.tsv")
        trace.writeText("time\tevent\tactor\tmeeting\tdetail\n")
        val seen = hashSetOf<String>()
        fun write(event: String, actor: String, detail: String) = trace.appendText(
            "${gState.time}\t$event\t$actor\t${gState.characters[actor]?.currentMeeting?.ID.orEmpty()}\t$detail\n"
        )
        GameEngine.onBeforeNonPlayerCharacterAction += { action ->
            val actor = action.sbjCharacter
            val routines = (gState.nonPlayerAgents[actor] as? NonPlayerAgent)?.routines.orEmpty()
            routines.filterIsInstance<com.titaniumPolitics.game.core.NPCRoutines.BuyRoutine>().forEach {
                if (seen.add(it.ID)) write(
                    "buy_seen", actor,
                    "${it.buyResource}|${it.buyAmount}|${runCatching { it.tradeCharacter }.getOrNull()}"
                )
            }
            action.speechKey?.let { write(it, actor, action.javaClass.simpleName) }
            gState.requests.values.filter {
                it.origin.startsWith("routine.BuyRoutine.") && it.isPendingFor(actor)
            }.forEach {
                val window = when {
                    it.matchesExecutionTime(gState.time, ReadOnly.constInt("CommandExecuteTolerance")) -> "open"
                    gState.time > (it.executeTime ?: Int.MAX_VALUE) -> "closed"
                    else -> return@forEach
                }
                val trust = it.issuedBy.sumOf { by -> gState.getMutuality(actor, by) } / it.issuedBy.size
                val gate = "window=$window|trusted=${trust > it.difficulty(gState)}" +
                    "|stock=${it.hasShipmentStock(actor, gState)}|atPlace=${action.tgtPlace == it.action.tgtPlace}"
                if (seen.add("${it.name}|$gate")) write(
                    "gate", actor,
                    "${it.name}|$gate|trust=$trust|difficulty=${it.difficulty(gState)}|due=${it.executeTime}|" +
                        "work=${routines.any { r -> r is com.titaniumPolitics.game.core.NPCRoutines.WorkRoutine }}"
                )
            }
            if (action.speechKey == "Trade-AskCounteroffer") {
                action.sbjCharacter.let { buyer ->
                    gState.characters[buyer]!!.currentMeeting?.agendas
                        ?.mapNotNull { it.attachedRequest }
                        ?.filter { it.origin == "routine.BuyRoutine.private_trade" && buyer in it.issuedBy }
                        ?.forEach {
                            val seller = it.issuedTo.single()
                            val character = gState.characters[seller]!!
                            val goods = gState.characters[buyer]!!.resources.filter { r -> r.key != "energy" }
                            write(
                                "valuation", seller,
                                "ask=${-character.actionValue(it.action)}|buyerGoods=${character.itemValue(goods)}" +
                                    "|goods=${goods.toHashMap()}|sellerStock=${character.resources["ration"]}" +
                                    "|difficulty=${it.difficulty(gState)}|trust=${gState.getMutuality(seller, buyer)}"
                            )
                        }
                }
            }
            when (action) {
                is com.titaniumPolitics.game.core.gameActions.Talk -> if (routines.any {
                        it is com.titaniumPolitics.game.core.NPCRoutines.AttendPrivateMeetingRoutine &&
                            it.toWho == action.who &&
                            it.agenda?.attachedRequest?.origin?.startsWith("routine.BuyRoutine.") == true
                    }
                ) write("talk", actor, action.who)

                is com.titaniumPolitics.game.core.gameActions.NewAgenda -> action.agenda.attachedRequest
                    ?.takeIf { it.origin.startsWith("routine.BuyRoutine.") }?.let {
                        val transfer = it.action as? com.titaniumPolitics.game.core.gameActions.UnofficialResourceTransfer
                        write(
                            "propose", actor,
                            "${it.origin}|${it.issuedTo}|${transfer?.resources?.toHashMap() ?: it.action}"
                        )
                    }

                is AddInfo -> action.agenda.attachedRequest
                    ?.takeIf { it.origin.startsWith("routine.BuyRoutine.") }?.let {
                        write("support", actor, "${it.origin}|before=${action.agenda.persuasiveness}")
                    }

                is com.titaniumPolitics.game.core.gameActions.UnofficialResourceTransfer -> write(
                    "transfer", actor,
                    "${action.requestName}|${action.toWhere}|${action.resources.toHashMap()}"
                )

                else -> Unit
            }
        }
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
                if (action is AddInfo) {
                    progress.informationAdditions++
                    totalAddInfoActions++
                    val isAdHominem = action.effectivityReason.contains("AdHominem")
                    val direction = when {
                        action.effectivityReason.endsWith("-positive") -> "support"
                        action.effectivityReason.endsWith("-negative") -> "refute"
                        else -> "unclassified"
                    }
                    File(state.workingDirectory, "addInfoActions.tsv").appendText(
                        "${state.time}\t${meeting.type.name}\t${action.sbjCharacter}\t${action.infoKey}\t" +
                            "$isAdHominem\t$direction\n"
                    )
                    if (isAdHominem) {
                        val counts = adHominemByMeetingType.getOrPut(meeting.type) { AdHominemCounts() }
                        when {
                            direction == "support" -> counts.supported++
                            direction == "refute" -> counts.refuted++
                            else -> counts.unclassified++
                        }
                    }
                }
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

    private fun reportAdHominemMetrics() {
        val counts = adHominemByMeetingType.values
        val totalAdHominem = counts.sumOf { it.total }
        val supported = counts.sumOf { it.supported }
        val refuted = counts.sumOf { it.refuted }
        val unclassified = counts.sumOf { it.unclassified }
        val shareOfAddInfo = if (totalAddInfoActions == 0) 0.0
        else 100.0 * totalAdHominem / totalAddInfoActions
        val simulatedDays = gState.time / const("lengthOfDay")
        val perDay = if (simulatedDays == 0.0) 0.0 else totalAdHominem / simulatedDays
        val report = buildString {
            appendLine(
                "Ad hominem metrics: arguments=$totalAdHominem, AddInfoActions=$totalAddInfoActions, " +
                    "shareOfAddInfo=${shareOfAddInfo}%, supported=$supported, refuted=$refuted, " +
                    "unclassified=$unclassified, perSimulatedDay=$perDay."
            )
            adHominemByMeetingType.toSortedMap().forEach { (type, typeCounts) ->
                appendLine(
                    "Ad hominem metrics [$type]: total=${typeCounts.total}, " +
                        "supported=${typeCounts.supported}, refuted=${typeCounts.refuted}, " +
                        "unclassified=${typeCounts.unclassified}."
                )
            }
        }
        println(report)
        File(gState.workingDirectory, "adHominemMetrics.txt").writeText(report)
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
