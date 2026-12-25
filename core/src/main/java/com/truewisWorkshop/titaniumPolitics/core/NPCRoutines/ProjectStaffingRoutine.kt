package com.titaniumPolitics.game.core.NPCRoutines

import com.titaniumPolitics.game.core.GameState
import com.titaniumPolitics.game.core.Place
import com.titaniumPolitics.game.core.gameActions.GameAction
import com.titaniumPolitics.game.core.gameActions.SetWorkers
import com.titaniumPolitics.game.core.gameActions.Wait
import kotlinx.serialization.Serializable

@Serializable
class ProjectStaffingRoutine(
    val targetPlace: String,
    val apparatusID: String,
    val workers: Int
) : Routine() {
    override fun newRoutineCondition(name: String, place: String, subroutines: List<Routine>): Routine? {
        if (place != targetPlace && subroutines.none { it is MoveRoutine }) return MoveRoutine(targetPlace)
        return null
    }

    override fun execute(name: String, place: String): GameAction {
        val action = SetWorkers(name, targetPlace, workers, apparatusID, gState)
        if (place == targetPlace && action.isValid()) {
            success()
            return action
        }
        failed()
        return Wait(name, place, gState)
    }
}

internal fun projectStaffingAction(state: GameState, requester: String, place: Place): SetWorkers? {
    val overseer = place.workplaceParty?.overseer ?: return null
    val project = place.apparatuses.filter {
        it.engineeringProject != null && it.plannedWorker < it.idealWorker
    }.sortedWith(compareBy(
        { it.engineeringProject!!.construction },
        { it.engineeringProject!!.originalDurability ?: Double.MAX_VALUE },
        { it.ID }
    )).firstOrNull() ?: return null
    val needed = project.idealWorker - project.plannedWorker
    val donor = if (state.idlePop < needed) place.apparatuses
        .filter { it.engineeringProject == null && it.plannedWorker > 0 }
        .minByOrNull { it.currentProduction.toHashMap().values.sum() / it.plannedWorker }
    else null
    val target = if (state.idlePop > 0) project else donor ?: return null
    val count = if (target == project) {
        project.plannedWorker + minOf(needed, state.idlePop)
    } else {
        target.plannedWorker - minOf(target.plannedWorker, needed - state.idlePop)
    }
    if (state.requests.values.any {
            !it.completed && requester in it.issuedBy &&
                (it.action as? SetWorkers)?.apparatusID == target.ID
        }) return null
    return SetWorkers(overseer, place.name, count, target.ID, state).takeIf { it.isValid() }
}
