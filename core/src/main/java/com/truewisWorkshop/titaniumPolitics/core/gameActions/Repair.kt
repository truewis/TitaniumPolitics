package com.titaniumPolitics.game.core.gameActions

import com.titaniumPolitics.game.core.Apparatus
import com.titaniumPolitics.game.core.GameState
import com.titaniumPolitics.game.core.Information
import com.titaniumPolitics.game.core.EngineeringProject
import com.titaniumPolitics.game.core.ReadOnly
import kotlinx.serialization.Serializable

@Serializable
data class Repair(override val sbjCharacter: String, override val tgtPlace: String, var apparatusID: String) :
    GameAction() {
    constructor(sbjCharacter: String, tgtPlace: String, apparatusID: String, gameState: GameState) : this(
        sbjCharacter,
        tgtPlace,
        apparatusID
    ) {
        injectParent(gameState)
    }

    override fun execute() {


        val app = tgtPlaceObj.getApparatus(apparatusID)
        val level = checkRepairLevel(app)
        val project = EngineeringProject.create(
            false, sbjCharacter, app.requiredResourcePerRepair[level.first], level.second,
            app.isStorage && app.durability > 0.0, app.durability
        )
        val workers = tgtPlaceObj.workers!!.first()
        workers.reliant -= app.plannedWorker
        parent.idlePop += app.plannedWorker
        app.plannedWorker = 0
        app.currentWorker = 0
        app.durability = ReadOnly.const("DurabilityMax")
        app.engineeringProject = project
        super.execute()

    }

    override fun isValid(): Boolean {
        val app = tgtPlaceObj.apparatuses.firstOrNull { it.ID == apparatusID }
        if (!reason(app != null, "engineering-unknownApparatus")) return false
        app!!
        if (!reason("engineer" in sbjCharObj.trait, "constructionProject-notEngineer")) return false
        if (!reason(tgtPlaceObj.workplaceParty != null && !tgtPlaceObj.workers.isNullOrEmpty(), "engineering-noWorkplace")) return false
        if (!reason(app.engineeringProject == null, "engineering-alreadyInProgress")) return false
        if (!reason(app.durability < ReadOnly.const("DurabilityMax"), "engineering-noRepairNeeded")) return false
        if (!reason(checkRepairLevel(app).first in app.requiredResourcePerRepair.indices, "engineering-noRecipe")) return false
        return reason(tgtPlaceObj.workers!!.first().reliant >= app.plannedWorker, "engineering-invalidStaffing")
    }

    override fun isProofOfWork(info: Information): Boolean {
        return super.isProofOfWork(info) || (info.action is Repair && (info.action as Repair).let {
            it.apparatusID == this.apparatusID
        })
    }

    companion object {
        fun checkRepairLevel(app: Apparatus): Pair<Int, Double> {
            return if (app.durability > 70) {
                Pair(0, 100.0)
            } else if (app.durability <= 70 && app.durability > 30) {
                Pair(1, 70.0)
            } else {
                Pair(2, 30.0)
            }
        }
    }

}