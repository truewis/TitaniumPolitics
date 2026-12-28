package com.titaniumPolitics.game.core.gameActions

import com.titaniumPolitics.game.core.GameState
import com.titaniumPolitics.game.core.MeetingAgenda
import com.titaniumPolitics.game.core.MutualityMatrix
import com.titaniumPolitics.game.core.ReadOnly
import kotlinx.serialization.Serializable

@Serializable
//This class is used to end a speech and nominate a new speaker. This action is used by the current speaker.
data class Intercept(override val sbjCharacter: String, override val tgtPlace: String) : GameAction() {
    var agendaIndex: Int? = null
    var newAgenda: MeetingAgenda? = null
    constructor(sbjCharacter: String, tgtPlace: String, gameState: GameState) : this(sbjCharacter, tgtPlace) {
        injectParent(gameState)
    }

    override fun execute() {
        val meeting = parent.characters[sbjCharacter]!!.currentMeeting!!

        //The amount of attention gained can be modified here.
        meeting.currentAttention += 1
        meeting.legacyMutualityAttention += 20
        meeting.currentSpeaker = sbjCharacter
        meeting.interceptionBlocked = true
        val proposal = newAgenda
        if (proposal != null) {
            NewAgenda(sbjCharacter, tgtPlace, parent).apply { agenda = proposal }.executeProposal()
        } else {
            meeting.setCurrentAgenda(meeting.agendas[agendaIndex!!])
        }
        super.execute()
    }

    fun canIntercept(): Boolean {
        val meeting = parent.characters[sbjCharacter]?.currentMeeting ?: return false
        if (sbjCharacter !in meeting.currentCharacters || meeting.currentSpeaker == null ||
            meeting.currentSpeaker == sbjCharacter) return false
        if (!reason(!meeting.interceptionBlocked, "intercept-cooldown")) return false
        return reason(
            meeting.currentAttention <= 1,
            "intercept-attention"
        )
    }

    override fun isValid(): Boolean {
        if (!canIntercept()) return false
        val meeting = parent.characters[sbjCharacter]!!.currentMeeting!!
        if ((agendaIndex == null) == (newAgenda == null))
            return reason(false, "intercept-selectAgenda")
        val proposal = newAgenda
        if (proposal != null) {
            if (!reason(meeting.agendas.none { it == proposal }, "intercept-selectAgenda")) return false
            val action = NewAgenda(sbjCharacter, tgtPlace, parent).apply { agenda = proposal }
            if (!action.isValidProposal(true)) {
                invalidReason = action.invalidReason
                return false
            }
            return true
        }
        val target = agendaIndex?.let { meeting.agendas.getOrNull(it) }
        return reason(target != null && target !== meeting.currentAgenda, "intercept-selectAgenda")
    }

    override fun deltaWill(): MutualityMatrix {
        val meeting = parent.characters[sbjCharacter]!!.currentMeeting!!
        val factor = if (parent.characters[sbjCharacter]!!.trait.contains("provoker")) -15 else -10
        return MutualityMatrix().apply {
            this.addWill(
                sbjCharacter,
                parent.getMutNorm(
                    sbjCharacter,
                    meeting.currentSpeaker!!
                ) * factor * sbjCharObj.stats.pScale, "InterceptWill"
            )

            //Mutuality decreases before changing speaker.
            this.addMutuality(
                meeting.currentSpeaker!!,
                sbjCharacter,
                factor * parent.characters[meeting.currentSpeaker!!]!!.stats.pScale, "Intercept"
            )

            newAgenda?.let { proposal ->
                addAll(NewAgenda(sbjCharacter, tgtPlace, parent).apply { agenda = proposal }.deltaWill())
            }
        }

    }


}
