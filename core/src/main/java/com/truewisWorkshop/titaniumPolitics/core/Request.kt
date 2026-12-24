package com.titaniumPolitics.game.core

import com.titaniumPolitics.game.core.ReadOnly.IDTH
import com.titaniumPolitics.game.core.gameActions.GameAction
import com.titaniumPolitics.game.core.gameActions.OfficialResourceTransfer
import com.titaniumPolitics.game.core.gameActions.UnofficialResourceTransfer
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Serializable
class ShipmentProof(
    val information: String,
    val resources: Resources,
    val actor: String,
    val sharedWith: HashSet<String> = hashSetOf(),
    val retainedByRequest: Boolean = false
)

/**
 * @param action This is the action to be executed. IMPORTANT! sbjCharacter param of action is used, as we don't support issuing requests to multiple characters, and sbjCharacter variable is immutable.
 * @param issuedTo If unspecified, anyone can finish this request.
 * @param issuedBy If unspecified, it is a system request.
 * @param executeTime The requested execution time. If null or 0, the action can be executed anytime.
 */
@Serializable
class Request(
    var action: GameAction,
    var issuedTo: HashSet<String>,
    var issuedBy: HashSet<String> = hashSetOf(),
    var executeTime: Int? = null,
    var origin: String = "unclassified"
) {
    var name = ""
        private set

    var completed = false
    val shipments = arrayListOf<ShipmentProof>()

    val isAnytime: Boolean
        get() = executeTime == null || executeTime == 0

    fun isPendingFor(character: String): Boolean = !completed && character in issuedTo

    fun matchesExecutionTime(time: Int, tolerance: Int): Boolean =
        shipments.isNotEmpty() || isAnytime || executeTime?.let {
            if (requestedResources() != null) time in (it - tolerance)..it
            else it in time - tolerance..time + tolerance
        } == true

    fun isExpiredAt(time: Int, lifetime: Int): Boolean =
        (shipments.isEmpty() || completed) && !isAnytime && executeTime?.let { time - it >= lifetime } == true

    private fun requestedResources(): Resources? = when (val requested = action) {
        is OfficialResourceTransfer -> requested.resources
        is UnofficialResourceTransfer -> requested.resources
        else -> null
    }

    fun remainingResources(): Resources? {
        val requested = requestedResources() ?: return null
        val result = Resources()
        requested.forEach { (key, amount) ->
            val delivered = shipments.sumOf { it.resources[key] }
            val remaining = (amount - delivered).coerceAtLeast(0.0)
            if (remaining > 1e-8) result[key] = remaining
        }
        return result
    }

    fun actionForShipment(actor: String, place: String, state: GameState): GameAction {
        val copy = action.copyRef(actor, place)
        copy.injectParent(state)
        val remaining = remainingResources() ?: return copy
        when (copy) {
            is OfficialResourceTransfer -> {
                val stock = state.places[place]?.resources ?: Resources()
                copy.resources = remaining.filter { stock[it.key] > 0.0 }.also { resources ->
                    resources.keys.toList().forEach { resources[it] = minOf(resources[it], stock[it]) }
                }
                copy.resources = copy.fitWithinLimit()
                copy.requestName = name
            }
            is UnofficialResourceTransfer -> {
                val stock = if (copy.fromHome) state.characters[actor]?.resources else state.places[place]?.resources
                copy.resources = remaining.filter { (stock?.get(it.key) ?: 0.0) > 0.0 }.also { resources ->
                    resources.keys.toList().forEach { resources[it] = minOf(resources[it], stock?.get(it) ?: 0.0) }
                }
                copy.resources = copy.fitWithinLimit()
                copy.requestName = name
            }
            else -> Unit
        }
        return copy
    }

    fun hasShipmentStock(actor: String, state: GameState): Boolean {
        val remaining = remainingResources() ?: return true
        val stock = when (val requested = action) {
            is OfficialResourceTransfer -> state.places[requested.tgtPlace]?.resources
            is UnofficialResourceTransfer -> if (requested.fromHome) state.characters[actor]?.resources
                else state.places[requested.tgtPlace]?.resources
            else -> null
        } ?: return false
        return remaining.keys.any { stock[it] > 1e-8 }
    }

    //This is not serialized, which means that if the game is saved and loaded, onComplete will be lost.
//    @Transient
//    var onComplete = arrayListOf<() -> Unit>()

    fun generateName(): String {
        if (this.name != "") {
            //Logger.write("Warning: name of an information is already set but you are trying to generate a new one. $name", Logger.LogLevel.INFO);
            return this.name

        }
        val name =
            "${action.javaClass.simpleName}-${action.tgtPlace}-$executeTime-${
                Math.random().toString().substring(8)
            }"
        this.name = name
        return name
    }

    val proofOfExecutionInfos = arrayListOf<String>()
    fun isProofOfWork(info: Information): Boolean =
        if (requestedResources() != null) shipments.any { it.information == info.name }
        else action.isProofOfWork(info)

    fun onNewInfo(info: Information, allowUntagged: Boolean = false): Boolean {
        val requested = requestedResources()
        if (requested != null) {
            if (info.type != InformationType.ACTION) return false
            val shipment = when (val actual = info.action) {
                is OfficialResourceTransfer -> if (action is OfficialResourceTransfer &&
                    (actual.requestName == name || allowUntagged && actual.requestName == null) &&
                    actual.tgtPlace == action.tgtPlace &&
                    actual.toWhere == (action as OfficialResourceTransfer).toWhere) actual.resources else null
                is UnofficialResourceTransfer -> if (action is UnofficialResourceTransfer &&
                    (actual.requestName == name || allowUntagged && actual.requestName == null) &&
                    actual.tgtPlace == action.tgtPlace &&
                    actual.toWhere == (action as UnofficialResourceTransfer).toWhere &&
                    actual.fromHome == (action as UnofficialResourceTransfer).fromHome) actual.resources else null
                else -> null
            }
            val actor = info.tgtCharacter ?: return false
            if (!completed && shipment != null && info.action?.sbjCharacter == actor &&
                shipment.keys.any { shipment[it] > 0.0 && requested[it] > 0.0 } &&
                shipment.all { it.value >= 0.0 && it.value <= (remainingResources()?.get(it.key) ?: 0.0) + 1e-8 } &&
                (issuedTo.isEmpty() || actor in issuedTo) &&
                matchesExecutionTime(info.tgtTime, IDTH) && shipments.none { it.information == info.name }) {
                val retained = info.rememberedBy.add(actor)
                shipments.add(ShipmentProof(info.name, Resources(shipment.toHashMap()), actor, HashSet(info.knownTo), retained))
                if (info.name !in proofOfExecutionInfos) proofOfExecutionInfos.add(info.name)
                return true
            }
        } else if (matchesExecutionTime(info.tgtTime, IDTH) && action.isProofOfWork(info))
            proofOfExecutionInfos.add(info.name)
        return false
    }

    fun refresh(gState: GameState) {
        if (completed) return
        if (requestedResources() != null && shipments.isEmpty()) {
            proofOfExecutionInfos.toList().forEach { key ->
                gState.informations[key]?.let { onNewInfo(it, allowUntagged = true) }
            }
        }
        //This function is called every turn.
        //Each time one of the issuedTo completes this request,
        //Add the key of this request to finishedRequests of the character.
        val proofOfExecutionInfoObjs = proofOfExecutionInfos.map { gState.informations[it] }.filter { it != null }
            .map { it!! }
        shipments.forEach { proof ->
            gState.informations[proof.information]?.let { proof.sharedWith.addAll(it.knownTo) }
        }
        val shipmentComplete = requestedResources()?.let { requested ->
            requested.all { (key, amount) ->
                shipments.sumOf { it.resources[key] } + 1e-8 >= amount &&
                    issuedBy.all { issuer ->
                        shipments.filter { issuer in it.sharedWith }.sumOf { it.resources[key] } + 1e-8 >= amount
                    }
            }
        }
        if (requestedResources() == null || remainingResources()?.isEmpty() == true) proofOfExecutionInfoObjs.forEach {
            gState.characters[it.tgtCharacter]?.executedRequests?.add(name) //Works only for Action Information
            gState.characters[it.author]?.executedRequests?.add(name) //Works for other information which proves work.
        }
        val proofOfExecutionInfosHaveBeenShared = proofOfExecutionInfoObjs.filter {
            it.knownTo.containsAll(issuedBy)
        }
        if (shipmentComplete == true || (shipmentComplete == null && proofOfExecutionInfosHaveBeenShared.isNotEmpty())) {
            //Mutuality increases.
            issuedBy.forEach { issuedBy ->
                if (gState.characters[issuedBy]!!.trait.contains("psychopath"))
                    issuedTo.forEach { issuedTo ->
                        gState.setMutuality(
                            issuedBy,
                            issuedTo,
                            ReadOnly.const("RequestFinishDeltaMutuality") / 3,
                            "RequestFinish-Psychopath"
                        )
                    }
                else {
                    issuedTo.forEach { issuedTo ->
                        gState.setMutuality(
                            issuedBy,
                            issuedTo,
                            ReadOnly.const("RequestFinishDeltaMutuality"),
                            "RequestFinish"
                        )
                    }
                }
            }
            proofOfExecutionInfosHaveBeenShared.forEach {
                it.tgtCharacter?.run {
                    gState.setMutuality(
                        this,
                        delta = deltaWill(this, gState),
                        reasonKey = "RequestFinishWill"
                    )
                }

            }
            completed = true
            shipments.filter { it.retainedByRequest }.forEach { proof ->
                gState.informations[proof.information]?.rememberedBy?.remove(proof.actor)
            }
            RequestInstrumentation.record(
                "completed",
                gState.time,
                this,
                detail = "proof-of-work information shared"
            )
        }
    }

    fun deltaWill(tgtChar: String, gState: GameState): Double {
        return if (matchesExecutionTime(gState.time, 3))
            issuedBy.sumOf { gState.getMutNorm(tgtChar, it) * ReadOnly.const("RequestFinishDeltaWill") }
        else
            0.0
    }

    fun difficulty(gState: GameState): Double {
        var base = ReadOnly.const("RequestRejectAverageMutuality")
        if (issuedBy.isEmpty()) return base//System request, average difficulty.

        //If action is unofficialTransfer, difficulty is proportional to the value of the resources.
        if (action is UnofficialResourceTransfer && issuedTo.isNotEmpty()) {
            val urt = action as UnofficialResourceTransfer
            val value = gState.characters[issuedTo.first()]!!.itemValue(urt.resources)
            base += value
        }
        //If issuedBy contains my boss, it is easier.
        if (issuedBy.any { issuedByChar ->
                gState.parties.any {
                    it.value.leader == issuedByChar && it.value.members.intersect(
                        issuedTo
                    ).isNotEmpty()
                }
            }) {
            return base / 2
        }
        return base
    }

    override fun toString(): String {
        return "Request(action=$action, issuedTo=$issuedTo, name='$name', executeTime=$executeTime, issuedBy=$issuedBy, completed=$completed)"
    }
}