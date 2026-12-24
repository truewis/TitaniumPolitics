package com.titaniumPolitics.game.core

import com.titaniumPolitics.game.core.ReadOnly.S_PER_HR
import com.titaniumPolitics.game.core.ReadOnly.const
import com.titaniumPolitics.game.debugTools.Logger
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.util.*
import java.util.concurrent.ConcurrentHashMap
import kotlin.collections.emptyMap
import kotlin.math.exp
import kotlin.math.pow

/* Apparatus is a kind of building that can be used to produce and consume resources.
* It can also be used to absorb resources from the environment.
* It can also be used to distribute resources to the market.
* It belongs to a place.
* It has a durability. When durability is 0, it is broken. When durability is 100, it is brand new.
* It has a danger. When danger is 0, it is safe. When danger is 100, it creates accident every turn.
*
*
* */
@Serializable
class Apparatus {
    var laborValuePerHour = 1.0
    var plannedWorker = 0
    var currentWorker = 0
    var engineeringProject: EngineeringProject? = null
    var name = ""
    var ID = UUID.randomUUID().toString() //Since many apparatus have same name, they need an identifier.
    var durability = 0.0
        set(value) {
            field = when {
                value > const("DurabilityMax") -> const("DurabilityMax")
                value <= 0 -> 0.0//Damaged Apparatus Information is only stored in case of an accident.
                else -> value
            }
        }

    /**
     * Temperature of this apparatus. Updated every hour to be equal to the temperature of the place.
     * */
    var temperature = 300.0
    val statusText
        get() = status_durability + '\n' +
                status_temperature + '\n' +
                status_danger
    var status_durability = ""
    var status_temperature = ""
    var status_danger = ""

    val isStorage
        get() = definition.isStorage && (engineeringProject == null ||
                engineeringProject?.let { !it.construction && it.storageWasOperational } == true)
    val storageType: Pair<String, Double>
        get() {
            if (!isStorage) {
                Logger.write("$name is not a storage apparatus.")
                throw Exception("$name is not a storage apparatus.")
            }
            return definition.storageType!!
        }
    val isLogistics
        get() = definition.isLogistics
    val logisticsCapacityPerWorker: Double
        get() = if (!isLogistics) 0.0
        else definition.logisticsCapacityPerWorker

    /**
     * Per-instance parameter overrides. Used, for example, to specify which specific resource
     * a liquid or gas pipe is dedicated to (via the "resourceFilter" key).
     */
    var parameters: HashMap<String, String> = hashMapOf()

    /** True if this apparatus is part of the transport infrastructure system. */
    val isTransportInfrastructure: Boolean
        get() = definition.isTransportInfrastructure

    /** The transport type string, e.g. "railway", "powerLine", "liquidPipe", "manway". */
    val transportType: String?
        get() = definition.transportType

    /** Corridor cross-sectional space consumed by this apparatus (metres). */
    val spaceConsumption: Double
        get() = definition.spaceConsumption

    /**
     * The resource this apparatus can transport. For pipes, the instance-level parameter
     * "resourceFilter" takes precedence over the JSON-level variable so the same pipe type
     * can be re-used for different specific resources.
     */
    val resourceFilter: String?
        get() = parameters["resourceFilter"]
            ?: definition.resourceFilter

    /** Maximum slope (rise/run) this transport device can operate on. Null = no limit. */
    val maxSlopePct: Double?
        get() = definition.maxSlopePct

    /** Corridor radius provided by a manway apparatus (metres). Null if not a manway. */
    val corridorRadius: Double?
        get() = definition.corridorRadius

    /** True if this transport device works on worker power only (no autonomous throughput). */
    val manpowerOnly: Boolean
        get() = definition.manpowerOnly

    /** Throughput per assigned worker for manpower-based transport (units/hr). */
    val throughputPerWorker: Double
        get() = definition.throughputPerWorker

    /** Autonomous throughput at full efficiency for infrastructure-based transport (units/hr). */
    val baseThroughput: Double
        get() = definition.baseThroughput

    /** Actual throughput, accounting for efficiency and worker assignment. */
    val actualThroughput: Double
        get() = if (durability <= 0.0 || engineeringProject != null) 0.0
        else if (parameters["autonomousTransport"] == "true" || parameters["autonomousCargo"] == "true") baseThroughput
        else if (manpowerOnly) currentWorker * throughputPerWorker * netEfficiency
        else baseThroughput * netEfficiency

    /**
     * Returns true if this apparatus can transport the given resource key.
     * Gas resources are identified via ReadOnly.gasJson, liquids via a fixed set.
     */
    fun canCarryResource(resourceKey: String): Boolean {
        if (!isTransportInfrastructure) return false
        if (engineeringProject != null) return false
        if (durability <= 0.0) return false
        val filter = resourceFilter
        return when (transportType) {
            "powerLine" -> resourceKey == "energy"
            "liquidPipe" -> if (filter != null) filter == resourceKey
            else resourceKey in LIQUID_RESOURCE_KEYS
            "gasPipe" -> if (filter != null) filter == resourceKey
            else resourceKey in ReadOnly.gasJson.keys
            "manway", "pressurizer" -> false
            null -> false
            else -> { // railway, warehouse, cartPath, pneumaticTube, elevatorCrane
                if (filter != null) filter == resourceKey
                else resourceKey !in ReadOnly.gasJson.keys && resourceKey !in LIQUID_RESOURCE_KEYS && resourceKey != "energy"
            }
        }
    }

    companion object {
        private val definitions = ConcurrentHashMap<String, Definition>()


        /** Liquid resources that can be transported by liquid pipes. */
        val LIQUID_RESOURCE_KEYS = setOf("water", "cleanWater")
        /** Manway apparatus name variants (all tiers plus legacy name). */
        val MANWAY_NAMES = setOf("manway", "manwayI", "manwayII", "manwayIII")
    }

    private class Definition(val data: JsonObject) {
        private val variables = data["variables"]?.jsonObject

        val isStorage = variables?.get("storageType") != null
        val storageType = if (isStorage) {
            variables!!["storageType"]!!.jsonPrimitive.toString() to
                variables["storageAmount"]!!.jsonPrimitive.double
        } else {
            null
        }
        val isLogistics = variables?.get("logisticsCapacity") != null
        val logisticsCapacityPerWorker =
            variables?.get("logisticsCapacity")?.jsonPrimitive?.double ?: 0.0
        val isTransportInfrastructure = variables?.containsKey("transportType") == true
        val transportType = variables?.get("transportType")?.jsonPrimitive?.content
        val spaceConsumption = variables?.get("spaceConsumption")?.jsonPrimitive?.double ?: 0.0
        val resourceFilter = variables?.get("resourceFilter")?.jsonPrimitive?.content
        val maxSlopePct = variables?.get("maxSlopePct")?.jsonPrimitive?.double
        val corridorRadius = variables?.get("corridorRadius")?.jsonPrimitive?.double
        val manpowerOnly = variables?.get("manpowerOnly")?.jsonPrimitive?.boolean ?: false
        val throughputPerWorker = variables?.get("throughputPerWorker")?.jsonPrimitive?.double ?: 0.0
        val baseThroughput = variables?.get("baseThroughput")?.jsonPrimitive?.double ?: 0.0

        val baseDanger = data["baseDanger"]!!.jsonPrimitive.double
        val accidentTypes = data["accidentType"]?.jsonArray
            ?.map { AccidentType.valueOf(it.jsonPrimitive.content) }
            ?: emptyList()
        val tempCoef = data["tempCoef"]?.jsonPrimitive?.double ?: 0.0
        val maxTemp = data["maxTemp"]?.jsonPrimitive?.double ?: 4000.0
        val minTemp = data["minTemp"]?.jsonPrimitive?.double ?: 4.0
        val idealGasGeneration = resources("gasGeneration")
        val leakGas = data["leakGas"]?.jsonPrimitive?.content
        val idealAbsorption = resources("idealAbsorption")
        val idealProduction = resources("idealProduction")
        val idealConsumption = resources("idealConsumption")
        val idealDistribution = resources("idealDistribution")
        val idealHeatProduction = data["idealHeatProduction"]?.jsonPrimitive?.double ?: 0.0
        val idealWorker = data["idealWorker"]?.jsonPrimitive?.int ?: 0
        val durabilityTau = data["durabilityTau"]?.jsonPrimitive?.double

        private fun resources(key: String) = Resources(
            data[key]?.jsonObject?.mapValues { (_, value) -> value.jsonPrimitive.double } ?: emptyMap()
        )
    }

    private val definition: Definition
        get() = definitions.computeIfAbsent(name) { apparatusName ->
            val data = ReadOnly.appJson[apparatusName]
                ?: throw Exception("$apparatusName not found in apparatus file.")
            Definition(data.jsonObject)
        }

    private val jsonData
        get() = definition.data
    private val baseDanger
        get() = definition.baseDanger
    private val accidentTypes
        get() = definition.accidentTypes

    /**
     * Efficiency is multiplied by (T/300)^tempCoef.
     */
    private val tempCoef
        get() = definition.tempCoef

    /**
     * When T>Tmax, Efficiency is multiplied by exp[(1-T/Tmax)*30].  Damaged is scaled by 1+(T/Tmax). Danger is scaled by 1+(T/Tmax).
     */
    val maxTemp
        get() = definition.maxTemp

    /**
     * When T<Tmin, Efficiency is multiplied by exp[(1-Tmin/T)*30].  Damaged is scaled by 1+(Tmin/T). Danger is scaled by 1+(Tmin/T).
     */
    val minTemp
        get() = definition.minTemp

    private val damageTempScale
        get() = if (temperature > maxTemp) 1 + temperature / maxTemp else if (temperature < minTemp) 1 + minTemp / temperature else 1.0

    val netEfficiency
        get() = (temperature / 300).pow(tempCoef) *
                (if (temperature > maxTemp) exp((1 - temperature / maxTemp) * 30) else if (temperature < minTemp) exp((1 - minTemp / temperature) * 30) else 1.0) *
                (if (durability <= 0) 0 else 1) *
                (if (idealWorker == 0) 1.0 else if (engineeringProject != null) {
                    if (currentWorker <= idealWorker) currentWorker.toDouble() / idealWorker
                    else 1.0 + (currentWorker - idealWorker).toDouble() / idealWorker / 2
                } else if (currentWorker <= idealWorker) (currentWorker / idealWorker).toDouble()
                else (1 + (currentWorker - idealWorker) / idealWorker / 2).toDouble())

    val requiredResourcePerRepair: ArrayList<Resources>
        get() {
            val res = arrayListOf<Resources>()
            jsonData.jsonObject["requiredResourcePerRepair"]!!.jsonArray.toList().forEach {
                res.add(
                    Json.decodeFromString(
                        Resources.serializer(), it.toString()
                    )
                )
            }


            return res
        }
    private val idealGasGeneration: Resources
        get() = definition.idealGasGeneration
    private val leakGas: String?
        get() = definition.leakGas
    private val idealAbsorption: Resources
        get() = definition.idealAbsorption
    private val idealProduction: Resources
        get() = definition.idealProduction
    private val idealConsumption: Resources
        get() = definition.idealConsumption
    private val idealDistribution: Resources
        get() = definition.idealDistribution //Converts resources into market resources.
    private val idealHeatProduction
        get() = definition.idealHeatProduction
    val idealWorker
        get() = engineeringProject?.idealWorkers ?: definition.idealWorker
    val currentWages get() = currentWorker * laborValuePerHour * const("WorkerWaterConsumptionRate")

    val currentProduction: Resources
        get() = if (engineeringProject != null) Resources() else idealProduction * netEfficiency
    val currentConsumption: Resources
        get() {
            val project = engineeringProject
            val inputs = if (project == null) idealConsumption * netEfficiency
            else project.materials * (minOf(
                project.requiredManHours - project.completedManHours,
                project.idealWorkers * netEfficiency
            ).coerceAtLeast(0.0) / project.requiredManHours / S_PER_HR)
            return inputs + Resources("ration" to currentWages, "water" to currentWages)
        }

    /**
     * Hourly operation budget of this apparatus, including the consumption of workers.
     * Only ration, water, and phosphorus are included in budget.
     * Other resources are assumed to be intermediary goods and are not included in budget.
     */
    val hourlyOperationBudget: Resources
        get() = hourlyOperationResource.filter { (string, _) ->
            string in listOf(
                "ration",
                "water",
                "phosphorus"
            )
        }
    val hourlyOperationResource: Resources
        get() = (engineeringProject?.let { it.materials * (it.idealWorkers / it.requiredManHours / S_PER_HR) }
            ?: idealConsumption) + Resources(
            "ration" to idealWorker * laborValuePerHour * const("WorkerWaterConsumptionRate"),
            "water" to idealWorker * laborValuePerHour * const("WorkerWaterConsumptionRate")
        )
    val currentAbsorption: Resources
        get() = if (engineeringProject != null) Resources() else idealAbsorption * netEfficiency
    val currentGasGeneration: Resources
        get() = if (engineeringProject != null) Resources() else idealGasGeneration * netEfficiency
    val currentDistribution: Resources
        get() = if (engineeringProject != null) Resources() else idealDistribution * netEfficiency + Resources("ration" to currentWages, "water" to currentWages)
    val currentHeatProduction: Double
        get() = idealHeatProduction * netEfficiency + currentWorker * const("WorkingHumanHeatProduction")

    var currentDangerRecord = 0.0
    var currentGraveDangerRecord = 0.0

    /**
     * Current accident danger of this apparatus. Unit: 1/second.
     */
    fun currentDanger(type: AccidentType, place: Place): Double {
        if (type !in accidentTypes) return 0.0
        var typeFactor = 1.0
        when (type) {
            AccidentType.FIRE -> {
                typeFactor *= place.gasPressure("oxygen") / 101325 * 4
                //Flammable gases also increase fire danger.
                place.gasResources.keys.forEach { gasName ->
                    val gasData = ReadOnly.gasJson[gasName]?.jsonObject ?: return@forEach
                    if (gasData["fireHazard"]?.jsonPrimitive?.boolean == true) {
                        val factor = gasData["fireHazardFactor"]?.jsonPrimitive?.double ?: 1.0
                        typeFactor *= (1 + place.gasPressure(gasName) / 101325 * factor)
                    }
                }
            }
            AccidentType.COLLAPSE -> {
                //Scales with durability of the apparatus.
                typeFactor *= (const("DurabilityMax") - durability) / const("DurabilityMax")
            }

            AccidentType.EXPLOSION -> {
                //Scales with durability of the apparatus.
                typeFactor *= (const("DurabilityMax") - durability) / const("DurabilityMax")
                //Flammable gases also increase explosion danger.
                place.gasResources.keys.forEach { gasName ->
                    val gasData = ReadOnly.gasJson[gasName]?.jsonObject ?: return@forEach
                    if (gasData["fireHazard"]?.jsonPrimitive?.boolean == true) {
                        val factor = gasData["fireHazardFactor"]?.jsonPrimitive?.double ?: 1.0
                        typeFactor *= (1 + place.gasPressure(gasName) / 101325 * factor)
                    }
                }
            }

            AccidentType.FLOODING -> {
                typeFactor *= place.resources["water"] / (place.maxResources["water"] + 1)
            }

            AccidentType.FRAGMENTS -> {
                //Scales with durability of the apparatus.
                typeFactor *= (const("DurabilityMax") - durability) / const("DurabilityMax")
            }
        }
        return if (currentWorker == 0 || idealWorker == 0) 0.0 else if (durability == .0) 0.0 else {
            if (currentWorker <= idealWorker)
                baseDanger * (2 - currentWorker / idealWorker) / const("GlobalAccidentTau") * damageTempScale * typeFactor
            else
            //Danger increases when overcrewed or undercrewed.
                baseDanger * (2 * currentWorker / idealWorker - 1) / const("GlobalAccidentTau") * damageTempScale * typeFactor
        }
    }

    /**
     * Current catastrophic accident danger of this apparatus. Unit: 1/second.
     */
    fun currentGraveDanger(type: AccidentType, place: Place): Double {
        if (type !in accidentTypes) return 0.0
        var typeFactor = 1.0
        when (type) {
            AccidentType.FIRE -> {
                typeFactor *= place.gasPressure("oxygen") / 101325 * 4
                //Flammable gases also increase fire danger.
                place.gasResources.keys.forEach { gasName ->
                    val gasData = ReadOnly.gasJson[gasName]?.jsonObject ?: return@forEach
                    if (gasData["fireHazard"]?.jsonPrimitive?.boolean == true) {
                        val factor = gasData["fireHazardFactor"]?.jsonPrimitive?.double ?: 1.0
                        typeFactor *= (1 + place.gasPressure(gasName) / 101325 * factor)
                    }
                }
            }
            AccidentType.COLLAPSE -> {
                //Scales with durability of the apparatus.
                typeFactor *= (const("DurabilityMax") - durability) / const("DurabilityMax")
            }

            AccidentType.EXPLOSION -> {
                //Scales with durability of the apparatus.
                typeFactor *= (const("DurabilityMax") - durability) / const("DurabilityMax")
                //Flammable gases also increase explosion danger.
                place.gasResources.keys.forEach { gasName ->
                    val gasData = ReadOnly.gasJson[gasName]?.jsonObject ?: return@forEach
                    if (gasData["fireHazard"]?.jsonPrimitive?.boolean == true) {
                        val factor = gasData["fireHazardFactor"]?.jsonPrimitive?.double ?: 1.0
                        typeFactor *= (1 + place.gasPressure(gasName) / 101325 * factor)
                    }
                }
            }

            AccidentType.FLOODING -> {
                typeFactor *= place.resources["water"] / (place.maxResources["water"] + 1)
            }

            AccidentType.FRAGMENTS -> {
                //Scales with durability of the apparatus.
                typeFactor *= (const("DurabilityMax") - durability) / const("DurabilityMax")
            }
        }
        return if (currentWorker == 0 || idealWorker == 0) 0.0
        else if (durability == .0) 0.0
        //Nonzero only when very overcrewed or undercrewed.
        else if (currentWorker <= idealWorker * 4 / 5)
            baseDanger * (0.2 - currentWorker / 4 / idealWorker) / const("GlobalAccidentTau") * damageTempScale * typeFactor
        else if (currentWorker >= idealWorker * 6 / 5)
            baseDanger * (2 * currentWorker / 3 / idealWorker - 0.8) / const("GlobalAccidentTau") * damageTempScale * typeFactor
        else
            0.0
    }

    /**
     * Current time constant of durability decrease.
     * */
    val currentDurabilityTau
        get() =
            (definition.durabilityTau ?: const("DurabilityTau")) / damageTempScale

    fun workHourly(place: Place) {
        temperature = place.temperature //Update the temperature of the apparatus to the ambient temperature.
        laborValuePerHour = place.parent.laborValuePerHour

        engineeringProject?.let { project ->
            if (currentWorker <= 0 || durability <= 0.0 || place.resourceShortOfHourly(this) != null) return
            val completed = minOf(
                project.requiredManHours - project.completedManHours,
                project.idealWorkers * netEfficiency
            )
            place.resources -= currentConsumption * S_PER_HR
            Resources("ration" to currentWages, "water" to currentWages).forEach {
                place.workers!!.first().resources[it.key] += it.value * S_PER_HR
                place.marketSupplyEstimateWeekly[it.key] += it.value * S_PER_HR
            }
            place.addHeat(currentWorker * const("WorkingHumanHeatProduction") * S_PER_HR)
            project.completedManHours += completed
            if (project.completedManHours >= project.requiredManHours - 1e-9) {
                durability = project.targetDurability
                engineeringProject = null
            }
            return
        }

        depreciateHourly()
        //Check if it is workable------------------------------------------------------------------------------
        if (durability <= .0) {
            durability = .0
            Logger.write(
                "${name} in $name is broken and cannot function.",
                Logger.LogLevel.APPARATUS_VERBOSE
            )
            return //Cannot work broken apparatus
        }


        var err = false
        currentProduction.forEach {
            if (place.maxResources[it.key] != 0.0 && place.resources[it.key] + it.value > place.maxResources[it.key])//If maxResources is zero, there are no limit on how much resource you can store.
            {
                Logger.write(
                    "${name} in $name is cannot produce ${it.key} because it is full and cannot function.",
                    Logger.LogLevel.APPARATUS_VERBOSE
                )
                err = true //If the resource is full, no one works.
                //Generate overflow accident.
                if (it.key in listOf("water", "cleanWater"))
                    generateAccident(AccidentType.FLOODING, place, false, it.key)
                else if (it.key in listOf("oxygen", "carbonDioxide", "energy", "ammonia", "hydrogen"))
                    generateAccident(AccidentType.EXPLOSION, place, false, it.key)
            }
        }
        if (err) {
            return //If there is an error, no one works.
        }
        place.resourceShortOfHourly(this)?.also {
            Logger.write(
                "${name} in $name is short of $it and cannot function.",
                Logger.LogLevel.APPARATUS_VERBOSE
            )
            return //If there is not enough resources, no one works.
        }
        place.gasResourceShortOfHourly(this)?.also {
            Logger.write(
                "${name} in $name is short of $it gas and cannot function.",
                Logger.LogLevel.APPARATUS_VERBOSE
            )
            return //If there is not enough resources, no one works.
        }
        //-----------------------------------------------------------------------------------------------------
        currentProduction.forEach {
            place.resources[it.key] += it.value * S_PER_HR
        }
        currentConsumption.forEach {
            place.resources[it.key] = (place.resources[it.key]) - it.value * S_PER_HR
        }
        currentDistribution.forEach {
            place.workers!!.first().resources[it.key] += it.value * S_PER_HR
            place.marketSupplyEstimateWeekly[it.key] += it.value * S_PER_HR //Market supply estimate is updated.

        }
        currentAbsorption.forEach {
            place.gasResources[it.key] -= it.value * S_PER_HR
        }
        //Generate gases from this apparatus (e.g., combustion byproducts, organic decomposition).
        currentGasGeneration.forEach {
            place.gasResources[it.key] += it.value * S_PER_HR
        }
        //Corrosive gas damage to apparatus durability.
        place.gasResources.keys.forEach { gasName ->
            val gasData = ReadOnly.gasJson[gasName]?.jsonObject ?: return@forEach
            val corrosionRate = if (gasData["corrosive"]?.jsonPrimitive?.boolean == true)
                gasData["corrosionRate"]?.jsonPrimitive?.double ?: 0.0
            else 0.0
            if (corrosionRate > 0.0) {
                val pressure = try { place.gasPressure(gasName) } catch (e: Exception) { 0.0 }
                durability -= pressure * corrosionRate * S_PER_HR
            }
        }
        //Damaged apparatus leaks its associated gas into the environment.
        leakGas?.let { gasName ->
            if (durability < const("DurabilityMax") * 0.5 && durability > 0.0) {
                val damageFraction = (const("DurabilityMax") - durability) / const("DurabilityMax")
                val leakAmount = damageFraction * const("GasLeakBaseRate") * S_PER_HR
                place.gasResources[gasName] += leakAmount
                Logger.write("$name is leaking $gasName (damage fraction: %.2f)".format(damageFraction), Logger.LogLevel.APPARATUS_VERBOSE)
            }
        }
        place.addHeat(currentHeatProduction * S_PER_HR)

        AccidentType.entries.forEach { accidentType ->
            if (currentGraveDanger(accidentType, place) * S_PER_HR > GameEngine.random.nextDouble()) {
                //Catastrophic accident occurred.
                Logger.write("!Catastrophic accident occurred at: ${name}", Logger.LogLevel.INFO)
                place.isAccidentScene = true
                generateAccident(accidentType, place, true)

            } else if (currentDanger(accidentType, place) * S_PER_HR > GameEngine.random.nextDouble()) {
                //Accident occurred.
                Logger.write("!Accident occurred at: ${name}", Logger.LogLevel.INFO)
                place.isAccidentScene = true
                generateAccident(accidentType, place)

            }
        }
        currentDangerRecord = AccidentType.entries.sumOf { type -> currentDanger(type, place) }
        currentGraveDangerRecord = AccidentType.entries.sumOf { type -> currentGraveDanger(type, place) }


    }

    fun depreciateHourly() {
        // Transport infrastructure that has at least one maintenance worker does not degrade.
        if (isTransportInfrastructure && currentWorker >= 1) return
        //Consume durability, no matter it is currently being worked or not. For storages, keep the durability if they are fully staffed.
        if (!isStorage || currentWorker >= idealWorker)
            durability -= S_PER_HR / currentDurabilityTau * const("DurabilityMax")
        if (temperature > maxTemp)
            Logger.write("$name is overheated: $temperature K > $maxTemp K", Logger.LogLevel.APPARATUS_VERBOSE)
        if (temperature < minTemp)
            Logger.write("$name is freezing: $temperature K < $minTemp K", Logger.LogLevel.APPARATUS_VERBOSE)

    }

    fun generateAccident(
        accidentType: AccidentType,
        place: Place,
        catastrophic: Boolean = false,
        resourceType: String? = null
    ) {
        //Generate casualties.
        val death = if (catastrophic) currentWorker / 5 + 1 else currentWorker / 100 + 1 //At least one worker dies.
        place.killWorkersInPlace(death)

        when (accidentType) {
            AccidentType.FIRE -> {
                //Consume oxygen, produce CO2 and heat.
                val oxygenConsumed = place.gasResources["oxygen"]  //kg
                val co2Produced = 44 / 32 * oxygenConsumed //kg
                place.gasResources["oxygen"] = 0.0
                place.gasResources["carbonDioxide"] += co2Produced
                place.addHeat(393500 /*Formation Enthalpy*/ * co2Produced / 0.044 /*moles of co2*/)
            }

            AccidentType.COLLAPSE -> {
                place.generateSound(if (catastrophic) 10 else 5)
            }

            AccidentType.EXPLOSION -> {
                place.generateSound(if (catastrophic) 10 else 5)
                //Damages nearby apparatuses which absorbs gas
                place.apparatuses.filter { it.idealAbsorption.isNotEmpty() }.forEach {
                    it.durability -= if (catastrophic) 50 else 20
                }
                //Lose some of the resource which caused the explosion.
                if (resourceType != null && resourceType in place.gasResources.keys) {
                    place.gasResources[resourceType] *= if (catastrophic) 0.0 else 0.8
                }
            }

            AccidentType.FLOODING -> {
                //Damage nearby apparatuses which uses energy.
                place.apparatuses.filter { it.idealConsumption["energy"] > 0 }.forEach {
                    it.durability -= if (catastrophic) 50 else 20
                }
                //Lose some of the resource which caused the flooding.
                if (resourceType != null && resourceType in place.resources.keys) {
                    place.resources[resourceType] *= if (catastrophic) 0.0 else 0.8
                }
            }

            AccidentType.FRAGMENTS -> {
            }
        }

        //Generate apparatus damage.
        durability -= if (catastrophic) 75 else 30
        getInformation(null, place.name, place.parent.time, place).also {
            place.parent.addInformation(it)
            //Add all people in the place to the known list.
            it.knownTo.addAll(place.characters)
            place.accidentInformationKeys += it.name
        }
        //Generate accident information.
        Information(
            author = null,
            creationTime = place.parent.time,
            type = InformationType.ACCIDENT,
            tgtPlace = place.name,
            tgtApparatusID = ID,
            tgtApparatusName = name,
            description = accidentType.toString(),
            amount = if (catastrophic) 2 else 1 //2 for catastrophic accident
        )/*store info*/.also {
            place.parent.addInformation(it)
            //Add all people in the place to the known list.
            it.knownTo.addAll(place.characters)
            place.accidentInformationKeys += it.name
        }
    }

    fun getInformation(sbjCharacter: String?, tgtPlace: String, time: Int, place: Place? = null) = Information(
        author = sbjCharacter,
        creationTime = time,
        type = InformationType.APPARATUS,
        tgtTime = time,
        tgtPlace = tgtPlace,
        tgtApparatusName = name,
        tgtApparatusID = ID,
        amount = durability.toInt(),
        description = if (engineeringProject == null || place == null) null else when {
            place.isAccidentScene -> "accident"
            durability <= 0.0 -> "damaged"
            plannedWorker == 0 -> "unstaffed"
            hourlyOperationResource.keys.any { place.resources[it] < hourlyOperationResource[it] * S_PER_HR } -> "materials"
            currentWorker == 0 -> "absent"
            else -> "working"
        },
        resources = engineeringProject?.let {
            it.materials * (1.0 - it.completedManHours / it.requiredManHours).coerceIn(0.0, 1.0)
        } ?: Resources(),
        variables = hashMapOf(
            "durability" to durability,
            "maxTemp" to maxTemp,
            "temperature" to temperature,
            "minTemp" to minTemp,
            "currentWorker" to currentWorker.toDouble(),
            "idealWorker" to idealWorker.toDouble(),
            "efficiency" to netEfficiency,
            "danger" to currentDangerRecord,
            "graveDanger" to currentGraveDangerRecord,
            "plannedWorker" to plannedWorker.toDouble()
        ).apply {
            engineeringProject?.let {
                put("projectConstruction", if (it.construction) 1.0 else 0.0)
                put("projectCompletedManHours", it.completedManHours)
                put("projectRequiredManHours", it.requiredManHours)
            }
        }
    )

    override fun toString(): String {
        return "Apparatus(name='$name', durability=$durability, baseDanger=$baseDanger, idealProduction=$idealProduction, idealWorker=$idealWorker, currentWorker=$currentWorker, currentProduction=$currentProduction, currentDanger=$currentDangerRecord, currentGraveDanger=$currentGraveDangerRecord)"
    }

    enum class AccidentType {
        FIRE, COLLAPSE, EXPLOSION, FLOODING, FRAGMENTS
    }
}