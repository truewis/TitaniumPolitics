package com.titaniumPolitics.game.core

import com.titaniumPolitics.game.debugTools.Logger
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.ArrayDeque

internal object PipeNetworkGenerator {
    private data class Endpoint(
        val place: Place,
        val production: Map<String, Double>,
        val demand: Map<String, Double>,
        val storage: Set<String>
    )

    private data class Connection(val source: Endpoint, val destination: Endpoint, val resource: String)
    private data class PipeKey(val place: String, val resource: String)
    private data class PlannedPipe(var load: Double, var name: String)
    private const val CARGO = "__solidCargo"

    fun generate(state: GameState, freeSpace: Map<String, Double>, durability: Double) {
        val availableSpace = freeSpace.toMutableMap()
        val endpoints = state.places.values
            .filter { !it.name.startsWith("corridor_") && !it.name.startsWith("home_") }
            .map { place ->
                val production = mutableMapOf<String, Double>()
                val demand = mutableMapOf<String, Double>()
                val storage = mutableSetOf<String>()
                place.apparatuses.forEach { apparatus ->
                    val data = ReadOnly.appJson[apparatus.name]!!.jsonObject
                    fun collect(field: String, into: MutableMap<String, Double>) {
                        data[field]?.jsonObject?.forEach { (key, value) ->
                            val category = when {
                                isPipeResource(key) -> key
                                key != "energy" -> CARGO
                                else -> return@forEach
                            }
                            into[category] = (into[category] ?: 0.0) + value.jsonPrimitive.double * ReadOnly.S_PER_HR
                        }
                    }
                    collect("idealProduction", production)
                    collect("idealConsumption", demand)
                    collect("idealDistribution", demand)
                    val waterWages = apparatus.idealWorker * apparatus.laborValuePerHour *
                        ReadOnly.const("WorkerWaterConsumptionRate") * ReadOnly.S_PER_HR
                    if (waterWages > 0) demand["water"] = (demand["water"] ?: 0.0) + waterWages
                    if (waterWages > 0) demand[CARGO] = (demand[CARGO] ?: 0.0) + waterWages
                    data["variables"]?.jsonObject?.get("storageType")?.jsonPrimitive?.contentOrNull
                        ?.takeIf { it != "energy" }?.let { storage.add(if (isPipeResource(it)) it else CARGO) }
                }
                Endpoint(place, production, demand, storage)
            }.sortedBy { it.place.name }
        val resources = endpoints.flatMap { it.production.keys + it.demand.keys + it.storage }.toSortedSet()
        val planned = mutableMapOf<PipeKey, PlannedPipe>()

        fun manway(corridor: String): Apparatus? = state.places[corridor]?.connectedPlaces
            ?.asSequence()?.mapNotNull(state.places::get)
            ?.flatMap { it.apparatuses.asSequence() }
            ?.firstOrNull { it.ID.endsWith("_$corridor") && it.name in Apparatus.MANWAY_NAMES }

        fun extraSpace(corridor: String): Double =
            if (manway(corridor)?.name == "manwayI") kotlin.math.PI * 12.0 else 0.0

        fun widen(corridor: String) {
            val paired = state.places[corridor]?.connectedPlaces
                ?.firstOrNull { it.startsWith("corridor_") }
            listOfNotNull(corridor, paired).forEach { segment ->
                val app = manway(segment)
                if (app?.name == "manwayI") {
                    app.name = "manwayII"
                    app.ID = "manwayII_$segment"
                    availableSpace[segment]?.let { availableSpace[segment] = it + kotlin.math.PI * 12.0 }
                }
            }
        }

        fun pipe(resource: String, load: Double, place: String): Apparatus {
            if (resource == CARGO) {
                val location = state.places.getValue(place)
                val steep = location.name.startsWith("corridor_") &&
                    location.connectedPlaces.mapNotNull(state.places::get)
                        .any { location.slopeTo(it) > 0.15 }
                return Apparatus().apply {
                    name = if (steep) "elevatorCrane" else "railway"
                    this.durability = durability
                }
            }
            val prefix = if (resource in ReadOnly.gasJson.keys) "gasPipe" else "liquidPipe"
            val tiers = listOf("I", "II", "III").map { tier ->
                Apparatus().apply { name = prefix + tier; this.durability = durability }
            }
            return tiers.firstOrNull { it.baseThroughput >= load } ?: tiers.last()
        }

        fun path(source: String, destination: String, resource: String, load: Double): List<String>? {
            val previous = mutableMapOf<String, String?>()
            val queue = ArrayDeque<String>()
            previous[source] = null
            queue.add(source)
            while (queue.isNotEmpty()) {
                val current = queue.removeFirst()
                if (current == destination) break
                state.places[current]!!.connectedPlaces.sorted().forEach { next ->
                    if (next in previous) return@forEach
                    val nextPlace = state.places[next] ?: return@forEach
                    if (nextPlace.name.startsWith("home_")) return@forEach
                    if (next.startsWith("corridor_")) {
                        val remaining = availableSpace[next] ?: return@forEach
                        val old = planned[PipeKey(next, resource)]
                        val oldSpace = old?.let { pipe(resource, it.load, next).spaceConsumption } ?: 0.0
                        val neededSpace = pipe(resource, (old?.load ?: 0.0) + load, next).spaceConsumption - oldSpace
                        val widening = if (resource == CARGO) extraSpace(next) else 0.0
                        if (neededSpace > remaining + widening + 1e-9) return@forEach
                    }
                    previous[next] = current
                    queue.add(next)
                }
            }
            if (destination !in previous) return null
            val result = mutableListOf<String>()
            var current: String? = destination
            while (current != null) {
                result.add(current)
                current = previous[current]
            }
            return result.asReversed()
        }

        fun install(route: List<String>, resource: String, load: Double) {
            route.forEach { name ->
                val key = PipeKey(name, resource)
                val old = planned[key]
                val oldSpace = old?.let { pipe(resource, it.load, name).spaceConsumption } ?: 0.0
                val newLoad = (old?.load ?: 0.0) + load
                val chosen = pipe(resource, newLoad, name)
                if (resource == CARGO && name.startsWith("corridor_") &&
                    (chosen.name == "railway" || chosen.spaceConsumption - oldSpace > (availableSpace[name] ?: 0.0))) {
                    widen(name)
                }
                availableSpace[name]?.let { availableSpace[name] = it - (chosen.spaceConsumption - oldSpace) }
                planned[key] = PlannedPipe(newLoad, chosen.name)
            }
        }

        resources.forEach { resource ->
            val sources = endpoints.filter { endpoint ->
                val treasurer = endpoint.place.workplaceParty?.treasurer
                val character = treasurer?.let(state.characters::get)
                (endpoint.production.getOrDefault(resource, 0.0) > 0 || resource in endpoint.storage) &&
                    endpoint.place.responsibleDivision != null &&
                    endpoint.place.responsibleDivision == character?.division?.name
            }
            val destinations = endpoints.filter {
                it.demand.getOrDefault(resource, 0.0) > 0 || resource in it.storage
            }
            val connections = linkedSetOf<Connection>()
            fun eligible(source: Endpoint, destination: Endpoint): Boolean {
                if (source == destination) return false
                val treasurer = source.place.workplaceParty?.treasurer ?: return false
                return source.place.shortestPathAndTimeTo(destination.place.name, treasurer) != null
            }
            fun shortest(source: Endpoint, targets: List<Endpoint>): Endpoint? =
                targets.asSequence().filter { eligible(source, it) }
                    .mapNotNull { target -> path(source.place.name, target.place.name, resource, 0.0)?.let { target to it.size } }
                    .minWithOrNull(compareBy<Pair<Endpoint, Int>> { it.second }.thenBy { it.first.place.name })?.first

            sources.forEach { source ->
                shortest(source, destinations)?.let { connections.add(Connection(source, it, resource)) }
            }
            destinations.forEach { destination ->
                val best = sources.asSequence().filter { eligible(it, destination) }
                    .mapNotNull { source ->
                        path(source.place.name, destination.place.name, resource, 0.0)?.let { source to it.size }
                    }.minWithOrNull(compareBy<Pair<Endpoint, Int>> { it.second }.thenBy { it.first.place.name })
                best?.first?.let { connections.add(Connection(it, destination, resource)) }
            }
            val components = mutableMapOf<String, String>()
            fun root(name: String): String {
                var current = name
                while (components.getOrPut(current) { current } != current) current = components.getValue(current)
                return current
            }
            fun join(connection: Connection) {
                val a = root(connection.source.place.name)
                val b = root(connection.destination.place.name)
                if (a != b) components[a] = b
            }
            connections.forEach(::join)
            val bridges = sources.flatMap { source ->
                destinations.mapNotNull { destination ->
                    if (!eligible(source, destination)) return@mapNotNull null
                    val route = path(source.place.name, destination.place.name, resource, 0.0) ?: return@mapNotNull null
                    Connection(source, destination, resource) to route.size
                }
            }.sortedWith(compareBy<Pair<Connection, Int>> { it.second }
                .thenBy { it.first.source.place.name }.thenBy { it.first.destination.place.name })
            bridges.forEach { (connection, _) ->
                if (root(connection.source.place.name) != root(connection.destination.place.name)) {
                    connections.add(connection)
                    join(connection)
                }
            }
            connections.forEach { connection ->
                val destinationDemand = connection.destination.demand.getOrDefault(resource, 0.0)
                val load = if (destinationDemand > 0) {
                    destinationDemand / connections.count { it.destination == connection.destination }
                } else {
                    connection.source.production.getOrDefault(resource, 0.0) /
                        connections.count { it.source == connection.source && it.destination.demand.getOrDefault(resource, 0.0) <= 0 }
                }
                val route = path(connection.source.place.name, connection.destination.place.name, resource, load)
                if (route == null) {
                    Logger.write("No pipe capacity for $resource from ${connection.source.place.name} to ${connection.destination.place.name}.", Logger.LogLevel.WARNING)
                    return@forEach
                }
                install(route, resource, load)
            }
        }
        val mines = state.places.keys.filter {
            it.startsWith("mineVertical") || it.startsWith("mineHorizontal") || it.startsWith("excavationShaft")
        }.sorted()
        if (mines.isNotEmpty()) {
            val connected = mutableSetOf(mines.first())
            val remaining = mines.drop(1).toMutableSet()
            while (remaining.isNotEmpty()) {
                val best = connected.flatMap { source ->
                    remaining.mapNotNull { destination ->
                        path(source, destination, CARGO, 0.0)?.let { destination to it }
                    }
                }.minByOrNull { it.second.size } ?: break
                install(best.second, CARGO, 0.0)
                connected.add(best.first)
                remaining.remove(best.first)
            }
            if (remaining.isNotEmpty()) {
                Logger.write("Unable to connect cargo infrastructure to mine locations: $remaining", Logger.LogLevel.WARNING)
            }
        }
        planned.forEach { (key, plan) ->
            state.places[key.place]!!.apparatuses.add(Apparatus().apply {
                name = plan.name
                this.durability = durability
                ID = "${name}_${key.resource}_${key.place}"
                parameters["autonomousTransport"] = "true"
                if (key.resource == CARGO) parameters["autonomousCargo"] = "true"
                else parameters["resourceFilter"] = key.resource
            })
        }
    }

    private fun isPipeResource(resource: String): Boolean =
        resource in ReadOnly.gasJson.keys || resource in Apparatus.LIQUID_RESOURCE_KEYS
}
