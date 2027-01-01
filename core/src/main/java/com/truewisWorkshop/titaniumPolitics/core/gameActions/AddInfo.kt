package com.titaniumPolitics.game.core.gameActions

import com.badlogic.gdx.math.MathUtils.clamp
import com.titaniumPolitics.game.core.AgendaType
import com.titaniumPolitics.game.core.DowntimeTalkInstrumentation
import com.titaniumPolitics.game.core.GameState
import com.titaniumPolitics.game.core.InformationType
import com.titaniumPolitics.game.core.MeetingAttention
import com.titaniumPolitics.game.core.MutualityMatrix
import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.core.NPCRoutines.BuyRoutine
import kotlinx.serialization.Serializable

@Serializable
data class AddInfo(
    override val sbjCharacter: String, override val tgtPlace: String, var infoKey: String,
    var agendaIndex: Int = -1
) : GameAction() {
    constructor(
        sbjCharacter: String, tgtPlace: String, infoKey: String,
        gameState: GameState
    ) : this(sbjCharacter, tgtPlace, infoKey, -1) {
        injectParent(gameState)
    }

    constructor(
        sbjCharacter: String, tgtPlace: String, infoKey: String,
        agendaIndex: Int, gameState: GameState
    ) : this(sbjCharacter, tgtPlace, infoKey, agendaIndex) {
        injectParent(gameState)
    }

    val agenda
        get() = if (agendaIndex >= 0) meeting.agendas[agendaIndex]
        else meeting.currentAgenda ?: throw IllegalStateException("No current agenda in meeting.")
    val info
        get() = parent.informations[infoKey]!!
    val meeting
        get() = sbjCharObj.currentMeeting!!
    var effectivityReason = ""


    /** Signed integer effect on the current agenda. */
    fun effectivity(): Int {
        val ret = agenda.effectivity(parent, meeting, info, sbjCharObj)
        effectivityReason =
            "AddInfo-" + ret.second + if (ret.first > 0) "-positive" else if (ret.first < 0) "-negative" else ""
        return ret.first
    }

    /**
     * If the information has a direct mutuality effect, apply it here.
     * For example, hearing the information of praising or denouncing someone directly affects mutuality with both the subject and the object of the praise/denouncement.
     */
    fun directMutualityChange(w: MutualityMatrix, listener: String) {
        if (info.type == InformationType.ACTION && info.action is NewAgenda) {
            val na = info.action as NewAgenda
            if (na.agenda.type == AgendaType.PRAISE) {
                val praised = na.agenda.subjectParams["character"]!!
                w.addMutuality(
                    listener,
                    na.sbjCharacter,
                    parent.getMutNorm(listener, praised) * 5,
                    "AddInfo-Praise"
                )
                w.addMutuality(
                    listener,
                    praised,
                    parent.getMutNorm(listener, na.sbjCharacter) * 5,
                    "AddInfo-Praise"
                )

            }
            if (na.agenda.type == AgendaType.DENOUNCE) {
                val denounced = na.agenda.subjectParams["character"]!!
                w.addMutuality(
                    listener,
                    na.sbjCharacter,
                    -parent.getMutNorm(listener, denounced) * 5,
                    "AddInfo-Denounce"
                )
                w.addMutuality(
                    listener,
                    denounced,
                    -parent.getMutNorm(listener, na.sbjCharacter) * 5,
                    "AddInfo-Denounce"
                )
            }
        }
    }

    override fun execute() {
        if (agendaIndex >= 0) meeting.setCurrentAgenda(agenda)
        val effectivity = effectivity()
        val newsDegree =
            1.0 - meeting.currentCharacters.intersect(info.knownTo).size / (.0 + meeting.currentCharacters.size)
        agenda.informationKeys.add(infoKey)
        meeting.informationPresenters[infoKey] = sbjCharacter
        meeting.informationEffectivities[infoKey] = effectivity
        meeting.deployedInformationKeys.add(infoKey)

        val legacyEffectivity = agenda.mutualityEffectivity(parent, meeting, info, sbjCharObj)
        meeting.legacyMutualityAttention = clamp(
            meeting.legacyMutualityAttention + (10 * legacyEffectivity * newsDegree * sbjCharObj.will / ReadOnly.const("mutualityMax")).toInt() - 20,
            0, 100
        )
        val targetAgenda = agenda
        val previousPersuasiveness = targetAgenda.persuasiveness
        targetAgenda.applyPersuasivenessDelta(sbjCharacter, effectivity)
        val persuasivenessDelta = targetAgenda.persuasiveness - previousPersuasiveness
        val rejected = previousPersuasiveness > targetAgenda.rejectThreshold && targetAgenda.isRejected()
        meeting.currentAttention += MeetingAttention.informationChange(targetAgenda.type, effectivity, rejected)
        if (persuasivenessDelta != 0) {
            parent.onAgendaPersuasivenessChanged.forEach {
                it(meeting, targetAgenda, persuasivenessDelta)
            }
        }
        val newlyInformed = meeting.currentCharacters - parent.informations[infoKey]!!.knownTo
        parent.informations[infoKey]!!.knownTo.addAll(meeting.currentCharacters)
        DowntimeTalkInstrumentation.recordSharedInformation(
            parent.time,
            meeting,
            sbjCharacter,
            infoKey,
            newlyInformed
        )
        meeting.resolveAgendasByPersuasiveness(parent)
        val request = targetAgenda.attachedRequest
        if (meeting.currentAgenda == null && request?.origin == BuyRoutine.TRADE_ORIGIN) {
            meeting.agendas.firstOrNull { candidate ->
                candidate.attachedRequest?.let {
                    it.origin == BuyRoutine.COUNTEROFFER_ORIGIN &&
                        it.issuedBy == request.issuedTo && it.issuedTo == request.issuedBy
                } == true
            }?.let(meeting::setCurrentAgenda)
        }
        super.execute()
    }

    override fun deltaWill(): MutualityMatrix {
        val w = MutualityMatrix()
        val effectivity = agenda.mutualityEffectivity(parent, meeting, info, sbjCharObj)
        //affect relation with the agenda author
        w.addMutuality(agenda.author, sbjCharacter, effectivity, "AddInfo")
        //The information is known to the characters in the meeting.
        val newsCharacters = meeting.currentCharacters - info.knownTo
        //Direct mutuality change caused by the information, if any.
        newsCharacters.forEach { listener ->
            directMutualityChange(w, listener)
            NewAgenda.affectListenerMutuality(
                effectivity / ReadOnly.const("mutualityMax"), w, agenda, sbjCharacter, listener, parent
            )
        }
        return w
    }

    override fun isValid(): Boolean {
        val selected = if (agendaIndex >= 0) meeting.agendas.getOrNull(agendaIndex) else meeting.currentAgenda
        if (!reason(selected != null, "addInfo-noCurrentAgenda"))
            return false
        if (agendaIndex >= 0 && selected !== meeting.currentAgenda) {
            val request = selected!!.attachedRequest
            val isBuyer = when (request?.origin) {
                BuyRoutine.TRADE_ORIGIN -> sbjCharacter in request.issuedBy
                BuyRoutine.COUNTEROFFER_ORIGIN -> sbjCharacter in request.issuedTo
                else -> false
            }
            if (!reason(isBuyer && meeting.currentSpeaker == sbjCharacter, "addInfo-invalidAgenda")) return false
        }
        if (!reason(parent.informations[infoKey]?.knownTo?.contains(sbjCharacter) == true, "addInfo-unknownInfo")) return false
        //If the information is already presented in the meeting, it cannot be presented again.
        if (meeting.agendas.any { it.informationKeys.contains(infoKey) })
            return false
        if (!reason(
                effectivity() != 0,
                "AddInfo-NotEffective",
            )
        ) return false
        return true //We are assuming that the information is always valid. Whether the information is effective or not is a different matter.
    }

}