package com.titaniumPolitics.game.core.NPCRoutines

import com.titaniumPolitics.game.core.Resources
import com.titaniumPolitics.game.core.gameActions.GameAction
import com.titaniumPolitics.game.core.gameActions.OfficialResourceTransfer
import com.titaniumPolitics.game.core.gameActions.Wait
import kotlinx.serialization.Serializable

@Serializable
class TransferResourceRoutine(
    var resources: Resources,
    var source: String,
    var dest: String
) : Routine() {
    override fun newRoutineCondition(name: String, place: String, subroutines: List<Routine>): Routine? {
        if (resources.keys.none { it != "energy" && resources[it] > 1e-6 }) return failed()
        if (place != source) {
            if (subroutines.none { it is MoveRoutine })
                return MoveRoutine(source)
        }
        return null
    }

    override fun execute(name: String, place: String): GameAction {
        if (place == source) {
            val sourcePlace = gState.places[source]
            val destination = gState.places[dest]
            val delivery = if (sourcePlace != null && destination != null)
                TreasurerSupplyPlanner.delivery(gState, name, sourcePlace, destination, sourcePlace.resources) else null
            val actual = Resources()
            delivery?.resources?.forEach { (key, available) ->
                if (key == "energy") return@forEach
                val amount = minOf(available, resources[key])
                if (amount > 1e-6) actual[key] = amount
            }
            if (actual.isEmpty()) {
                failed()
                return Wait(name, place)
            }
            OfficialResourceTransfer(
                name,
                place,
                dest,
                actual,
                gState
            ).also {
                it.resources = it.fitWithinLimit()
                if (it.isValid()) {
                    success()
                    return it
                }
            }
        }
        failed()
        return Wait(name, place)
    }
}