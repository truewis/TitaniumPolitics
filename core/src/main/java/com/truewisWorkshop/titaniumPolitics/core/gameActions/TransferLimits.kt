package com.titaniumPolitics.game.core.gameActions

import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.core.Resources
import kotlin.math.ceil

internal object TransferLimits {
    val maxMinutes: Int get() = ReadOnly.constInt("lengthOfDay") / 2
    val manualThroughput: Double get() = ReadOnly.const("LogisticsBaseCapacityPerWorker")

    fun minutes(hours: Double): Int = ceil(hours * 60.0).coerceAtMost(Int.MAX_VALUE.toDouble()).toInt()

    fun fit(resources: Resources, hours: Double): Resources {
        val maxHours = maxMinutes / 60.0
        if (hours <= maxHours) return resources
        val result = Resources()
        val factor = maxHours / hours
        resources.forEach { (key, value) ->
            val amount = value * factor * (1.0 - 1e-12)
            if (amount > 1e-9) result[key] = amount
        }
        return result
    }
}
