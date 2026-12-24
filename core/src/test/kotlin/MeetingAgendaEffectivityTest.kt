package com.titaniumPolitics.game

import com.titaniumPolitics.game.core.*
import com.titaniumPolitics.game.core.NPCRoutines.RepairApparatusRoutine
import com.titaniumPolitics.game.core.NPCRoutines.AddInfoToAgendaRoutine
import com.titaniumPolitics.game.core.NPCRoutines.AttendPrivateMeetingRoutine
import com.titaniumPolitics.game.core.NPCRoutines.AttendDivisionBudgetProposalRoutine
import com.titaniumPolitics.game.core.NPCRoutines.AttendDivisionMeetingRoutine
import com.titaniumPolitics.game.core.NPCRoutines.AttendCabinetMeetingRoutine
import com.titaniumPolitics.game.core.NPCRoutines.CollectAgendaEvidenceRoutine
import com.titaniumPolitics.game.core.NPCRoutines.LeadDivisionMeetingRoutine
import com.titaniumPolitics.game.core.NPCRoutines.MoveRoutine
import com.titaniumPolitics.game.core.NPCRoutines.PrepareInfoRoutine
import com.titaniumPolitics.game.core.NPCRoutines.ProjectStaffingRoutine
import com.titaniumPolitics.game.core.NPCRoutines.StartConstructionRoutine
import com.titaniumPolitics.game.core.NPCRoutines.TransferResourceRoutine
import com.titaniumPolitics.game.core.NPCRoutines.TreasurerSupplyPlanner
import com.titaniumPolitics.game.core.NPCRoutines.transferableResourceShortage
import com.titaniumPolitics.game.core.NPCRoutines.WorkRoutine
import com.titaniumPolitics.game.core.gameActions.*
import com.titaniumPolitics.game.debugTools.Logger
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.Comparator
import java.util.Locale
import java.util.Properties

class MeetingAgendaEffectivityTest {
    @Test
    fun generatedMineCargoNetworkConnectsShaftsWithoutWorkers() = withInitializedGameState { state ->
        val mines = state.places.keys.filter {
            it.startsWith("mineVertical") || it.startsWith("mineHorizontal") || it.startsWith("excavationShaft")
        }.sorted()
        assertTrue(mines.size > 1)
        val origin = mines.first()
        mines.drop(1).forEach { destination ->
            val route = state.findOptimalTransportRoute(origin, destination, "ration")
            assertTrue(route != null && route.bottleneckThroughput > 0.0, "No cargo route to $destination")
        }
        val cargo = state.places.values.flatMap { it.apparatuses }.filter {
            it.parameters["autonomousCargo"] == "true"
        }
        assertTrue(cargo.isNotEmpty())
        cargo.forEach {
            it.currentWorker = 0
            assertEquals(it.baseThroughput, it.actualThroughput, 1e-8)
            assertFalse(it.canCarryResource("water"))
            assertFalse(it.canCarryResource("energy"))
        }
        val generatedPipe = state.places.values.flatMap { it.apparatuses }
            .first { it.transportType == "liquidPipe" && it.parameters["autonomousTransport"] == "true" }
        generatedPipe.temperature = 100.0
        assertEquals(generatedPipe.baseThroughput, generatedPipe.actualThroughput, 1e-8)
        generatedPipe.durability = 0.0
        assertEquals(0.0, generatedPipe.actualThroughput, 1e-8)
    }

    @Test
    fun transportRouteMaximizesBottleneckInsteadOfMinimizingHopCost() = withInitializedGameState { state ->
        fun place(name: String, pipe: String? = null): Place = Place().also { place ->
            state.places[name] = place
            place.injectParent(state)
            if (pipe != null) place.apparatuses.add(Apparatus().apply {
                this.name = pipe
                durability = 100.0
                parameters["resourceFilter"] = "oxygen"
            })
        }
        val source = place("routeTestSource")
        val slow = place("routeTestSlow", "gasPipeII")
        val fast = (1..5).map { place("routeTestFast$it", "gasPipeIII") }
        val destination = place("routeTestDestination", "gasPipeIII")
        source.connectedPlaces.addAll(listOf(slow.name, fast.first().name))
        slow.connectedPlaces.add(destination.name)
        fast.zipWithNext().forEach { (from, to) -> from.connectedPlaces.add(to.name) }
        fast.last().connectedPlaces.add(destination.name)

        val route = state.findOptimalTransportRoute(source.name, destination.name, "oxygen")!!
        assertEquals(80.0, route.bottleneckThroughput, 1e-8)
        assertEquals(fast.map { it.name } + destination.name, route.segments.map { it.toPlace })
        fast.first().apparatuses.first().durability = 0.0
        assertEquals(20.0, state.findOptimalTransportRoute(source.name, destination.name, "oxygen")!!.bottleneckThroughput, 1e-8)
    }

    @Test
    fun steamAndLiquidWaterUseDifferentAtmospheresAndTransport() = withInitializedGameState { state ->
        assertTrue("steam" in ReadOnly.gasJson.keys)
        assertFalse("water" in ReadOnly.gasJson.keys)
        val liquidPipe = Apparatus().apply { name = "liquidPipeI"; durability = 100.0 }
        val gasPipe = Apparatus().apply { name = "gasPipeI"; durability = 100.0 }
        val railway = Apparatus().apply { name = "railway"; durability = 100.0 }
        assertTrue(liquidPipe.canCarryResource("water"))
        assertFalse(liquidPipe.canCarryResource("steam"))
        assertTrue(gasPipe.canCarryResource("steam"))
        assertFalse(gasPipe.canCarryResource("water"))
        assertFalse(railway.canCarryResource("water"))
        assertFalse(railway.canCarryResource("steam"))

        val character = state.player
        val place = character.place
        val initialSteam = place.gasResources["steam"]
        val initialWaterGas = place.gasResources["water"]
        character.resources["ration"] = 100.0
        character.resources["water"] = 100.0
        val action = Eat(character.name, place.name, state)
        action.execute()
        assertEquals(initialSteam + 1.68 * action.amount, place.gasResources["steam"], 1e-8)
        assertEquals(initialWaterGas, place.gasResources["water"], 1e-8)
        assertTrue(place.gasPressure("steam").isFinite())
    }

    @Test
    fun condenserAndCorpseRecyclingUseSteamButLiquidProductionRemainsWater() = withInitializedGameState { state ->
        val condenser = Apparatus().apply { name = "waterRecycle"; durability = 100.0 }
        val corpseRecycler = Apparatus().apply { name = "corpseRecycle"; durability = 100.0; currentWorker = 5 }
        assertTrue(condenser.currentAbsorption["steam"] > 0.0)
        assertEquals(0.0, condenser.currentAbsorption["water"], 1e-8)
        assertTrue(condenser.currentProduction["water"] > 0.0)
        assertTrue(corpseRecycler.currentAbsorption["steam"] < 0.0)
        assertEquals(0.0, corpseRecycler.currentAbsorption["water"], 1e-8)

        val place = state.places["recycleFacilityEast"]!!
        place.temperature = 300.0
        place.resources["water"] = 0.0
        place.gasResources["steam"] = 100.0
        condenser.workHourly(place)
        assertEquals(82.0, place.gasResources["steam"], 1e-8)
        assertEquals(18.0, place.resources["water"], 1e-8)
    }

    @Test
    fun repairLaborIsReducedAfterTheMinimumWithoutChangingConstruction() = withInitializedGameState { state ->
        for (materials in listOf(Resources(), Resources("structure" to 100.0))) {
            val construction = EngineeringProject.create(true, state.playerName, materials, 100.0)
            val repair = EngineeringProject.create(false, state.playerName, materials, 100.0)
            val original = if (materials.keys.isEmpty()) 48.0 else construction.requiredManHours
            assertEquals(original, construction.requiredManHours, 1e-8)
            assertEquals(original * 0.1, repair.requiredManHours, 1e-8)
        }
        assertTrue(EngineeringProject.create(true, state.playerName, Resources("structure" to 100.0), 100.0)
            .requiredManHours > 48.0)
    }

    @Test
    fun liquidPipesIncreaseThroughputWithoutSpeedingManualTransfers() = withInitializedGameState { state ->
        val (source, destination, treasurer) = prepareTreasurerSupply(state)
        listOf("liquidPipeI" to 15000.0, "liquidPipeII" to 60000.0, "liquidPipeIII" to 240000.0)
            .forEach { (name, throughput) ->
                val pipe = Apparatus().apply { this.name = name; durability = 100.0 }
                assertEquals(throughput, pipe.baseThroughput, 1e-8)
                assertTrue(pipe.canCarryResource("water"))
                assertTrue(pipe.canCarryResource("cleanWater"))
                assertFalse(pipe.canCarryResource("electronics"))
            }
        source.connectedPlaces.add(destination.name)
        destination.apparatuses.removeIf { it.transportType == "liquidPipe" }
        val pipe = Apparatus().apply {
            name = "liquidPipeI"
            durability = 100.0
        }
        destination.apparatuses.add(pipe)
        val cargo = Resources("water" to 1000.0, "electronics" to 100.0)
        val official = OfficialResourceTransfer(treasurer.name, source.name, destination.name, cargo, state)
        fun expectedOverhead(): Int {
            val water = state.findOptimalTransportRoute(source.name, destination.name, "water")
            val electronics = state.findOptimalTransportRoute(source.name, destination.name, "electronics")
            val waterRate = water?.bottleneckThroughput ?: TransferLimits.manualThroughput
            val electronicsRate = electronics?.bottleneckThroughput ?: TransferLimits.manualThroughput
            return kotlin.math.ceil((1000.0 / waterRate + 100.0 / electronicsRate) * 60.0).toInt()
        }
        val route = state.findOptimalTransportRoute(source.name, destination.name, "water")!!
        assertTrue(route.segments.any { it.methodName == "liquidPipeI" })
        assertEquals(pipe.actualThroughput, route.bottleneckThroughput, 1e-8)
        assertEquals(pipe.actualThroughput,
            state.findOptimalTransportRoute(source.name, destination.name, "cleanWater")!!.bottleneckThroughput, 1e-8)
        assertEquals(expectedOverhead(), official.routeBasedOverhead())
        val travel = source.shortestPathAndTimeTo(destination.name, treasurer.name)?.second ?: 0
        assertEquals(maxOf(expectedOverhead(), travel), official.transferDuration())
        source.connectedPlaces.clear()
        assertNull(state.findOptimalTransportRoute(source.name, destination.name, "water"))
        assertEquals(expectedOverhead(), official.routeBasedOverhead())

        fun unofficial(resources: Resources) = UnofficialResourceTransfer(
            treasurer.name, source.name, destination.name, false, resources, state
        ).logisticsOverhead(10.0)
        assertEquals(6000, unofficial(Resources("water" to 1000.0)))
        assertEquals(6000, unofficial(Resources("electronics" to 1000.0)))
        assertEquals(6600, unofficial(Resources("water" to 1000.0, "electronics" to 100.0)))
        assertEquals(60, unofficial(Resources("water" to 5.0, "electronics" to 5.0)))
    }

    @Test
    fun transfersEnforceTwelveHourLimitAndFitCargo() = withInitializedGameState { state ->
        val (source, destination, treasurer) = prepareTreasurerSupply(state)
        source.connectedPlaces.add(destination.name)
        destination.apparatuses.removeIf { it.isTransportInfrastructure }
        source.resources["electronics"] = 200.0
        val capacity = TransferLimits.manualThroughput
        val atLimit = Resources("electronics" to capacity * 12.0)
        val official = OfficialResourceTransfer(treasurer.name, source.name, destination.name, atLimit, state)
        val unofficial = UnofficialResourceTransfer(treasurer.name, source.name, destination.name, false, atLimit, state)
        assertTrue(official.isValid())
        assertTrue(unofficial.isValid())
        official.resources = Resources("electronics" to capacity * 12.0 + 1.0)
        unofficial.resources = Resources("electronics" to capacity * 12.0 + 1.0)
        assertFalse(official.isValid())
        assertFalse(unofficial.isValid())
        assertEquals(ReadOnly.prop("resourceTransfer-tooLong"), official.invalidReason)
        assertEquals(ReadOnly.prop("resourceTransfer-tooLong"), unofficial.invalidReason)
        official.resources = official.fitWithinLimit()
        unofficial.resources = unofficial.fitWithinLimit()
        assertTrue(official.isValid())
        assertTrue(unofficial.isValid())
        assertTrue(official.resources["electronics"] > 0.0)
        assertTrue(unofficial.resources["electronics"] > 0.0)

        source.resources["ration"] = 200.0
        official.resources = Resources("electronics" to 100.0, "ration" to 100.0)
        official.resources = official.fitWithinLimit()
        assertEquals(official.resources["electronics"], official.resources["ration"], 1e-8)
        assertTrue(official.isValid())
        val durationBeforeMove = official.transferDuration()
        val frozenBeforeMove = treasurer.frozen
        official.execute()
        assertEquals(frozenBeforeMove + durationBeforeMove, treasurer.frozen)

        source.connectedPlaces.clear()
        source.connectedPlaces.add(destination.name)
        source.apparatuses.add(Apparatus().apply {
            name = "manwayII"
            ID = "manwayII_${destination.name}"
            durability = 100.0
        })
        destination.coordinates = Coordinate3D(source.coordinates.x + 10000.0, source.coordinates.y, source.coordinates.z)
        source.clearShortestPathCache()
        unofficial.resources = Resources("electronics" to 1.0)
        assertTrue(source.shortestPathAndTimeTo(destination.name, treasurer.name)!!.second > TransferLimits.maxMinutes)
        assertFalse(unofficial.isValid())
        unofficial.resources = unofficial.fitWithinLimit()
        assertFalse(unofficial.isValid())
    }

    @Test
    fun transferRequestAccumulatesDistinctSharedShipmentsAcrossSerialization() = withInitializedGameState { state ->
        val (source, destination, actor) = prepareTreasurerSupply(state)
        source.resources["electronics"] = 300.0
        val issuer = state.characters.keys.first { it != actor.name }
        var request = Request(
            UnofficialResourceTransfer(actor.name, source.name, destination.name, false, Resources("electronics" to 250.0), state),
            hashSetOf(actor.name), hashSetOf(issuer)
        )
        request.generateName()
        val proofs = arrayListOf<Information>()
        repeat(3) {
            val action = request.actionForShipment(actor.name, source.name, state) as UnofficialResourceTransfer
            val info = Information(actor.name, tgtCharacter = actor.name, tgtTime = state.time, action = action)
            info.knownTo.add(actor.name)
            state.addInformation(info)
            request.onNewInfo(info)
            request.onNewInfo(info)
            proofs.add(info)
            request.refresh(state)
            assertFalse(request.completed)
            request = Json.decodeFromString(Request.serializer(), Json.encodeToString(Request.serializer(), request))
        }
        assertEquals(3, request.shipments.size)
        assertTrue(request.remainingResources()!!.isEmpty())
        assertTrue(request.name in actor.executedRequests)
        assertTrue(request.isProofOfWork(proofs.first()))
        proofs.forEach { it.knownTo.add(issuer) }
        request.refresh(state)
        assertTrue(request.completed)
    }

    @Test
    fun untaggedShipmentIsAssignedToOnlyOneMatchingRequest() = withInitializedGameState { state ->
        val (source, destination, actor) = prepareTreasurerSupply(state)
        val transfer = UnofficialResourceTransfer(
            actor.name, source.name, destination.name, false, Resources("electronics" to 10.0), state
        )
        val requests = List(2) { Request(transfer, hashSetOf(actor.name)) }
        requests.forEach { state.registerRequest(it) }
        state.addInformation(Information(actor.name, tgtCharacter = actor.name, tgtTime = state.time, action = transfer))
        assertEquals(1, requests.sumOf { it.shipments.size })
    }

    @Test
    fun firstRequestedShipmentMustStartByDeadlineButLaterTripsMayContinue() = withInitializedGameState { state ->
        val (source, destination, actor) = prepareTreasurerSupply(state)
        val transfer = UnofficialResourceTransfer(
            actor.name, source.name, destination.name, false, Resources("electronics" to 20.0), state
        )
        val request = Request(transfer, hashSetOf(actor.name), executeTime = 100)
        request.generateName()
        assertTrue(request.matchesExecutionTime(100, 10))
        assertFalse(request.matchesExecutionTime(101, 10))
        val firstShipment = transfer.copy(resources = Resources("electronics" to 10.0))
        firstShipment.requestName = request.name
        request.onNewInfo(Information(actor.name, tgtCharacter = actor.name, tgtTime = 100, action = firstShipment))
        assertTrue(request.matchesExecutionTime(1000, 10))
        assertFalse(request.isExpiredAt(1000, 100))
    }

    private fun prepareTreasurerSupply(state: GameState): Triple<Place, Place, Character> {
        val source = state.places["constructionYardNorth"]!!
        val destination = state.places["constructionYardSouth"]!!
        val treasurer = state.characters[source.workplaceParty!!.treasurer]!!
        treasurer.forceMoveToPlace(source.name)
        treasurer.health = 100.0
        treasurer.hunger = 0.0
        treasurer.thirst = 0.0
        treasurer.reliant = 0
        state.scheduledMeetings.keys.toList().forEach(state::removeScheduledMeeting)
        state.time = source.workHours.first * ReadOnly.IDTH + 61
        state.places.values.forEach { place ->
            place.isAccidentScene = false
            place.resources["electronics"] = 0.0
            place.apparatuses.forEach { app ->
                app.durability = 100.0
                app.currentWorker = 0
                app.plannedWorker = 0
                app.engineeringProject = null
            }
        }
        source.resources["electronics"] = 40.0
        listOf(source, destination).forEach { place ->
            place.apparatuses.first().apply {
                plannedWorker = 1
                engineeringProject = EngineeringProject(
                    construction = true, engineer = treasurer.name,
                    materials = Resources("electronics" to 48.0), requiredManHours = 48.0,
                    targetDurability = 100.0
                )
            }
        }
        return Triple(source, destination, treasurer)
    }

    @Test
    fun characterTransfersRejectEnergyWithoutRejectingOtherResources() = withInitializedGameState { state ->
        val (source, destination, treasurer) = prepareTreasurerSupply(state)
        source.resources["energy"] = 100.0
        treasurer.resources["energy"] = 100.0
        val mixed = Resources("energy" to 10.0, "electronics" to 1.0)
        val official = OfficialResourceTransfer(treasurer.name, source.name, destination.name, mixed, state)
        assertFalse(official.isValid())
        assertEquals(ReadOnly.prop("resourceTransfer-energyDistributed"), official.invalidReason)
        val unofficial = UnofficialResourceTransfer(treasurer.name, source.name, destination.name, false, mixed, state)
        assertFalse(unofficial.isValid())
        assertEquals(ReadOnly.prop("resourceTransfer-energyDistributed"), unofficial.invalidReason)
        assertFalse(UnofficialResourceTransfer(treasurer.name, source.name, destination.name, true, mixed, state).isValid())
        assertTrue(OfficialResourceTransfer(
            treasurer.name, source.name, destination.name, Resources("energy" to 0.0, "electronics" to 1.0), state
        ).isValid())
        assertTrue(UnofficialResourceTransfer(
            treasurer.name, source.name, destination.name, false, Resources("electronics" to 1.0), state
        ).isValid())
    }

    @Test
    fun officialTransfersRequireATravelRouteAndExplainWhy() = withInitializedGameState { state ->
        val (source, _, treasurer) = prepareTreasurerSupply(state)
        val destination = Place().apply { injectParent(state) }
        state.places["isolatedTransferDestination"] = destination
        val action = OfficialResourceTransfer(
            treasurer.name, source.name, destination.name, Resources("electronics" to 1.0), state
        )
        assertFalse(action.isValid())
        assertEquals(ReadOnly.prop("officialResourceTransfer-unreachable"), action.invalidReason)
        destination.isBuildingIn = source.name
        source.connectedPlaces.add(destination.name)
        destination.connectedPlaces.add(source.name)
        treasurer.trait.remove("robot")
        destination.authorizedCharacters.add("someoneElse")
        assertFalse(action.isValid())
        assertEquals(ReadOnly.prop("officialResourceTransfer-unreachable"), action.invalidReason)
        destination.authorizedCharacters.clear()
        assertTrue(action.isValid())
    }

    @Test
    fun pipeNetworkConnectsRemoteConsumersAndSizesSharedSegments() = withInitializedGameState { state ->
        val (source, _, treasurer) = prepareTreasurerSupply(state)
        source.connectedPlaces.clear()
        source.apparatuses.clear()
        fun apparatus(name: String, id: String = name) = Apparatus().apply {
            this.name = name
            ID = id
            durability = 100.0
        }
        source.apparatuses.add(apparatus("electrolysisArray"))
        source.apparatuses.add(apparatus("waterRecycle"))
        source.apparatuses.add(apparatus("manwayI", "manwayI_corridor_pipeTest"))
        source.apparatuses.add(apparatus("manwayI", "manwayI_corridor_pipeHeavy"))
        fun place(name: String): Place = Place().also {
            state.places[name] = it
            it.injectParent(state)
        }
        val trunk = place("corridor_pipeTest")
        val heavyTrunk = place("corridor_pipeHeavy")
        val first = place("pipeTestConsumerA")
        val second = place("pipeTestConsumerB")
        val heavy = place("pipeTestConsumerHeavy")
        val storage = place("pipeTestStorage")
        val blocked = place("pipeTestBlocked")
        storage.apparatuses.add(apparatus("waterStorage"))
        blocked.apparatuses.add(apparatus("co2Recycle"))
        blocked.authorizedCharacters.add("someoneElse")
        treasurer.trait.remove("robot")
        repeat(15) { i ->
            first.apparatuses.add(apparatus("co2Recycle", "first_$i"))
            second.apparatuses.add(apparatus("co2Recycle", "second_$i"))
        }
        repeat(300) { i -> heavy.apparatuses.add(apparatus("co2Recycle", "heavy_$i")) }
        source.connectedPlaces.add(trunk.name)
        source.connectedPlaces.add(heavyTrunk.name)
        trunk.connectedPlaces.addAll(listOf(source.name, first.name, second.name, storage.name, blocked.name))
        heavyTrunk.connectedPlaces.addAll(listOf(source.name, heavy.name))
        first.connectedPlaces.add(trunk.name)
        second.connectedPlaces.add(trunk.name)
        heavy.connectedPlaces.add(heavyTrunk.name)
        storage.connectedPlaces.add(trunk.name)
        blocked.connectedPlaces.add(trunk.name)
        state.places.keys.retainAll(setOf(source.name, trunk.name, heavyTrunk.name, first.name, second.name, heavy.name, storage.name, blocked.name))
        source.clearShortestPathCache()
        assertTrue(source.shortestPathAndTimeTo(first.name, treasurer.name) != null)
        PipeNetworkGenerator.generate(state, mapOf(trunk.name to 10.0, heavyTrunk.name to 10.0), 95.0)
        fun hydrogenPipe(place: Place) = place.apparatuses.single {
            it.transportType == "gasPipe" && it.resourceFilter == "hydrogen"
        }
        assertEquals("gasPipeII", hydrogenPipe(trunk).name)
        assertEquals("gasPipeI", hydrogenPipe(first).name)
        assertEquals("gasPipeI", hydrogenPipe(second).name)
        assertEquals("gasPipeIII", hydrogenPipe(source).name)
        assertEquals("gasPipeIII", hydrogenPipe(heavyTrunk).name)
        assertEquals("gasPipeIII", hydrogenPipe(heavy).name)
        assertTrue(storage.apparatuses.any { it.transportType == "liquidPipe" && it.resourceFilter == "water" })
        assertTrue(blocked.apparatuses.none { it.transportType == "gasPipe" && it.resourceFilter == "hydrogen" })
        assertTrue(listOf(source, trunk, first, second).none { place ->
            place.apparatuses.any { it.resourceFilter == "steam" }
        })
    }

    @Test
    fun pipeNetworkFindsAnAlternativeWhenACorridorIsFull() = withInitializedGameState { state ->
        val (source, _, treasurer) = prepareTreasurerSupply(state)
        source.connectedPlaces.clear()
        source.apparatuses.clear()
        fun apparatus(name: String, id: String = name) = Apparatus().apply {
            this.name = name
            ID = id
            durability = 100.0
        }
        source.apparatuses.add(apparatus("electrolysisArray"))
        fun place(name: String): Place = Place().also {
            state.places[name] = it
            it.injectParent(state)
        }
        val full = place("corridor_alternativeFull")
        val available = place("corridor_alternativeAvailable")
        val destination = place("alternativeConsumer")
        destination.apparatuses.add(apparatus("co2Recycle"))
        listOf(full, available).forEach {
            source.apparatuses.add(apparatus("manwayI", "manwayI_${it.name}"))
            source.connectedPlaces.add(it.name)
            it.connectedPlaces.addAll(listOf(source.name, destination.name))
            destination.connectedPlaces.add(it.name)
        }
        state.places.keys.retainAll(setOf(source.name, full.name, available.name, destination.name))
        source.clearShortestPathCache()
        assertTrue(source.shortestPathAndTimeTo(destination.name, treasurer.name) != null)
        PipeNetworkGenerator.generate(state, mapOf(full.name to 0.0, available.name to 1.0), 95.0)
        assertTrue(full.apparatuses.none { it.resourceFilter == "hydrogen" })
        assertTrue(available.apparatuses.any { it.transportType == "gasPipe" && it.resourceFilter == "hydrogen" })
        assertTrue(destination.apparatuses.any { it.transportType == "gasPipe" && it.resourceFilter == "hydrogen" })
    }

    @Test
    fun supplyRoutinesExcludeEnergyAndStillIdentifyOtherShortages() = withInitializedGameState { state ->
        val (source, destination, treasurer) = prepareTreasurerSupply(state)
        source.resources["energy"] = 1e12
        destination.resources["energy"] = 0.0
        destination.resources["ration"] = 10000.0
        destination.resources["water"] = 10000.0
        destination.apparatuses.first().engineeringProject!!.materials["energy"] = 480.0
        val project = destination.apparatuses.first()
        project.currentWorker = 1
        assertEquals("electronics", transferableResourceShortage(destination, project))
        val delivery = TreasurerSupplyPlanner.delivery(state, treasurer.name, source, destination, source.resources)!!
        assertEquals(10.0, delivery.resources["electronics"], 1e-8)
        assertEquals(0.0, delivery.resources["energy"], 1e-8)
        val stale = TransferResourceRoutine(Resources("energy" to 100.0, "electronics" to 10.0), source.name, destination.name)
            .apply { injectParent(state) }
        val action = stale.execute(treasurer.name, source.name) as OfficialResourceTransfer
        assertEquals(0.0, action.resources["energy"], 1e-8)
        assertEquals(10.0, action.resources["electronics"], 1e-8)
        assertTrue(action.isValid())
        destination.resources["electronics"] = 100.0
        assertNull(TreasurerSupplyPlanner.delivery(state, treasurer.name, source, destination, source.resources))
        val energyOnly = TransferResourceRoutine(Resources("energy" to 10.0), source.name, destination.name)
            .apply { injectParent(state) }
        assertNull(energyOnly.newRoutineCondition(treasurer.name, destination.name, emptyList()))
        assertTrue(energyOnly.failed)
    }

    @Test
    fun treasurerExaminesStockBeforeDeliveringToIdleProject() = withInitializedGameState { state ->
        val (source, destination, treasurer) = prepareTreasurerSupply(state)
        val routine = WorkRoutine(source.name).apply {
            injectParent(state)
            repairApparatusTimer = state.time
            projectStaffingTimer = state.time
            constructionTimer = state.time
            try_prepare_info = 1
        }
        assertTrue(routine.newRoutineCondition(treasurer.name, source.name, emptyList()) !is TransferResourceRoutine)
        val examination = routine.execute(treasurer.name, source.name) as Examine
        assertEquals(InformationType.RESOURCES, examination.what)
        examination.execute()
        val transfer = routine.newRoutineCondition(treasurer.name, source.name, emptyList()) as TransferResourceRoutine
        transfer.injectParent(state)
        assertEquals(destination.name, transfer.dest)
        val action = transfer.execute(treasurer.name, source.name) as OfficialResourceTransfer
        assertTrue(action.isValid())
        assertEquals(10.0, action.resources["electronics"], 1e-8)
        action.execute()
        assertEquals(30.0, source.resources["electronics"], 1e-8)
        assertEquals(10.0, destination.resources["electronics"], 1e-8)
        assertEquals(destination.name, treasurer.place.name)
        assertTrue(routine.newRoutineCondition(treasurer.name, destination.name, emptyList()) is MoveRoutine)
    }

    @Test
    fun treasurerPrefersOwnDivisionAndRetainsTenHours() = withInitializedGameState { state ->
        val (source, destination, treasurer) = prepareTreasurerSupply(state)
        val outside = state.places["farm"]!!
        outside.apparatuses.first().apply {
            plannedWorker = 1
            engineeringProject = EngineeringProject(
                construction = true, engineer = treasurer.name,
                materials = Resources("electronics" to 48.0), requiredManHours = 48.0,
                targetDurability = 100.0
            )
        }
        assertTrue(source.shortestPathAndTimeTo(outside.name, treasurer.name) != null)
        val sameDivision = TreasurerSupplyPlanner.choose(state, treasurer.name, source, source.resources)!!
        assertEquals(destination.name, sameDivision.destination)
        source.resources["electronics"] = 13.0
        assertEquals(3.0, TreasurerSupplyPlanner.delivery(state, treasurer.name, source, destination, source.resources)!!
            .resources["electronics"], 1e-8)
        source.resources["electronics"] = 10.0
        assertNull(TreasurerSupplyPlanner.choose(state, treasurer.name, source, source.resources))
        source.resources["electronics"] = 40.0
        destination.resources["electronics"] = 10.0
        assertEquals(outside.name, TreasurerSupplyPlanner.choose(state, treasurer.name, source, source.resources)!!.destination)
        assertNull(TreasurerSupplyPlanner.delivery(state, destination.manager!!, source, destination, source.resources))
    }

    @Test
    fun treasurerRechecksDeliveryAndRejectsUnreachableDestinations() = withInitializedGameState { state ->
        val (source, destination, treasurer) = prepareTreasurerSupply(state)
        val transfer = TransferResourceRoutine(Resources("electronics" to 10.0), source.name, destination.name)
            .apply { injectParent(state) }
        source.resources["electronics"] = 12.0
        val action = transfer.execute(treasurer.name, source.name) as OfficialResourceTransfer
        assertEquals(2.0, action.resources["electronics"], 1e-8)
        state.places.values.forEach {
            it.connectedPlaces.remove(destination.name)
            it.clearShortestPathCache()
        }
        assertNull(TreasurerSupplyPlanner.delivery(state, treasurer.name, source, destination, source.resources))
    }

    @Test
    fun treasurerUsesFreshKnownStockAndCapsNearlyFinishedProjects() = withInitializedGameState { state ->
        val (source, destination, treasurer) = prepareTreasurerSupply(state)
        val info = Information(
            author = treasurer.name, creationTime = state.time - 61, tgtTime = state.time - 61,
            type = InformationType.RESOURCES, tgtPlace = source.name,
            resources = Resources("electronics" to 15.0)
        )
        state.addInformation(info)
        assertNull(TreasurerSupplyPlanner.knownStock(state, treasurer.name, source, -1))
        info.tgtTime = state.time
        assertNull(TreasurerSupplyPlanner.knownStock(state, treasurer.name, source, -1))
        info.knownTo.add(treasurer.name)
        assertEquals(15.0, TreasurerSupplyPlanner.knownStock(state, treasurer.name, source, -1)!!["electronics"], 1e-8)
        assertNull(TreasurerSupplyPlanner.knownStock(state, treasurer.name, source, state.time))
        destination.apparatuses.first().engineeringProject!!.completedManHours = 46.0
        val delivery = TreasurerSupplyPlanner.delivery(state, treasurer.name, source, destination, info.resources)!!
        assertEquals(2.0, delivery.resources["electronics"], 1e-8)
        destination.apparatuses.first().engineeringProject!!.completedManHours = 0.0
        assertEquals(5.0, TreasurerSupplyPlanner.delivery(state, treasurer.name, source, destination, info.resources)!!
            .resources["electronics"], 1e-8)
    }

    @Test
    fun supplyRequestTargetsSourceTreasurerWithinSameDivision() = withInitializedGameState { state ->
        val destination = state.places["constructionYardSouth"]!!
        val source = state.places["constructionYardNorth"]!!
        val leader = state.characters[destination.manager]!!
        val treasurer = source.workplaceParty!!.treasurer!!
        assertEquals(destination.responsibleDivision, source.responsibleDivision)
        source.workplaceParty!!.addMember(leader.name, Party.Role.NONE)
        source.workplaceParty!!.changeLeader(leader.name)
        assertEquals(leader.name, source.manager)
        assertTrue(treasurer != leader.name)
        assertTrue(source.shortestPathAndTimeTo(destination.name, leader.name) != null)
        leader.forceMoveToPlace(destination.name)
        leader.health = 100.0
        leader.hunger = 0.0
        leader.thirst = 0.0
        state.scheduledMeetings.keys.toList().forEach(state::removeScheduledMeeting)
        state.time = destination.workHours.first * ReadOnly.IDTH + 61
        state.places.values.forEach { place ->
            place.isAccidentScene = false
            place.resources["electronics"] = 0.0
            place.apparatuses.forEach { app ->
                app.durability = 100.0
                app.currentWorker = 0
                app.engineeringProject = null
            }
        }
        source.resources["electronics"] = 1000.0
        destination.apparatuses.first().apply {
            engineeringProject = EngineeringProject(
                construction = true, engineer = leader.name, materials = Resources("electronics" to 48.0),
                requiredManHours = 48.0, targetDurability = 100.0
            )
        }
        val routine = WorkRoutine(destination.name).apply {
            injectParent(state)
            repairApparatusTimer = state.time
            constructionTimer = state.time
            projectStaffingTimer = state.time
            try_prepare_info = 1
        }
        val meeting = routine.newRoutineCondition(leader.name, destination.name, emptyList()) as AttendPrivateMeetingRoutine
        val request = meeting.agenda!!.attachedRequest!!
        val action = request.actionForShipment(treasurer, source.name, state) as OfficialResourceTransfer
        assertEquals(treasurer, meeting.toWho)
        assertEquals(setOf(treasurer), request.issuedTo)
        assertEquals(treasurer, action.sbjCharacter)
        assertEquals(source.name, action.tgtPlace)
        assertEquals(destination.name, action.toWhere)
        assertTrue(action.isValid())
        val amount = action.resources["electronics"]
        action.execute()
        assertEquals(1000.0 - amount, source.resources["electronics"], 1e-8)
        assertEquals(amount, destination.resources["electronics"], 1e-8)
    }

    @Test
    fun cabinetSupplyRequestAddressesPresentSourceTreasurer() = withInitializedGameState { state ->
        val destination = state.places["constructionYardSouth"]!!
        val source = state.places["farm"]!!
        val speaker = state.characters[destination.manager]!!
        val treasurer = source.workplaceParty!!.treasurer!!
        assertTrue(source.responsibleDivision != destination.responsibleDivision)
        assertTrue(source.shortestPathAndTimeTo(destination.name, speaker.name) != null)
        speaker.forceMoveToPlace(destination.name)
        state.places.values.forEach { place ->
            place.resources["electronics"] = 0.0
            place.apparatuses.forEach { app ->
                app.currentWorker = 0
                app.durability = 100.0
                app.engineeringProject = null
            }
        }
        source.resources["electronics"] = 10000.0
        destination.resources["ration"] = 10000.0
        destination.resources["water"] = 10000.0
        destination.apparatuses.first().apply {
            engineeringProject = EngineeringProject(
                construction = true, engineer = speaker.name, materials = Resources("electronics" to 48.0),
                requiredManHours = 48.0, targetDurability = 100.0
            )
            currentWorker = 1
        }
        val meeting = Meeting(
            state.time, Meeting.MeetingType.CABINET_DAILY_CONFERENCE,
            hashSetOf(speaker.name, treasurer), destination.name
        ).apply {
            involvedParty = "cabinet"
            currentCharacters.addAll(scheduledCharacters)
            currentSpeaker = speaker.name
            currentAttention = 100
        }
        state.addOngoingMeeting(meeting)
        val routine = AttendCabinetMeetingRoutine(meeting.ID).apply { injectParent(state) }
        meeting.currentCharacters.remove(treasurer)
        assertTrue(routine.executeInMeeting(speaker.name, destination.name) !is NewAgenda)
        meeting.currentCharacters.add(treasurer)
        val action = routine.executeInMeeting(speaker.name, destination.name) as NewAgenda
        val request = action.agenda.attachedRequest!!
        val transfer = request.action as OfficialResourceTransfer
        assertEquals(setOf(treasurer), request.issuedTo)
        assertEquals(treasurer, transfer.sbjCharacter)
        assertEquals(source.name, transfer.tgtPlace)
        assertEquals(destination.name, transfer.toWhere)
        assertTrue(action.isValid())
        assertTrue(transfer.apply { injectParent(state) }.isValid())
    }

    @Test
    fun allPredefinedCharactersHaveLocalizedWorkplaceWaitLines() = withInitializedGameState {
        val characters = Json.parseToJsonElement(File("../assets/json/init.json").readText())
            .jsonObject["characters"]!!.jsonObject.keys
        listOf(Locale.ENGLISH to "", Locale.KOREAN to "_ko").forEach { (locale, suffix) ->
            ReadOnly.setLocale(locale)
            characters.forEach { name ->
                val file = File("../assets/texts/speechStyles/$name$suffix.properties")
                assertTrue(file.isFile, "Missing $file")
                val properties = Properties().apply { file.reader(Charsets.UTF_8).use(::load) }
                val expected = properties.getProperty("WaitForWorkplaceReports")
                assertTrue(!expected.isNullOrBlank(), "Missing waiting line in $file")
                assertEquals(expected, ReadOnly.scriptForCharacter(name, "WaitForWorkplaceReports"))
            }
        }
        ReadOnly.setLocale(Locale.ENGLISH)
    }

    @Test
    fun workplaceEngineerPrioritizesRepairThenAmbitiousConstruction() = withInitializedGameState { state ->
        val place = state.places.values.first { candidate ->
            !candidate.name.contains("corridor") && candidate.responsibleDivision != null &&
                candidate.manager != null && candidate.workplaceParty?.overseer != null && !candidate.workers.isNullOrEmpty() &&
                candidate.workHoursLength > 0 && candidate.apparatuses.any {
                    !it.isTransportInfrastructure && ConstructionProject.isSupportedApparatus(it.name) &&
                        it.requiredResourcePerRepair.size >= 3 &&
                        (candidate.availableSpace == null || candidate.availableSpace!! >= it.spaceConsumption)
                }
        }
        val leader = state.characters[place.manager]!!
        leader.forceMoveToPlace(place.name)
        leader.trait.add("engineer")
        leader.trait.add("ambitious")
        leader.health = 100.0
        leader.hunger = 0.0
        leader.thirst = 0.0
        state.scheduledMeetings.keys.toList().forEach(state::removeScheduledMeeting)
        state.time = place.workHours.first * ReadOnly.IDTH + 61
        val apparatus = place.apparatuses.first {
            !it.isTransportInfrastructure && ConstructionProject.isSupportedApparatus(it.name) &&
                it.requiredResourcePerRepair.size >= 3
        }
        place.apparatuses.forEach { it.durability = 100.0 }
        apparatus.durability = 40.0
        val routine = WorkRoutine(place.name).apply { injectParent(state) }

        routine.newRoutineCondition(
            leader.name, place.name, listOf(StartConstructionRoutine(place.name, apparatus.name))
        )
        assertEquals(0, routine.repairApparatusTimer)
        assertEquals(0, routine.projectStaffingTimer)
        assertEquals(0, routine.constructionTimer)
        assertTrue(routine.newRoutineCondition(leader.name, place.name, emptyList()) is RepairApparatusRoutine)
        apparatus.durability = 100.0
        assertTrue(routine.newRoutineCondition(leader.name, place.name, emptyList()) is StartConstructionRoutine)
        apparatus.plannedWorker = 0
        apparatus.engineeringProject = EngineeringProject(
            construction = true,
            engineer = leader.name,
            materials = Resources("structure" to 1.0),
            requiredManHours = 48.0,
            targetDurability = 100.0
        )
        val staffing = routine.newRoutineCondition(leader.name, place.name, emptyList())
        if (place.workplaceParty!!.overseer == leader.name) {
            assertTrue(staffing is ProjectStaffingRoutine)
        } else {
            assertTrue((staffing as? AttendPrivateMeetingRoutine)?.agenda?.attachedRequest?.origin !=
                "routine.WorkRoutine.project_staffing")
        }

        val meeting = budgetMeeting(place, place.responsibleDivision!!).apply {
            time = state.time
            scheduledCharacters.add(leader.name)
        }
        state.addScheduledMeeting(meeting)
        val attempt = routine.newRoutineCondition(leader.name, place.name, emptyList())
        assertTrue(attempt is AttendDivisionBudgetProposalRoutine)
        routine.onSubroutineFail(attempt!!)
        assertTrue(routine.newRoutineCondition(leader.name, place.name, emptyList()) !is AttendDivisionBudgetProposalRoutine)
        state.time++
        assertTrue(routine.newRoutineCondition(leader.name, place.name, emptyList()) is AttendDivisionBudgetProposalRoutine)
    }

    @Test
    fun workplaceLeaderWaitsForOverseerAndProposesProjectStaffing() = withInitializedGameState { state ->
        val own = state.places.values.first { candidate ->
            candidate.manager != null && candidate.workplaceParty?.overseer != null &&
                candidate.workplaceParty?.overseer != candidate.manager &&
                candidate.apparatuses.isNotEmpty() && !candidate.workers.isNullOrEmpty()
        }
        val leader = state.characters[own.manager]!!
        val overseer = state.characters[own.workplaceParty!!.overseer]!!
        val participant = state.characters.values.first {
            it.name != leader.name && it.name != overseer.name && it.type != Character.Type.ANON
        }
        state.scheduledMeetings.keys.toList().forEach(state::removeScheduledMeeting)
        leader.forceMoveToPlace(own.name)
        participant.forceMoveToPlace(own.name)
        val elsewhere = state.places.values.first { it.name != own.name }
        overseer.forceMoveToPlace(elsewhere.name)
        leader.health = 100.0
        leader.hunger = 0.0
        leader.thirst = 0.0
        state.time = own.workHours.first * ReadOnly.IDTH + 61
        state.idlePop = 100
        state.places.values.forEach { place ->
            place.isAccidentScene = false
            place.apparatuses.forEach { it.durability = 100.0; it.engineeringProject = null }
        }
        own.apparatuses.first().apply {
            plannedWorker = 0
            engineeringProject = EngineeringProject(
                construction = false,
                engineer = leader.name,
                materials = Resources("structure" to 1.0),
                requiredManHours = 48.0,
                targetDurability = 100.0
            )
        }
        val meeting = Meeting(
            state.time, Meeting.MeetingType.DIVISION_DAILY_CONFERENCE,
            hashSetOf(leader.name, overseer.name, participant.name), own.name
        ).apply {
            involvedParty = own.workplaceParty!!.name
        }
        assertTrue(overseer.name in own.workplaceParty!!.realMembers)
        state.addScheduledMeeting(meeting)
        val routine = LeadDivisionMeetingRoutine(meeting.ID).apply { injectParent(state) }
        val wait = routine.joinMeetingActions(leader.name, own.name)
        assertTrue(wait is Wait && wait.isValid())
        assertTrue(routine.announcesWaitingAt(state.time))
        state.time += ReadOnly.constInt("WaitDuration")
        assertTrue(routine.joinMeetingActions(leader.name, own.name) is Wait)
        assertTrue(!routine.announcesWaitingAt(state.time))
        overseer.forceMoveToPlace(own.name)
        val start = routine.joinMeetingActions(leader.name, own.name)
        assertTrue(start is StartMeeting && start.isValid())
        start!!.execute()
        assertTrue(overseer.name in meeting.currentCharacters)
        val proposal = routine.executeInMeeting(leader.name, own.name) as NewAgenda
        val staffingAction = proposal.agenda.attachedRequest!!.action as SetWorkers
        assertEquals(own.name, staffingAction.tgtPlace)
        assertEquals(overseer.name, staffingAction.sbjCharacter)
        assertTrue(proposal.isValid())
        proposal.execute()
        assertTrue(routine.executeInMeeting(leader.name, own.name) !is NewAgenda)
        assertEquals(0, own.apparatuses.first().plannedWorker)
    }

    @Test
    fun workplaceLeaderStartsAfterAtMostThirtyMinutesWhenReportIsAbsent() = withInitializedGameState { state ->
        val place = suitableWorkplace(state)
        val leader = state.characters[place.manager]!!
        val report = state.characters[place.workplaceParty!!.overseer]!!
        val attendee = state.characters.values.first {
            it.name != leader.name && it.name != report.name && it.type != Character.Type.ANON
        }
        state.scheduledMeetings.keys.toList().forEach(state::removeScheduledMeeting)
        leader.forceMoveToPlace(place.name)
        attendee.forceMoveToPlace(place.name)
        report.forceMoveToPlace(state.places.values.first { it.name != place.name }.name)
        val meeting = Meeting(
            state.time, Meeting.MeetingType.DIVISION_DAILY_CONFERENCE,
            hashSetOf(leader.name, report.name, attendee.name), place.name
        ).apply { involvedParty = place.workplaceParty!!.name }
        state.addScheduledMeeting(meeting)
        val routine = LeadDivisionMeetingRoutine(meeting.ID).apply { injectParent(state) }
        assertTrue(routine.joinMeetingActions(leader.name, place.name) is Wait)
        state.time += ReadOnly.IDTH / 2
        val start = routine.joinMeetingActions(leader.name, place.name)
        assertTrue(start is StartMeeting && start.isValid())
    }

    @Test
    fun workplaceLeaderDoesNotBypassMinimumAttendanceAfterWaiting() = withInitializedGameState { state ->
        val place = suitableWorkplace(state)
        val leader = state.characters[place.manager]!!
        val report = state.characters[place.workplaceParty!!.overseer]!!
        state.scheduledMeetings.keys.toList().forEach(state::removeScheduledMeeting)
        leader.forceMoveToPlace(place.name)
        report.forceMoveToPlace(state.places.values.first { it.name != place.name }.name)
        val meeting = Meeting(
            state.time, Meeting.MeetingType.DIVISION_DAILY_CONFERENCE,
            hashSetOf(leader.name, report.name), place.name
        ).apply { involvedParty = place.workplaceParty!!.name }
        state.addScheduledMeeting(meeting)
        val routine = LeadDivisionMeetingRoutine(meeting.ID).apply { injectParent(state) }
        assertTrue(routine.joinMeetingActions(leader.name, place.name) is Wait)
        state.time += ReadOnly.IDTH / 2
        assertTrue(routine.joinMeetingActions(leader.name, place.name) is Wait)
        assertTrue(meeting.ID in state.scheduledMeetings)
    }

    @Test
    fun workplaceLeaderPreparesEvidenceForProjectStaffingAgenda() = withInitializedGameState { state ->
        val place = suitableWorkplace(state)
        val leader = state.characters[place.manager]!!
        val overseer = place.workplaceParty!!.overseer!!
        leader.trait.add("engineer")
        leader.forceMoveToPlace(place.name)
        state.idlePop = 100
        state.scheduledMeetings.keys.toList().forEach(state::removeScheduledMeeting)
        state.informations.values.forEach { it.knownTo.remove(leader.name) }
        place.apparatuses.forEach { it.engineeringProject = null }
        val project = place.apparatuses.first { it.idealWorker > 0 }.apply {
            plannedWorker = 0
            engineeringProject = EngineeringProject(
                construction = true, engineer = leader.name, materials = Resources("structure" to 1.0),
                requiredManHours = 48.0, targetDurability = 100.0
            )
        }
        val meeting = Meeting(
            state.time + ReadOnly.IDTH, Meeting.MeetingType.DIVISION_DAILY_CONFERENCE,
            hashSetOf(leader.name, overseer), place.name
        ).apply { involvedParty = place.workplaceParty!!.name }
        state.addScheduledMeeting(meeting)
        val predictions = AgendaSupportPlanner.predictFor(state, leader.name)
        assertTrue(predictions.any {
            it.support && (it.agenda.attachedRequest?.action as? SetWorkers)?.apparatusID == project.ID
        })
        state.addInformation(
            Information(
                creationTime = state.time, type = InformationType.APPARATUS,
                tgtTime = state.time, tgtPlace = place.name, tgtApparatusID = "${project.ID}-other"
            ).apply { knownTo.add(leader.name) }
        )
        assertEquals(
            AgendaEvidenceNeed(place.name, InformationType.APPARATUS),
            AgendaSupportPlanner.nextInformationNeed(state, leader.name, predictions)
        )
        val evidence = Information(
            creationTime = state.time, type = InformationType.APPARATUS,
            tgtTime = state.time, tgtPlace = place.name, tgtApparatusID = project.ID,
            variables = hashMapOf("currentWorker" to 0.0, "idealWorker" to project.idealWorker.toDouble())
        ).apply {
            life = ReadOnly.const("InfoLifetime")
            knownTo.add(leader.name)
        }
        state.addInformation(evidence)
        assertTrue(evidence.name in AgendaSupportPlanner.recommendInformationKeys(state, leader.name, predictions))
        assertNull(AgendaSupportPlanner.nextInformationNeed(state, leader.name, predictions))
    }

    @Test
    fun imminentStaffingEvidenceTakesPriorityOverRoutineRepair() = withInitializedGameState { state ->
        val place = state.places.values.first { candidate ->
            val leaderName = candidate.manager
            val home = leaderName?.let { state.places["home_$it"] }
            val toHome = if (home != null) candidate.shortestPathAndTimeTo(home.name, leaderName!!)?.second else null
            val back = if (home != null) home.shortestPathAndTimeTo(candidate.name, leaderName!!)?.second else null
            leaderName != null && candidate.workplaceParty?.overseer != null &&
                candidate.workplaceParty?.overseer != leaderName && !candidate.workers.isNullOrEmpty() &&
                candidate.workHoursLength > 4 && candidate.apparatuses.any { it.idealWorker > 0 } &&
                candidate.apparatuses.count { it.requiredResourcePerRepair.size >= 3 } >= 2 &&
                toHome != null && back != null && toHome + back + 90 <= 210
        }
        val leader = state.characters[place.manager]!!
        leader.forceMoveToPlace(place.name)
        leader.trait.add("engineer")
        leader.health = 100.0
        leader.hunger = 0.0
        leader.thirst = 0.0
        state.time = place.workHours.first * ReadOnly.IDTH + 61
        state.idlePop = 100
        state.scheduledMeetings.keys.toList().forEach(state::removeScheduledMeeting)
        state.informations.values.forEach { it.knownTo.remove(leader.name) }
        state.places.values.forEach { location ->
            location.isAccidentScene = false
            location.apparatuses.forEach { it.durability = 100.0; it.engineeringProject = null }
        }
        val project = place.apparatuses.first { it.idealWorker > 0 }.apply {
            plannedWorker = 0
            engineeringProject = EngineeringProject(
                construction = true, engineer = leader.name, materials = Resources("structure" to 1.0),
                requiredManHours = 48.0, targetDurability = 100.0
            )
        }
        place.apparatuses.first { it !== project && it.requiredResourcePerRepair.size >= 3 }.durability = 40.0
        val meeting = Meeting(
            state.time + 5 * ReadOnly.IDTH, Meeting.MeetingType.DIVISION_DAILY_CONFERENCE,
            hashSetOf(leader.name, place.workplaceParty!!.overseer!!), place.name
        ).apply { involvedParty = place.workplaceParty!!.name }
        state.addScheduledMeeting(meeting)
        fun nextWork() = WorkRoutine(place.name).apply { injectParent(state) }
            .newRoutineCondition(leader.name, place.name, emptyList())
        val initialWork = nextWork()
        assertTrue(initialWork is RepairApparatusRoutine, "Expected repair, got $initialWork at ${place.name}")
        meeting.time = state.time + 3 * ReadOnly.IDTH
        assertTrue(nextWork() is CollectAgendaEvidenceRoutine)
        state.addInformation(
            project.getInformation(null, place.name, state.time, place).apply { knownTo.add(leader.name) }
        )
        assertTrue(nextWork() is PrepareInfoRoutine)
        meeting.time = state.time + 10
        assertTrue(nextWork() is LeadDivisionMeetingRoutine)
    }

    @Test
    fun overseerTravelsToOngoingWorkplaceMeetingAndJoins() = withInitializedGameState { state ->
        val place = suitableWorkplace(state)
        val overseer = state.characters[place.workplaceParty!!.overseer]!!
        val origin = state.places.values.first {
            it != place && it.shortestPathAndTimeTo(place.name, overseer.name) != null
        }
        overseer.forceMoveToPlace(origin.name)
        val meeting = Meeting(
            state.time, Meeting.MeetingType.DIVISION_DAILY_CONFERENCE,
            hashSetOf(overseer.name, place.manager!!), place.name, hashSetOf(place.manager!!)
        ).apply { involvedParty = place.workplaceParty!!.name }
        state.addOngoingMeeting(meeting)
        val routine = AttendDivisionMeetingRoutine(meeting.ID).apply { injectParent(state) }
        assertTrue(routine.newRoutineCondition(overseer.name, origin.name, emptyList()) is MoveRoutine)
        assertTrue(!routine.failed)
        overseer.forceMoveToPlace(place.name)
        val join = routine.execute(overseer.name, place.name)
        assertTrue(join is JoinMeeting && join.isValid())
        join.execute()
        assertTrue(overseer.name in meeting.currentCharacters)
        assertTrue(routine.hasAttended)
    }

    @Test
    fun overseerInterruptsNonEmergencyWorkForWorkplaceMeetingWithoutFailingItPermanently() =
        withInitializedGameState { state ->
            val place = suitableWorkplace(state)
            val overseer = state.characters[place.workplaceParty!!.overseer]!!
            overseer.forceMoveToPlace(place.name)
            overseer.health = 100.0
            overseer.hunger = 0.0
            overseer.thirst = 0.0
            state.scheduledMeetings.keys.toList().forEach(state::removeScheduledMeeting)
            state.time = place.workHours.first * ReadOnly.IDTH + 61
            val meeting = Meeting(
                state.time, Meeting.MeetingType.DIVISION_DAILY_CONFERENCE,
                hashSetOf(overseer.name, place.manager!!), place.name
            ).apply { involvedParty = place.workplaceParty!!.name }
            state.addScheduledMeeting(meeting)
            val routine = WorkRoutine(place.name).apply { injectParent(state) }
            val active = MoveRoutine(place.name).apply { injectParent(state) }
            assertNull(routine.newRoutineCondition(overseer.name, place.name, listOf(active)))
            assertTrue(active.failed)
            routine.onSubroutineFail(active)
            assertTrue(active.javaClass.simpleName !in routine.failedSubroutineTypes)
            assertTrue(routine.newRoutineCondition(overseer.name, place.name, emptyList()) is AttendDivisionMeetingRoutine)
    }

    @Test
    fun cachedRoutesRespectTravelerAndChangingAccess() = withInitializedGameState { state ->
        val travelers = state.characters.values.filter { "robot" !in it.trait }.take(2)
        val first = travelers[0].name
        val second = travelers[1].name
        val originName = "corridor_route_test_origin"
        val destinationName = "corridor_route_test_destination"
        val origin = Place()
        val destination = Place()
        state.places[originName] = origin
        state.places[destinationName] = destination
        origin.injectParent(state)
        destination.injectParent(state)
        origin.connectedPlaces.add(destinationName)
        destination.authorizedCharacters.add(first)

        assertTrue(origin.shortestPathAndTimeTo(destinationName, first) != null)
        assertTrue(origin.shortestPathAndTimeTo(destinationName, second) == null)
        destination.authorizedCharacters.clear()
        destination.authorizedCharacters.add(second)
        assertTrue(origin.shortestPathAndTimeTo(destinationName, first) == null)
        assertTrue(origin.shortestPathAndTimeTo(destinationName, second) != null)
    }

    @Test
    fun legacySerializedRouteCacheCanStillBeRead() {
        Json.decodeFromString(Place.serializer(), """{"shortestPathCache":{}}""")
    }

    @Test
    fun meetingRequestCannotExecuteAtTheWrongWorkplace() = withInitializedGameState { state ->
        val workplaces = state.places.values.filter {
            !it.name.contains("corridor") && it.workplaceParty != null && !it.workers.isNullOrEmpty() &&
                it.apparatuses.any { app ->
                    !app.isTransportInfrastructure && ConstructionProject.isSupportedApparatus(app.name) &&
                        app.requiredResourcePerRepair.isNotEmpty()
                }
        }
        val target = workplaces[0]
        val elsewhere = workplaces[1]
        val engineer = state.player
        engineer.trait.add("engineer")
        val template = target.apparatuses.first {
            !it.isTransportInfrastructure && ConstructionProject.isSupportedApparatus(it.name) &&
                it.requiredResourcePerRepair.isNotEmpty()
        }
        val construction = ConstructionProject(engineer.name, target.name, template.name, hashMapOf(), state)
        assertTrue(construction.isValid())
        val request = Request(construction, hashSetOf(engineer.name))
        state.registerRequest(request)
        val meetingRoutine = AttendPrivateMeetingRoutine().apply { injectParent(state) }

        assertEquals(null, meetingRoutine.executeRequestInMeeting(engineer.name, elsewhere.name))
        val action = meetingRoutine.executeRequestInMeeting(engineer.name, target.name)
        assertTrue(action is ConstructionProject)
        assertEquals(target.name, action!!.tgtPlace)
    }

    @Test
    fun connectionDependentApparatusCannotBeBuiltWithoutADestination() {
        assertTrue(Apparatus.MANWAY_NAMES.none(ConstructionProject::isSupportedApparatus))
        assertTrue(!ConstructionProject.isSupportedApparatus("elevator"))
        assertTrue(ConstructionProject.isSupportedApparatus("railway"))
    }

    @Test
    fun constructionStartsWithoutMaterialsAndProjectStallsWhenSuppliesAreMissing() = withInitializedGameState { state ->
        val place = suitableWorkplace(state)
        val engineer = state.player
        engineer.trait.add("engineer")
        val template = place.apparatuses.first { !it.isTransportInfrastructure }
        val action = ConstructionProject(engineer.name, place.name, template.name, hashMapOf(), state)
        assertTrue(action.isValid())
        val before = place.apparatuses.toSet()
        val frozenBefore = engineer.frozen
        action.execute()
        val project = (place.apparatuses - before).single()
        assertEquals(0, project.plannedWorker)
        assertEquals(0, project.currentWorker)
        assertEquals(frozenBefore + 120, engineer.frozen)
        val material = project.engineeringProject!!.materials.keys.first { project.engineeringProject!!.materials[it] > 0 }
        place.resources[material] = 0.0
        project.currentWorker = project.idealWorker
        project.workHourly(place)
        assertEquals(0.0, project.engineeringProject!!.completedManHours)
    }

    @Test
    fun overseerStaffingRoutineAssignsWorkersAndProjectMakesProgress() = withInitializedGameState { state ->
        val place = suitableWorkplace(state)
        val overseer = place.workplaceParty!!.overseer!!
        val worker = place.workers!!.first()
        val apparatus = place.apparatuses.first { it.minTemp <= 300.0 && it.maxTemp >= 300.0 }
        place.temperature = 300.0
        place.isAccidentScene = false
        place.apparatuses.forEach { it.plannedWorker = 0 }
        worker.forceMoveToPlace(place.name)
        worker.reliant = 0
        state.idlePop = 1
        place.resources["structure"] = 100.0
        apparatus.durability = 100.0
        apparatus.engineeringProject = EngineeringProject(
            construction = true,
            engineer = overseer,
            materials = Resources("structure" to 48.0),
            requiredManHours = 48.0,
            targetDurability = 100.0
        )
        val routine = ProjectStaffingRoutine(place.name, apparatus.ID, 1).apply { injectParent(state) }
        val action = routine.execute(overseer, place.name)
        assertTrue(action is SetWorkers)
        assertTrue(action.isValid())
        action.execute()
        place.distributeWorkers()
        assertEquals(1, apparatus.currentWorker)
        apparatus.workHourly(place)
        assertTrue(apparatus.engineeringProject!!.completedManHours > 0.0)
        assertTrue(place.resources["structure"] < 100.0)
    }

    @Test
    fun separateOverseerStaffsMaterialStarvedProjectAndCreatesSupplyDemand() = withInitializedGameState { state ->
        val (source, destination, treasurer) = prepareTreasurerSupply(state)
        val overseer = state.characters[destination.workplaceParty!!.overseer]!!
        assertTrue(overseer.name != destination.manager)
        overseer.type = Character.Type.EMPLOYEE
        overseer.forceMoveToPlace(destination.name)
        overseer.health = 100.0
        overseer.hunger = 0.0
        overseer.thirst = 0.0
        overseer.reliant = 0
        state.time = destination.workHours.first * ReadOnly.IDTH + 61
        val project = destination.apparatuses.first()
        project.plannedWorker = 0
        destination.resources["electronics"] = 0.0
        state.idlePop = 1
        assertNull(TreasurerSupplyPlanner.delivery(state, treasurer.name, source, destination, source.resources))

        val work = WorkRoutine(destination.name).apply { injectParent(state) }
        val staffing = work.newRoutineCondition(overseer.name, destination.name, emptyList()) as ProjectStaffingRoutine
        staffing.injectParent(state)
        val action = staffing.execute(overseer.name, destination.name) as SetWorkers
        assertEquals(project.ID, action.apparatusID)
        assertEquals(project.idealWorker, action.workers)
        assertTrue(action.isValid())
        action.execute()
        assertEquals(project.idealWorker, project.plannedWorker)
        project.currentWorker = project.plannedWorker
        project.workHourly(destination)
        assertEquals(0.0, project.engineeringProject!!.completedManHours)
        val delivery = TreasurerSupplyPlanner.delivery(state, treasurer.name, source, destination, source.resources)!!
        assertEquals(10.0, delivery.resources["electronics"], 1e-8)
    }

    @Test
    fun overseerReassignsWorkersWhenNoneAreIdle() = withInitializedGameState { state ->
        val (_, destination, _) = prepareTreasurerSupply(state)
        val overseer = state.characters[destination.workplaceParty!!.overseer]!!
        overseer.type = Character.Type.EMPLOYEE
        overseer.forceMoveToPlace(destination.name)
        overseer.health = 100.0
        overseer.hunger = 0.0
        overseer.thirst = 0.0
        overseer.reliant = 0
        state.time = destination.workHours.first * ReadOnly.IDTH + 61
        val project = destination.apparatuses.first()
        val donor = destination.apparatuses.first { it !== project }
        project.plannedWorker = 0
        donor.plannedWorker = 1
        destination.workers!!.first().reliant = 1
        state.idlePop = 0
        destination.resources["electronics"] = 0.0
        val work = WorkRoutine(destination.name).apply { injectParent(state) }

        fun staffNext(): SetWorkers {
            val routine = work.newRoutineCondition(overseer.name, destination.name, emptyList()) as ProjectStaffingRoutine
            routine.injectParent(state)
            return routine.execute(overseer.name, destination.name) as SetWorkers
        }
        val release = staffNext()
        assertEquals(donor.ID, release.apparatusID)
        release.execute()
        assertEquals(1, state.idlePop)
        state.time += 61
        val assign = staffNext()
        assertEquals(project.ID, assign.apparatusID)
        assign.execute()
        assertEquals(project.idealWorker, project.plannedWorker)
        assertEquals(0, state.idlePop)
    }

    @Test
    fun constructionRequestsCanBeSupportedOrOpposedByMaterialEvidence() = withInitializedGameState { state ->
        val place = suitableWorkplace(state)
        val engineer = state.player
        val template = place.apparatuses.first {
            !it.isTransportInfrastructure && it.requiredResourcePerRepair.lastOrNull()?.toHashMap()
                ?.values?.any { amount -> amount > 0.0 } == true
        }
        val action = ConstructionProject(engineer.name, place.name, template.name, hashMapOf(), state)
        val agenda = MeetingAgenda(
            AgendaType.REQUEST, engineer.name,
            attachedRequest = Request(action, hashSetOf(engineer.name))
        )
        val materials = template.requiredResourcePerRepair.last()
        val project = EngineeringProject.create(true, engineer.name, materials, 100.0)
        val enough = materials * (project.idealWorkers.toDouble() / project.requiredManHours)
        val info = Information(
            type = InformationType.RESOURCES, tgtPlace = place.name, resources = enough
        )
        val meeting = budgetMeeting(place, place.responsibleDivision!!)
        val supported = agenda.effectivityEvaluation(state, meeting, info, engineer)
        assertTrue(supported.effectivity > 0.0)
        assertTrue(supported.reasons.any { it.localizationKey == "AddInfoEffectivityTooltipUI-RequestConstruction" })
        info.resources = Resources()
        assertTrue(agenda.effectivity(state, meeting, info, engineer).first < 0.0)
    }

    @Test
    fun privateMeetingProposerSupportsOwnAgendaAfterActiveChildFinishes() = withInitializedGameState { state ->
        val place = suitableWorkplace(state)
        val proposer = state.player
        val other = state.activeCharacters.values.first { it.name != proposer.name }
        val template = place.apparatuses.first {
            !it.isTransportInfrastructure && it.requiredResourcePerRepair.lastOrNull()?.toHashMap()
                ?.values?.any { amount -> amount > 0.0 } == true
        }
        val meeting = Meeting(
            state.time, Meeting.MeetingType.TALK,
            hashSetOf(proposer.name, other.name), place.name
        ).apply {
            currentCharacters.addAll(scheduledCharacters)
            currentSpeaker = proposer.name
            currentAttention = 100
        }
        val agenda = MeetingAgenda(AgendaType.REQUEST, proposer.name, attachedRequest = Request(
            ConstructionProject(other.name, place.name, template.name, hashMapOf(), state),
            issuedTo = hashSetOf(other.name)
        ))
        meeting.agendas += agenda
        meeting.setCurrentAgenda(agenda)
        state.addOngoingMeeting(meeting)
        val routine = AttendPrivateMeetingRoutine(scheduledMeetingName = state.meetingName(meeting)).apply {
            injectParent(state)
        }
        val materials = template.requiredResourcePerRepair.last()
        val project = EngineeringProject.create(true, other.name, materials, 100.0)
        val info = Information(
            type = InformationType.RESOURCES,
            tgtPlace = place.name,
            resources = materials * (project.idealWorkers.toDouble() / project.requiredManHours)
        ).apply { knownTo.add(proposer.name) }
        state.addInformation(info)
        val activeChild = AddInfoToAgendaRoutine(true)
        assertNull(routine.newIMeetingRoutineCondition(proposer.name, place.name, listOf(activeChild)))
        val response = routine.newIMeetingRoutineCondition(proposer.name, place.name, emptyList())
        assertTrue(response is AddInfoToAgendaRoutine)
        response as AddInfoToAgendaRoutine
        assertTrue(response.support)
        assertNull(routine.newIMeetingRoutineCondition(proposer.name, place.name, emptyList()))
        response.injectParent(state)
        val action = response.execute(proposer.name, place.name)
        assertTrue(action is AddInfo)
        assertTrue(action.isValid())
        action.execute()
        assertTrue(agenda.persuasiveness > 0.0)
    }

    @Test
    fun repairStartsImmediatelyAndPreservesStaffingAccountingAcrossSave() = withInitializedGameState { state ->
        val place = suitableWorkplace(state)
        val app = place.apparatuses.first { it.plannedWorker > 0 }
        val worker = place.workers!!.first()
        val previousPlan = app.plannedWorker
        val previousIdle = state.idlePop
        val previousReliant = worker.reliant
        val engineer = state.player
        engineer.trait.add("engineer")
        val previousFrozen = engineer.frozen
        app.durability = 50.0
        val repair = Repair(engineer.name, place.name, app.ID, state)
        assertTrue(repair.isValid())
        repair.execute()
        assertEquals(0, app.plannedWorker)
        assertEquals(previousIdle + previousPlan, state.idlePop)
        assertEquals(previousReliant - previousPlan, worker.reliant)
        assertEquals(previousFrozen + 120, engineer.frozen)
        assertEquals(70.0, app.engineeringProject!!.targetDurability)

        val restored = Json.decodeFromString(GameState.serializer(), Json.encodeToString(GameState.serializer(), state))
        try {
            restored.injectDependency()
            val savedApp = restored.places[place.name]!!.getApparatus(app.ID)
            assertEquals(0, savedApp.plannedWorker)
            assertEquals(70.0, savedApp.engineeringProject!!.targetDurability)
        } finally {
            restored.destroy()
        }
    }

    @Test
    fun projectCompletionConsumesOnlyRemainingMaterials() = withInitializedGameState { state ->
        val place = suitableWorkplace(state)
        val app = place.apparatuses.first { it.minTemp <= 300.0 && it.maxTemp >= 300.0 }
        place.temperature = 300.0
        place.resources["structure"] = 20.0
        place.resources["water"] = 100000.0
        place.resources["ration"] = 100000.0
        app.durability = 100.0
        app.currentWorker = 1
        app.engineeringProject = EngineeringProject(
            construction = false,
            engineer = state.playerName,
            materials = Resources("structure" to 10.0),
            requiredManHours = 10.0,
            targetDurability = 70.0,
            completedManHours = 9.5
        )
        app.workHourly(place)
        assertEquals(19.5, place.resources["structure"], 1e-9)
        assertEquals(null, app.engineeringProject)
        assertEquals(70.0, app.durability)
    }

    @Test
    fun setWorkersTransfersOnlyTheChangeInStaffing() = withInitializedGameState { state ->
        val place = suitableWorkplace(state)
        val app = place.apparatuses.first()
        val overseer = place.workplaceParty!!.overseer!!
        val worker = place.workers!!.first()
        val previousIdle = state.idlePop
        val previousReliant = worker.reliant
        val action = SetWorkers(overseer, place.name, app.plannedWorker + 1, app.ID, state)
        assertTrue(action.isValid())
        action.execute()
        assertEquals(previousIdle - 1, state.idlePop)
        assertEquals(previousReliant + 1, worker.reliant)
    }

    @Test
    fun engineeringProjectConsumesMaterialsInProportionToPartialCrew() = withInitializedGameState { state ->
        val place = suitableWorkplace(state)
        val apparatus = place.apparatuses.first { it.minTemp <= 300.0 && it.maxTemp >= 300.0 }
        place.temperature = 300.0
        place.resources["structure"] = 100.0
        place.resources["water"] = 100000.0
        place.resources["ration"] = 100000.0
        apparatus.durability = 100.0
        apparatus.currentWorker = 1
        val project = EngineeringProject(
            construction = true,
            engineer = state.playerName,
            materials = Resources("structure" to 96.0),
            requiredManHours = 96.0,
            targetDurability = 100.0
        )
        apparatus.engineeringProject = project

        assertEquals(2, apparatus.idealWorker)
        assertEquals(0.0, apparatus.currentProduction.toHashMap().values.sum(), 1e-9)
        apparatus.workHourly(place)
        assertEquals(1.0, project.completedManHours, 1e-9)
        assertEquals(99.0, place.resources["structure"], 1e-9)
        assertTrue(apparatus.engineeringProject != null)
    }

    @Test
    fun repairPreservesOperationalStorageWhileConstructionDoesNot() = withInitializedGameState { state ->
        val storage = state.places.values.asSequence().flatMap { it.apparatuses.asSequence() }
            .first { it.isStorage }
        val materials = Resources("structure" to 1.0)
        storage.engineeringProject = EngineeringProject(
            construction = false,
            engineer = state.playerName,
            materials = materials,
            requiredManHours = 48.0,
            targetDurability = 70.0,
            storageWasOperational = true
        )
        assertTrue(storage.isStorage)
        storage.engineeringProject = storage.engineeringProject!!.copy(construction = true)
        assertTrue(!storage.isStorage)
    }

    @Test
    fun competingRegisteredRequestsCanRefuteRegardlessOfSchedule() = withInitializedGameState { state ->
        val place = suitableWorkplace(state)
        val speaker = state.player
        val recipient = state.characters.keys.first { it != speaker.name }
        val proposed = Request(
            Wait(recipient, place.name, state),
            hashSetOf(recipient),
            executeTime = state.time + 100
        )
        val agenda = MeetingAgenda(AgendaType.REQUEST, "proposal", attachedRequest = proposed)
        val competing = Request(
            Wait(recipient, place.name, state),
            hashSetOf(recipient),
            executeTime = state.time + 1000
        )
        val originalAgenda = MeetingAgenda(AgendaType.REQUEST, speaker.name, attachedRequest = competing)
        val proposal = NewAgenda(speaker.name, place.name, state).apply { this.agenda = originalAgenda }
        val info = Information(type = InformationType.ACTION, action = proposal).apply {
            knownTo.add(speaker.name)
        }
        val meeting = budgetMeeting(place, place.responsibleDivision!!)
        competing.generateName()

        assertEquals(0.0, agenda.effectivity(state, meeting, info, speaker).first)
        state.requests[competing.name] = competing
        val evaluation = agenda.effectivityEvaluation(state, meeting, info, speaker)
        assertTrue(evaluation.effectivity < 0.0)
        assertTrue(evaluation.reasons.any { it.localizationKey == "AddInfoEffectivityTooltipUI-RequestBusy" })

        competing.completed = true
        assertEquals(0.0, agenda.effectivity(state, meeting, info, speaker).first)
    }

    @Test
    fun authorPerformanceEvidenceAppliesToEveryAgendaAndExistingPlanners() = withInitializedGameState { state ->
        val place = suitableWorkplace(state)
        val division = state.parties[place.responsibleDivision]!!
        val author = place.manager ?: division.leader!!
        val speakerName = division.members.first { it != author }
        val speaker = state.characters[speakerName]!!
        val meeting = Meeting(
            time = state.time,
            type = Meeting.MeetingType.DIVISION_DAILY_CONFERENCE,
            scheduledCharacters = hashSetOf(speakerName, author),
            place = place.name,
            currentCharacters = hashSetOf(speakerName, author)
        ).apply {
            involvedParty = division.name
        }
        val apparatus = place.apparatuses.first()

        fun performanceInformation(durability: Double) = Information(
            type = InformationType.APPARATUS,
            tgtTime = state.time,
            tgtPlace = place.name,
            tgtApparatusID = apparatus.ID,
            variables = hashMapOf("durability" to durability)
        ).apply {
            life = ReadOnly.const("InfoLifetime")
            knownTo.add(speakerName)
        }

        val positiveInformation = performanceInformation(100.0)
        val negativeInformation = performanceInformation(10.0)
        state.addInformation(positiveInformation)
        state.addInformation(negativeInformation)

        AgendaType.values().forEach { type ->
            val agenda = MeetingAgenda(type, author)
            val positive = agenda.effectivityEvaluation(state, meeting, positiveInformation, speaker)
            val negative = agenda.effectivityEvaluation(state, meeting, negativeInformation, speaker)
            assertTrue(positive.effectivity > 0.0, "$type should be supported by positive evidence about its author")
            assertTrue(negative.effectivity < 0.0, "$type should be refuted by negative evidence about its author")
            assertTrue(
                positive.reasons.any { it.localizationKey == "AddInfoEffectivityTooltipUI-PersonPerformance" },
                "$type should identify author-performance evidence in its explanation"
            )
        }

        val agenda = MeetingAgenda(AgendaType.APPOINT_MEETING, author)
        val supportPrediction = PredictedAgendaSupport(meeting, agenda, support = true)
        val refutePrediction = supportPrediction.copy(support = false)
        assertTrue(
            positiveInformation.name in AgendaSupportPlanner.recommendInformationKeys(
                state,
                speakerName,
                listOf(supportPrediction)
            )
        )
        assertTrue(
            negativeInformation.name in AgendaSupportPlanner.recommendInformationKeys(
                state,
                speakerName,
                listOf(refutePrediction)
            )
        )
        assertTrue(
            positiveInformation.name in PrivateMeetingAgendaSupportPlanner.recommendInformationKeys(
                state,
                speakerName,
                listOf(supportPrediction)
            )
        )
        assertTrue(
            negativeInformation.name in PrivateMeetingAgendaSupportPlanner.recommendInformationKeys(
                state,
                speakerName,
                listOf(refutePrediction)
            )
        )
    }

    @Test
    fun relationshipThresholdsUseBaseValuesAndEthosPathosOffsets() = withInitializedGameState { state ->
        val speakerName = state.characters.keys.first()
        val character = state.characters[speakerName]!!
        val praiseBase = ReadOnly.const("DivisionLeaderPraiseMutualityThreshold")
        val denounceBase = ReadOnly.const("DivisionLeaderDenounceMutualityThreshold")

        character.stats = Stat(logos = 10, ethos = 10, pathos = 10)
        assertEquals(praiseBase, AgendaRelationshipThresholds.praiseThreshold(character, praiseBase))
        assertEquals(denounceBase, AgendaRelationshipThresholds.denounceThreshold(character, denounceBase))
        character.stats = Stat(logos = 10, ethos = 10, pathos = 20)
        assertTrue(AgendaRelationshipThresholds.praiseThreshold(character, praiseBase) < praiseBase)
        assertTrue(AgendaRelationshipThresholds.denounceThreshold(character, denounceBase) > denounceBase)
        character.stats = Stat(logos = 10, ethos = 20, pathos = 10)
        assertTrue(AgendaRelationshipThresholds.praiseThreshold(character, praiseBase) > praiseBase)
        assertTrue(AgendaRelationshipThresholds.denounceThreshold(character, denounceBase) < denounceBase)

        character.stats = Stat(logos = 10, ethos = 10, pathos = 10)
        assertEquals(
            ReadOnly.const("PrivateDenounceMutualityThreshold"),
            PrivateMeetingAgendaSupportPlanner.denounceThresholdForTalk(state, speakerName, emptyList())
        )
        character.stats = Stat(logos = 10, ethos = 10, pathos = 20)
        assertTrue(
            PrivateMeetingAgendaSupportPlanner.denounceThresholdForTalk(state, speakerName, emptyList()) >
                ReadOnly.const("PrivateDenounceMutualityThreshold")
        )
    }

    @Test
    fun exhaustedGeneratedNamePoolUsesUniqueFallback() = withInitializedGameState { _ ->
        val nameModifiers = ReadOnly.getAllPropsFromBundle("nameModifier").values
        val maleNames = ReadOnly.getAllPropsFromBundle("maleNames").values
        val availableNames = maleNames.flatMap { baseName ->
            nameModifiers.map { modifier -> modifier.toString().format(baseName.toString()) }
        }.toSet()
        CharacterGenerator.generatedNames.addAll(availableNames)

        val characterId = CharacterGenerator.generateName(isMale = true)
        val generatedName = ReadOnly.charProp(characterId)

        assertTrue(generatedName !in availableNames)
        assertTrue(generatedName in CharacterGenerator.generatedNames)
    }

    @Test
    fun budgetEvidenceProducesSignedPersuasiveness() = withInitializedGameState { state ->
        assertEquals(5.0, ReadOnly.const("AgendaPersuasivenessMax"))
        resourceEvidenceRewardsBudgetsCloserToExpectedConsumption(state)
        workforceEvidenceRewardsBudgetChangesMatchingStaffingNeeds(state)
        cabinetBudgetEvidenceUsesTheWorkplacesShareOfItsDivisionAllocation(state)
        otherAgendaEvidenceIsSpecificAndSigned(state)
        policyChangeEvidenceTracksAffectedMembersAndDomain(state)
    }

    private fun resourceEvidenceRewardsBudgetsCloserToExpectedConsumption(state: GameState) {
        val place = suitableWorkplace(state)
        val workplaceParty = place.workplaceParty!!
        val division = state.parties[place.responsibleDivision]!!
        val expected = Resources()
        place.apparatuses.forEach { apparatus ->
            expected += apparatus.hourlyOperationBudget *
                    place.workHoursLength * ReadOnly.constInt("quarterInDays")
        }
        val resource = expected.keys.first { expected[it] > 0.0 }
        val standardAllocation = workplaceParty.standardBudget.value[workplaceParty.name]!!
        val currentAllocation = Resources(standardAllocation.toHashMap().apply {
            put(resource, expected[resource] * 0.25)
        })
        val supportedAllocation = Resources(standardAllocation.toHashMap().apply {
            put(resource, expected[resource])
        })
        division.budget = Budget(hashMapOf(workplaceParty.name to currentAllocation))

        val meeting = budgetMeeting(place, division.name)
        val agenda = MeetingAgenda(
            AgendaType.BUDGET_PROPOSAL,
            "proposal",
            attachedBudget = Budget(hashMapOf(workplaceParty.name to supportedAllocation))
        )
        val info = Information(
            type = InformationType.RESOURCES,
            tgtPlace = place.name,
            resources = Resources()
        )

        assertTrue(agenda.effectivity(state, meeting, info, state.player).first > 0.0)

        division.budget = Budget(hashMapOf(workplaceParty.name to supportedAllocation))
        agenda.attachedBudget = Budget(hashMapOf(workplaceParty.name to currentAllocation))
        assertTrue(agenda.effectivity(state, meeting, info, state.player).first < 0.0)
    }

    private fun workforceEvidenceRewardsBudgetChangesMatchingStaffingNeeds(state: GameState) {
        val place = suitableWorkplace(state)
        val workplaceParty = place.workplaceParty!!
        val division = state.parties[place.responsibleDivision]!!
        val idealWorkers = place.apparatuses.sumOf { it.idealWorker }
        val standardAllocation = workplaceParty.standardBudget.value[workplaceParty.name]!!
        val currentAllocation = Resources(standardAllocation.toHashMap())
        val increasedAllocation = Resources(standardAllocation.toHashMap().apply {
            put("water", standardAllocation["water"] * 1.5)
            put("ration", standardAllocation["ration"] * 1.5)
        })
        division.budget = Budget(hashMapOf(workplaceParty.name to currentAllocation))

        val meeting = budgetMeeting(place, division.name)
        val agenda = MeetingAgenda(
            AgendaType.BUDGET_PROPOSAL,
            "proposal",
            attachedBudget = Budget(hashMapOf(workplaceParty.name to increasedAllocation))
        )
        val info = Information(
            type = InformationType.HUMAN_RESOURCES,
            tgtPlace = place.name,
            amount = idealWorkers - 1
        )

        assertTrue(agenda.effectivity(state, meeting, info, state.player).first > 0.0)

        agenda.attachedBudget = Budget(hashMapOf(workplaceParty.name to currentAllocation * 0.5))
        assertTrue(agenda.effectivity(state, meeting, info, state.player).first < 0.0)
    }

    private fun cabinetBudgetEvidenceUsesTheWorkplacesShareOfItsDivisionAllocation(state: GameState) {
        val place = suitableWorkplace(state)
        val division = state.parties[place.responsibleDivision]!!
        val cabinet = state.parties["cabinet"]!!
        val idealWorkers = place.apparatuses.sumOf { it.idealWorker }
        val standardBudget = cabinet.standardBudget
        val currentValues = hashMapOf<String, Resources>()
        val proposedValues = hashMapOf<String, Resources>()
        standardBudget.value.forEach { (partyName, allocation) ->
            currentValues[partyName] = Resources(allocation.toHashMap())
            proposedValues[partyName] = Resources(allocation.toHashMap())
        }
        val currentBudget = Budget(currentValues)
        val proposedBudget = Budget(proposedValues)
        val divisionAllocation = proposedBudget.value[division.name]!!
        divisionAllocation["water"] = divisionAllocation["water"] * 1.5
        divisionAllocation["ration"] = divisionAllocation["ration"] * 1.5
        cabinet.budget = currentBudget

        val meeting = budgetMeeting(place, cabinet.name)
        val agenda = MeetingAgenda(
            AgendaType.BUDGET_PROPOSAL,
            "proposal",
            attachedBudget = proposedBudget
        )
        val info = Information(
            type = InformationType.HUMAN_RESOURCES,
            tgtPlace = place.name,
            amount = idealWorkers - 1
        )

        assertTrue(agenda.effectivity(state, meeting, info, state.player).first > 0.0)
    }

    private fun otherAgendaEvidenceIsSpecificAndSigned(state: GameState) {
        val place = suitableWorkplace(state)
        val division = state.parties[place.responsibleDivision]!!
        val candidate = division.members.first { state.characters[it]?.type != Character.Type.ANON }
        val speaker = state.characters.values.first { it.name != candidate }
        val source = state.characters.values.first { it.name != candidate && it.name != speaker.name }
        val apparatus = place.apparatuses.first { it.idealWorker > 0 }

        val meeting = Meeting(
            time = state.time,
            type = Meeting.MeetingType.TALK,
            scheduledCharacters = hashSetOf(),
            place = place.name,
            currentCharacters = hashSetOf(speaker.name, source.name)
        ).apply {
            involvedParty = division.name
        }

        val repairInformation = Information(
            author = source.name,
            creationTime = state.time,
            type = InformationType.ACTION,
            tgtTime = state.time,
            tgtPlace = place.name,
            tgtCharacter = candidate,
            action = Repair(candidate, place.name, apparatus.ID)
        )
        val praise = MeetingAgenda(
            AgendaType.PRAISE,
            speaker.name,
            subjectParams = hashMapOf("character" to candidate)
        )
        val originalMutuality = state.getMutuality(speaker.name, source.name)
        state.setMutuality(
            speaker.name,
            source.name,
            ReadOnly.const("mutualityMax") - originalMutuality
        )
        val trustedEvidence = praise.effectivity(state, meeting, repairInformation, speaker).first
        state.setMutuality(speaker.name, source.name, -state.getMutuality(speaker.name, source.name))
        val distrustedEvidence = praise.effectivity(state, meeting, repairInformation, speaker).first
        assertTrue(trustedEvidence > distrustedEvidence)
        repairInformation.author = null

        val repeatedAgenda = MeetingAgenda(
            AgendaType.PRAISE,
            speaker.name,
            subjectParams = hashMapOf("character" to candidate)
        )
        val firstReport = repairInformation.copy(author = null)
        state.addInformation(firstReport)
        val firstScore = repeatedAgenda.effectivity(state, meeting, firstReport, speaker).first
        repeatedAgenda.informationKeys.add(firstReport.name)
        val duplicateReport = firstReport.copy()
        val repeatedScore = repeatedAgenda.effectivity(state, meeting, duplicateReport, speaker).first
        assertTrue(repeatedScore in 0.0..firstScore)
        assertTrue(repeatedScore < firstScore)

        val manager = place.manager ?: division.leader!!
        val fireAgenda = MeetingAgenda(
            AgendaType.FIRE_MANAGER,
            speaker.name,
            subjectParams = hashMapOf("character" to manager)
        )
        val apparatusReport = Information(
            type = InformationType.APPARATUS,
            tgtPlace = place.name,
            tgtApparatusID = apparatus.ID,
            variables = hashMapOf("durability" to 10.0)
        )
        val freshFireScore = fireAgenda.effectivity(state, meeting, apparatusReport, speaker).first
        apparatusReport.life = 0.0
        assertTrue(freshFireScore > 0.0)
        assertEquals(0.0, fireAgenda.effectivity(state, meeting, apparatusReport, speaker).first)

        val request = Request(
            Repair(speaker.name, place.name, apparatus.ID),
            issuedTo = hashSetOf(speaker.name),
            issuedBy = hashSetOf(source.name),
            executeTime = state.time
        )
        val requestAgenda = MeetingAgenda(
            AgendaType.REQUEST,
            speaker.name,
            attachedRequest = request
        )
        val wornApparatusReport = Information(
            type = InformationType.APPARATUS,
            tgtPlace = place.name,
            tgtApparatusID = apparatus.ID,
            tgtTime = state.time,
            variables = hashMapOf("durability" to 10.0)
        )
        val healthyApparatusReport = wornApparatusReport.copy(
            variables = hashMapOf("durability" to 100.0)
        )
        assertTrue(requestAgenda.effectivity(state, meeting, wornApparatusReport, speaker).first > 0.0)
        assertTrue(requestAgenda.effectivity(state, meeting, healthyApparatusReport, speaker).first < 0.0)

        val proof = Information(
            type = InformationType.ACTION,
            tgtTime = state.time,
            tgtPlace = place.name,
            tgtCharacter = speaker.name,
            action = Repair(source.name, place.name, apparatus.ID)
        )
        assertTrue(requestAgenda.effectivity(state, meeting, proof, speaker).first < 0.0)
        val proofAgenda = MeetingAgenda(
            AgendaType.PROOF_OF_WORK,
            speaker.name,
            attachedRequest = request
        )
        assertTrue(proofAgenda.effectivity(state, meeting, proof, speaker).first > 0.0)

        val destination = state.places.values.first { it.name != place.name }
        val transferAction = OfficialResourceTransfer(
            speaker.name,
            place.name,
            destination.name,
            Resources("water" to 10.0)
        )
        val transferAgenda = MeetingAgenda(
            AgendaType.REQUEST,
            speaker.name,
            attachedRequest = Request(
                transferAction,
                issuedTo = hashSetOf(speaker.name),
                issuedBy = hashSetOf(source.name),
                executeTime = state.time
            )
        )
        val availableAtSource = Information(
            type = InformationType.RESOURCES,
            tgtTime = state.time,
            tgtPlace = place.name,
            resources = Resources("water" to 20.0)
        )
        val alreadyAtDestination = Information(
            type = InformationType.RESOURCES,
            tgtTime = state.time,
            tgtPlace = destination.name,
            resources = Resources("water" to 20.0)
        )
        assertTrue(transferAgenda.effectivity(state, meeting, availableAtSource, speaker).first > 0.0)
        assertTrue(transferAgenda.effectivity(state, meeting, alreadyAtDestination, speaker).first < 0.0)

        val examineAgenda = MeetingAgenda(
            AgendaType.REQUEST,
            speaker.name,
            attachedRequest = Request(
                Examine(speaker.name, place.name, InformationType.RESOURCES),
                issuedTo = hashSetOf(speaker.name),
                issuedBy = hashSetOf(source.name),
                executeTime = state.time
            )
        )
        val existingResourceReport = Information(
            type = InformationType.RESOURCES,
            tgtTime = state.time,
            tgtPlace = place.name
        )
        assertTrue(examineAgenda.effectivity(state, meeting, existingResourceReport, speaker).first < 0.0)
        existingResourceReport.life = 0.0
        assertTrue(examineAgenda.effectivity(state, meeting, existingResourceReport, speaker).first > 0.0)

        val setWorkersAction = SetWorkers(
            speaker.name,
            place.name,
            apparatus.idealWorker,
            apparatus.ID
        )
        val staffingAgenda = MeetingAgenda(
            AgendaType.REQUEST,
            speaker.name,
            attachedRequest = Request(
                setWorkersAction,
                issuedTo = hashSetOf(speaker.name),
                issuedBy = hashSetOf(source.name),
                executeTime = state.time
            )
        )
        val apparatusWorkers = apparatus.idealWorker / 2.0
        val staffingReport = Information(
            type = InformationType.APPARATUS,
            tgtTime = state.time,
            tgtPlace = place.name,
            tgtApparatusID = apparatus.ID,
            variables = hashMapOf(
                "currentWorker" to apparatusWorkers,
                "idealWorker" to apparatus.idealWorker.toDouble()
            )
        )
        assertTrue(staffingAgenda.effectivity(state, meeting, staffingReport, speaker).first > 0.0)

        val salaryAction = Salary(speaker.name, division.home!!)
        val requiredSalary =
            Salary.standardQuarterlyRate(division.type) * (division.members - speaker.name).size
        val salaryAgenda = MeetingAgenda(
            AgendaType.REQUEST,
            speaker.name,
            attachedRequest = Request(
                salaryAction,
                issuedTo = hashSetOf(speaker.name),
                issuedBy = hashSetOf(source.name),
                executeTime = state.time
            )
        )
        val salaryResources = Information(
            type = InformationType.RESOURCES,
            tgtTime = state.time,
            tgtPlace = division.home!!,
            resources = requiredSalary
        )
        assertTrue(salaryAgenda.effectivity(state, meeting, salaryResources, speaker).first > 0.0)
        salaryResources.resources = Resources()
        assertTrue(salaryAgenda.effectivity(state, meeting, salaryResources, speaker).first < 0.0)

        val wrongRequestAgenda = MeetingAgenda(
            AgendaType.PROOF_OF_WORK,
            speaker.name,
            attachedRequest = Request(
                Repair(speaker.name, place.name, "${apparatus.ID}_other"),
                issuedTo = hashSetOf(speaker.name),
                issuedBy = hashSetOf(source.name),
                executeTime = state.time
            )
        )
        assertEquals(0.0, wrongRequestAgenda.effectivity(state, meeting, proof, speaker).first)

        val pastPromiseRequest = Request(
            Repair(speaker.name, place.name, apparatus.ID),
            issuedTo = hashSetOf(speaker.name),
            issuedBy = hashSetOf(source.name)
        ).apply { completed = true }
        val pastPromise = NewAgenda(speaker.name, place.name).apply {
            agenda = MeetingAgenda(
                AgendaType.PROMISE,
                speaker.name,
                attachedRequest = pastPromiseRequest
            )
        }
        val pastPromiseInfo = Information(
            type = InformationType.ACTION,
            tgtCharacter = speaker.name,
            action = pastPromise
        )
        val promiseAgenda = MeetingAgenda(
            AgendaType.PROMISE,
            speaker.name,
            attachedRequest = request
        )
        assertTrue(promiseAgenda.effectivity(state, meeting, pastPromiseInfo, speaker).first > 0.0)
        pastPromiseRequest.completed = false
        assertEquals(0.0, promiseAgenda.effectivity(state, meeting, pastPromiseInfo, speaker).first)

        val nomineeAgenda = MeetingAgenda(
            AgendaType.NOMINATE,
            speaker.name,
            subjectParams = hashMapOf("character" to candidate)
        )
        assertTrue(nomineeAgenda.effectivity(state, meeting, repairInformation, speaker).first > 0.0)
        val partyPraise = MeetingAgenda(
            AgendaType.PRAISE_PARTY,
            speaker.name,
            subjectParams = hashMapOf("party" to division.name)
        )
        val partyDenounce = MeetingAgenda(
            AgendaType.DENOUNCE_PARTY,
            speaker.name,
            subjectParams = hashMapOf("party" to division.name)
        )
        assertTrue(partyPraise.effectivity(state, meeting, repairInformation, speaker).first > 0.0)
        assertTrue(partyDenounce.effectivity(state, meeting, repairInformation, speaker).first < 0.0)
        assertEquals(
            0.0,
            MeetingAgenda(AgendaType.APPOINT_MEETING, speaker.name)
                .effectivity(state, meeting, repairInformation, speaker).first
        )
    }

    private fun policyChangeEvidenceTracksAffectedMembersAndDomain(state: GameState) {
        val party = state.parties.values.first {
            it.type == Party.Type.WORKPLACE && it.leader != null && it.members.size >= 3
        }
        val leader = party.leader!!
        val beneficiary = party.members.first {
            it != leader && state.characters[it]?.type != Character.Type.ANON
        }
        val harmed = party.members.first { it != leader && it != beneficiary }
        state.characters[beneficiary]!!.reliant = 1
        state.characters[harmed]!!.reliant = 0

        val meeting = Meeting(
            time = state.time,
            type = Meeting.MeetingType.DIVISION_DAILY_CONFERENCE,
            scheduledCharacters = hashSetOf(),
            place = party.home!!,
            currentCharacters = hashSetOf(leader, beneficiary, harmed)
        ).apply {
            involvedParty = party.name
        }
        val agenda = MeetingAgenda(
            AgendaType.POLICY_CHANGE,
            leader,
            subjectParams = hashMapOf("policy" to "paternityLeave")
        )

        val beneficiaryInformation = Information(
            type = InformationType.ACTION,
            tgtTime = state.time,
            tgtCharacter = beneficiary
        )
        val harmfulInformation = Information(
            type = InformationType.ACTION,
            tgtTime = state.time,
            tgtCharacter = harmed
        )
        assertTrue(
            agenda.effectivity(state, meeting, beneficiaryInformation, state.characters[beneficiary]!!).first > 0.0
        )
        assertTrue(
            agenda.effectivity(state, meeting, harmfulInformation, state.characters[harmed]!!).first < 0.0
        )

        val unrelatedInformation = Information(
            type = InformationType.ACTION,
            tgtTime = state.time,
            tgtCharacter = state.characters.keys.first { it !in party.members }
        )
        assertEquals(
            0.0,
            agenda.effectivity(state, meeting, unrelatedInformation, state.player).first
        )
    }

    private fun suitableWorkplace(state: GameState): Place =
        state.places.values.first {
            it.workplaceParty != null &&
                    it.responsibleDivision != null &&
                    it.workHoursLength > 0 &&
                    it.apparatuses.any { apparatus -> apparatus.idealWorker > 0 }
        }

    private fun budgetMeeting(place: Place, divisionName: String) = Meeting(
        time = 0,
        type = Meeting.MeetingType.BUDGET_PROPOSAL,
        scheduledCharacters = hashSetOf(),
        place = place.name
    ).apply {
        involvedParty = divisionName
    }

    private fun withInitializedGameState(test: (GameState) -> Unit) {
        val workingDirectory = Files.createTempDirectory("budget-effectivity-test")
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
                try {
                    Files.walk(workingDirectory).use { paths ->
                        paths.sorted(Comparator.reverseOrder<Path>())
                            .forEach { Files.deleteIfExists(it) }
                    }
                } finally {
                    CharacterGenerator.generatedNames.clear()
                }
            }
        }
    }
}
