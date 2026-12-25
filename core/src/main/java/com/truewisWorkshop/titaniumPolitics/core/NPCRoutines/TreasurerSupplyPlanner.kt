package com.titaniumPolitics.game.core.NPCRoutines

import com.titaniumPolitics.game.core.GameState
import com.titaniumPolitics.game.core.Apparatus
import com.titaniumPolitics.game.core.InformationType
import com.titaniumPolitics.game.core.Place
import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.core.Resources
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal fun transferableResourceShortage(place: Place, apparatus: Apparatus): String? {
    var shortage: String? = null
    (apparatus.currentConsumption + apparatus.currentDistribution).forEach { (resource, amount) ->
        if (resource != "energy" && place.resources[resource] < amount * ReadOnly.S_PER_HR) shortage = resource
    }
    return shortage
}

internal object TreasurerSupplyPlanner {
    private const val HORIZON_HOURS = 10.0
    private const val INFO_MAX_AGE = 60
    private const val MIN_AMOUNT = 1e-6

    data class Delivery(val destination: String, val resources: Resources, val urgency: Double)

    private fun demand(place: Place): Resources {
        val total = Resources()
        place.apparatuses.filter { it.plannedWorker > 0 && it.durability > 0 }.forEach { app ->
            val staffing = if (app.idealWorker > 0) app.plannedWorker.toDouble() / app.idealWorker else 1.0
            val efficiency = if (staffing <= 1.0) staffing else 1.0 + (staffing - 1.0) / 2.0
            val project = app.engineeringProject
            val hours = if (project == null) HORIZON_HOURS else minOf(
                HORIZON_HOURS,
                (project.requiredManHours - project.completedManHours).coerceAtLeast(0.0) /
                    (project.idealWorkers * efficiency)
            )
            total += app.hourlyOperationResource * (ReadOnly.S_PER_HR * efficiency * hours)
            if (project == null) {
                val distribution = ReadOnly.appJson[app.name]!!.jsonObject["idealDistribution"]?.jsonObject
                distribution?.forEach { (resource, amount) ->
                    total[resource] += amount.jsonPrimitive.double * ReadOnly.S_PER_HR * efficiency * hours
                }
            }
            val wages = (2.0 * app.plannedWorker - app.idealWorker * efficiency) * app.laborValuePerHour *
                ReadOnly.const("WorkerWaterConsumptionRate") * ReadOnly.S_PER_HR * hours
            total["ration"] += wages
            total["water"] += wages
        }
        return total
    }

    fun knownStock(state: GameState, actor: String, source: Place, after: Int): Resources? =
        state.informations.values.asSequence()
            .filter {
                it.type == InformationType.RESOURCES && it.tgtPlace == source.name &&
                    it.tgtCharacter == null && actor in it.knownTo &&
                    it.tgtTime > after && state.time - it.tgtTime in 0..INFO_MAX_AGE
            }
            .maxByOrNull { it.tgtTime }?.resources

    fun delivery(
        state: GameState,
        actor: String,
        source: Place,
        destination: Place,
        stock: Resources
    ): Delivery? {
        val character = state.characters[actor] ?: return null
        if (source.workplaceParty?.treasurer != actor || source.responsibleDivision == null ||
            source.responsibleDivision != character.division?.name || destination.name == source.name ||
            destination.workplaceParty == null ||
            source.shortestPathAndTimeTo(destination.name, actor) == null
        ) return null

        val reserve = demand(source)
        val needed = demand(destination)
        val resources = Resources()
        var urgency = 0.0
        needed.forEach { (key, target) ->
            if (key == "energy" || target <= MIN_AMOUNT) return@forEach
            val shortage = (target - destination.resources[key]).coerceAtLeast(0.0)
            val surplus = (minOf(stock[key], source.resources[key]) - reserve[key]).coerceAtLeast(0.0)
            val amount = minOf(shortage, surplus)
            if (amount > MIN_AMOUNT) {
                resources[key] = amount
                urgency = maxOf(urgency, shortage / target)
            }
        }
        return if (resources.isEmpty()) null else Delivery(destination.name, resources, urgency)
    }

    fun choose(state: GameState, actor: String, source: Place, stock: Resources): Delivery? =
        state.places.values.asSequence()
            .mapNotNull { delivery(state, actor, source, it, stock) }
            .sortedWith(
                compareByDescending<Delivery> {
                    state.places[it.destination]!!.responsibleDivision == source.responsibleDivision
                }.thenByDescending { it.urgency }.thenBy { it.destination }
            ).firstOrNull()
}
