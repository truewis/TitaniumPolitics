package com.titaniumPolitics.game.core.NPCRoutines

import com.titaniumPolitics.game.core.gameActions.GameAction
import com.titaniumPolitics.game.core.gameActions.PrepareInfo
import com.titaniumPolitics.game.core.gameActions.Wait
import com.titaniumPolitics.game.debugTools.Logger
import kotlinx.serialization.Serializable

@Serializable
class PrepareInfoRoutine(
    val includePrivateMeetingAgendas: Boolean = false,
    val additionalInfoKeys: List<String> = emptyList()
) : Routine() {
    override fun newRoutineCondition(name: String, place: String, subroutines: List<Routine>): Routine? {
        if (place != "home_${name}") {
            if (subroutines.none { it is MoveRoutine })
                return MoveRoutine("home_${name}")//Add a move routine with higher priority.
        }
        return null
    }

    override fun execute(name: String, place: String): GameAction {
        if (place == "home_${name}") {
            success()
            return PrepareInfo(
                name,
                place,
                plannedForPrivateMeetingAgenda = includePrivateMeetingAgendas
            ).also {
                it.injectParent(gState)
                it.recommendKeys(includePrivateMeetingAgendas)
                additionalInfoKeys.filterNot { key -> key in it.newSetOfPrepInfoKeys }
                    .forEach(it.newSetOfPrepInfoKeys::add)
            }
        }
        Logger.write("$name: Cannot move to home_${name}. Terminating the prepareInfoRoutine......")
        failed()
        return Wait(name, place)
    }

}