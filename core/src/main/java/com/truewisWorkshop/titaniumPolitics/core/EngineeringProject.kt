package com.titaniumPolitics.game.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.ceil
import kotlin.math.max

@Serializable
data class EngineeringProject(
    val construction: Boolean,
    val engineer: String,
    val materials: Resources,
    val requiredManHours: Double,
    val targetDurability: Double,
    val storageWasOperational: Boolean = false,
    var completedManHours: Double = 0.0,
    val originalDurability: Double? = null
) {
    val idealWorkers: Int
        get() = max(1, ceil(requiredManHours / 48.0).toInt())

    companion object {
        fun create(
            construction: Boolean,
            engineer: String,
            materials: Resources,
            targetDurability: Double,
            storageWasOperational: Boolean = false,
            originalDurability: Double? = null
        ): EngineeringProject {
            val value = materials.toHashMap().entries.sumOf { (resource, amount) ->
                val definition = requireNotNull(ReadOnly.resJson[resource]) {
                    "Missing resource definition for project material $resource"
                }.jsonObject
                val price = requireNotNull(definition["baseEGP(g/g)"]?.jsonPrimitive?.doubleOrNull) {
                    "Missing phosphorus-equivalent price for project material $resource"
                }
                require(amount >= 0.0 && price >= 0.0) { "Invalid project material $resource" }
                amount * price
            }
            val baseManHours = max(
                ReadOnly.const("EngineeringProjectMinimumManHours"),
                value * ReadOnly.const("EngineeringProjectManHoursPerPhosphorus")
            )
            val manHours = baseManHours * if (construction) 1.0 else ReadOnly.const("RepairProjectManHoursMultiplier")
            require(manHours.isFinite() && manHours > 0) { "Invalid engineering project labor: $manHours" }
            return EngineeringProject(
                construction, engineer, materials, manHours, targetDurability,
                storageWasOperational, originalDurability = originalDurability
            )
        }
    }
}
