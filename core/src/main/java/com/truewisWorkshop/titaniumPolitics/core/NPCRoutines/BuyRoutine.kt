package com.titaniumPolitics.game.core.NPCRoutines

import com.titaniumPolitics.game.core.AgendaType
import com.titaniumPolitics.game.core.Character
import com.titaniumPolitics.game.core.InformationType
import com.titaniumPolitics.game.core.Meeting
import com.titaniumPolitics.game.core.MeetingAgenda
import com.titaniumPolitics.game.core.Party
import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.core.Request
import com.titaniumPolitics.game.core.Resources
import com.titaniumPolitics.game.core.gameActions.GameAction
import com.titaniumPolitics.game.core.gameActions.UnofficialResourceTransfer
import com.titaniumPolitics.game.core.gameActions.Wait
import com.titaniumPolitics.game.debugTools.Logger
import kotlinx.serialization.Serializable

@Serializable
class BuyRoutine(
    val buyResource: String,
    val buyAmount: Double,
    val destinationPlace: String? = null,
    val reason: String = "life_support"
) : Routine() {
    lateinit var tradeCharacter: String
    private var examinedEvidence = false
    private var meetingAttempted = false

    override fun newRoutineCondition(name: String, place: String, subroutines: List<Routine>): Routine? {
        if (buyResource == "energy") return failed()
        if (subroutines.isNotEmpty()) return null
        if (meetingAttempted) return success()
        val active = gState.activeCharacters
        if (!::tradeCharacter.isInitialized) {
            val info = gState.informations.values.filter {
                it.type == InformationType.RESOURCES && it.tgtCharacter != null && it.tgtCharacter != name &&
                    active[it.tgtCharacter]?.type?.let { type -> type != Character.Type.ANON } == true &&
                    it.resources.containsKey(buyResource) && it.resources[buyResource] >= buyAmount &&
                    name in it.knownTo
            }
            val storeServer = gState.parties.values.firstOrNull { party ->
                party.type == Party.Type.WORKPLACE && party.treasurer != null && party.treasurer != name &&
                    active[party.treasurer]?.type?.let { it != Character.Type.ANON } == true &&
                    active[party.treasurer]!!.resources[buyResource] >= buyAmount &&
                    party.home?.let { home ->
                        gState.places[home]?.let { it.responsibleDivision == null && buyResource in it.name }
                    } == true
            }?.treasurer
            tradeCharacter = when {
                storeServer != null -> storeServer
                info.isNotEmpty() -> info
                    .mapNotNull { it.tgtCharacter }
                    .distinct()
                    .filter { active[it]?.resources?.get(buyResource) ?: 0.0 >= buyAmount }
                    .maxByOrNull {
                        val candidate = active[it]!!
                        gState.getMutuality(name, it) +
                            candidate.resources[buyResource] / (buyAmount + 1.0) +
                            candidate.itemValue(buyResource)
                    } ?: info.random().tgtCharacter!!
                else -> active.keys.filter { it != name && active[it]!!.type != Character.Type.ANON }
                    .map { it to active[it]!!.resources[buyResource] }
                    .filter { it.second > 0.0 }
                    .maxWithOrNull(compareBy<Pair<String, Double>> { gState.getMutuality(name, it.first) }
                        .thenBy { it.second })?.first ?: run {
                        Logger.write("$name cannot find a stock of $buyResource to purchase.", Logger.LogLevel.INFO)
                        return failed()
                    }
            }
        }

        if (tradeCharacter !in active) {
            Logger.write("$name cannot trade with inactive character $tradeCharacter.", Logger.LogLevel.INFO)
            return failed()
        }
        val requestAgenda = createAgenda(name, place)
        val preview = Meeting(
            gState.time, Meeting.MeetingType.TALK,
            hashSetOf(name, tradeCharacter), place,
            currentCharacters = hashSetOf(name, tradeCharacter)
        ).apply { currentSpeaker = name }
        val buyer = gState.characters[name]!!
        fun supportingEvidence(): Pair<List<String>, Int> {
            val hypothetical = requestAgenda.copy(informationKeys = arrayListOf())
            val selected = arrayListOf<String>()
            var strength = 0
            while (strength < requestAgenda.passThreshold) {
                val best = gState.informations.entries.asSequence()
                    .filter { name in it.value.knownTo && it.key !in selected }
                    .map { (key, information) ->
                        val score = hypothetical.effectivityScore(gState, preview, information, buyer)
                        key to if (score > 0 && key !in buyer.preparedInfoKeys) score + 1 else score
                    }
                    .filter { it.second > 0 }
                    .maxByOrNull { it.second } ?: break
                selected += best.first
                hypothetical.informationKeys += best.first
                strength += best.second
            }
            return selected to strength
        }
        val preparedPlan = supportingEvidence()
        if (preparedPlan.second < requestAgenda.passThreshold) {
            if (!examinedEvidence && buyer.currentMeeting == null) {
                examinedEvidence = true
                return CollectAgendaEvidenceRoutine("home_$name", InformationType.RESOURCES)
            }
            Logger.write("$name cannot find supporting information for the $buyResource purchase.", Logger.LogLevel.INFO)
            return failed()
        }
        if (preparedPlan.first.any { it !in buyer.preparedInfoKeys }) {
            return PrepareInfoRoutine(additionalInfoKeys = preparedPlan.first)
        }

        if (place != active[tradeCharacter]!!.place.name) {
            return FindCharacterRoutine(tradeCharacter)
        } else {
            meetingAttempted = true
            return AttendPrivateMeetingRoutine(tradeCharacter, requestAgenda)
        }
    }

    private fun createAgenda(name: String, place: String) = MeetingAgenda(
        AgendaType.REQUEST, name, attachedRequest = Request(
            UnofficialResourceTransfer(
                tradeCharacter,
                place,
                destinationPlace ?: "home_$name",
                true,
                Resources(buyResource to buyAmount)
            ),
            issuedTo = hashSetOf(tradeCharacter),
            issuedBy = hashSetOf(name),
            executeTime = gState.time + 2 * ReadOnly.IDTH,
            origin = TRADE_ORIGIN
        )
    )

    companion object {
        const val TRADE_ORIGIN = "routine.BuyRoutine.private_trade"
        const val COUNTEROFFER_ORIGIN = "routine.BuyRoutine.counteroffer"
    }

    override fun execute(name: String, place: String): GameAction {
        success()
        return Wait(name, place) //TODO: temporary implementation
    }

}
