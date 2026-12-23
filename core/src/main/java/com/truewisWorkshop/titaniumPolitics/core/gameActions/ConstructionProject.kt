package com.titaniumPolitics.game.core.gameActions

import com.titaniumPolitics.game.core.Apparatus
import com.titaniumPolitics.game.core.GameState
import com.titaniumPolitics.game.core.Information
import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.core.EngineeringProject
import kotlinx.serialization.Serializable

/** Starts an unstaffed construction project at an existing workplace. */
@Serializable
data class ConstructionProject(
    override val sbjCharacter: String,
    override val tgtPlace: String,
    var apparatusName: String,
    var parameters: HashMap<String, String> = hashMapOf()
) : GameAction() {

    constructor(
        sbjCharacter: String, tgtPlace: String,
        apparatusName: String, parameters: HashMap<String, String>, gameState: GameState
    ) : this(sbjCharacter, tgtPlace, apparatusName, parameters) {
        injectParent(gameState)
    }

    /** A temporary Apparatus instance used only for property look-ups (not added to the world). */
    private fun protoApparatus(): Apparatus = Apparatus().apply { name = apparatusName }

    override fun execute() {
        val proto = protoApparatus()
        val repairCost = proto.requiredResourcePerRepair.last()

        val newApp = Apparatus().apply {
            name = apparatusName
            durability = ReadOnly.const("DurabilityMax")
            this.parameters.putAll(this@ConstructionProject.parameters)
            engineeringProject = EngineeringProject.create(true, sbjCharacter, repairCost, ReadOnly.const("DurabilityMax"))
        }
        tgtPlaceObj.apparatuses.add(newApp)
        super.execute()
    }

    override fun isValid(): Boolean {
        if (!reason(sbjCharObj.trait.contains("engineer"), "constructionProject-notEngineer")) return false
        if (!reason(tgtPlaceObj.workplaceParty != null && !tgtPlaceObj.workers.isNullOrEmpty(), "engineering-noWorkplace")) return false
        if (!reason(apparatusName in ReadOnly.appJson, "engineering-unknownApparatus")) return false
        if (!reason(isSupportedApparatus(apparatusName), "engineering-connectionRequired")) return false

        val proto = protoApparatus()

        // Space check
        if (!reason(proto.isTransportInfrastructure == tgtPlace.contains("corridor"), "constructionProject-wrongPlace")) return false
        val space = tgtPlaceObj.availableSpace
        if (!reason(
                space == null || space >= proto.spaceConsumption,
                "constructionProject-noSpace"
            )
        ) return false

        return reason(proto.requiredResourcePerRepair.isNotEmpty(), "engineering-noRecipe")
    }

    override fun isProofOfWork(info: Information): Boolean {
        return super.isProofOfWork(info) || (info.action is ConstructionProject &&
            (info.action as ConstructionProject).let {
                it.tgtPlace == this.tgtPlace && it.apparatusName == this.apparatusName
            })
    }

    companion object {
        fun isSupportedApparatus(name: String): Boolean =
            name !in Apparatus.MANWAY_NAMES && name != "elevator"
    }
}
