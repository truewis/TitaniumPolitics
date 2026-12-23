package com.titaniumPolitics.game.core.gameActions

import com.titaniumPolitics.game.core.GameState
import com.titaniumPolitics.game.core.Information
import com.titaniumPolitics.game.core.InformationType
import kotlinx.serialization.Serializable

@Serializable
//SetWorkers is performed by the workplace manager. It sets the number of unnamed workers per apparatus.
data class SetWorkers(
    override val sbjCharacter: String, override val tgtPlace: String,
    var workers: Int, var apparatusID: String
) : GameAction() {
    constructor(sbjCharacter: String, tgtPlace: String, workers: Int, apparatusID: String, gameState: GameState) : this(
        sbjCharacter,
        tgtPlace,
        workers,
        apparatusID
    ) {
        injectParent(gameState)
    }

    val agent
        get() = parent.getApparatusPlace(
            apparatusID
        ).workers!!.first()


    override fun chooseParams() {
    }

    override fun execute() {
        val apparatus = parent.getApparatus(apparatusID)
        val delta = workers - apparatus.plannedWorker
        apparatus.plannedWorker = workers
        agent.reliant += delta
        parent.idlePop -= delta
        super.execute()
    }

    override fun isValid(): Boolean {
        if (!reason(sbjCharacter == tgtPlaceObj.workplaceParty?.overseer, "setWorkers-notOverseer")) return false
        val apparatus = tgtPlaceObj.apparatuses.firstOrNull { it.ID == apparatusID }
        if (!reason(apparatus != null, "engineering-unknownApparatus")) return false
        apparatus!!
        if (!reason(workers >= 0, "engineering-invalidWorkerCount")) return false
        if (!reason(!tgtPlaceObj.workers.isNullOrEmpty(), "engineering-noWorkplace")) return false
        if (!reason(parent.idlePop >= workers - apparatus.plannedWorker, "engineering-notEnoughWorkers")) return false
        if (!reason(agent.reliant + workers - apparatus.plannedWorker >= 0, "engineering-invalidStaffing")) return false

        (parent.ongoingMeetings.filter { it.value.currentCharacters.contains(sbjCharacter) }
            .flatMap { it.value.currentCharacters }).toHashSet()

        return true
    }


    override fun isProofOfWork(info: Information): Boolean {
        return super.isProofOfWork(info) || (info.action is SetWorkers && (info.action as SetWorkers).let {
            it.workers == this.workers && it.apparatusID == this.apparatusID
        }) || (info.type == InformationType.HUMAN_RESOURCES && info.tgtPlace == this.tgtPlace) /*Do not check time for now, it is quite tricky.*/
    }

}