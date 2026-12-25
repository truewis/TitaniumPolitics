package com.titaniumPolitics.game.core.NPCRoutines

import com.titaniumPolitics.game.core.gameActions.ConstructionProject
import com.titaniumPolitics.game.core.gameActions.GameAction
import com.titaniumPolitics.game.core.gameActions.Wait
import kotlinx.serialization.Serializable

@Serializable
class StartConstructionRoutine(val targetPlace: String, val apparatusName: String) : Routine() {
    override fun newRoutineCondition(name: String, place: String, subroutines: List<Routine>): Routine? {
        if (place != targetPlace && subroutines.none { it is MoveRoutine }) return MoveRoutine(targetPlace)
        return null
    }

    override fun execute(name: String, place: String): GameAction {
        val action = ConstructionProject(name, targetPlace, apparatusName, hashMapOf(), gState)
        if (place == targetPlace && action.isValid()) {
            success()
            return action
        }
        failed()
        return Wait(name, place, gState)
    }
}
