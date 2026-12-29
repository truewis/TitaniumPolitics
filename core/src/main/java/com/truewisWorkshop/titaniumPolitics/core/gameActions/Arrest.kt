package com.titaniumPolitics.game.core.gameActions

import com.titaniumPolitics.game.core.GameState
import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.debugTools.Logger
import kotlinx.serialization.Serializable

@Serializable
data class Arrest(
    override val sbjCharacter: String,
    override val tgtPlace: String,
    var who: String,
    var destinationPlace: String? = null
) : GameAction() {
    constructor(sbjCharacter: String, tgtPlace: String, who: String, gameState: GameState) : this(
        sbjCharacter,
        tgtPlace,
        who
    ) {
        injectParent(gameState)
    }

    override fun execute() {
        val destination = destinationPlace ?: parent.places.values
            .filter { it.name.contains("rescueStation") }
            .minByOrNull { parent.places[tgtPlace]!!.distanceTo(it.name) ?: Int.MAX_VALUE }?.name
            ?: "tavern" // Fallback if no rescue station exists.
        val distance = parent.places[tgtPlace]!!.distanceTo(destination) ?: 1
        val duration = ReadOnly.constInt("MoveDuration") * distance
        parent.characters[who]?.let {
            it.forceMoveToPlace(destination)
            it.frozen += duration
            if (who == parent.playerName) {
                parent.setPlayerBlockingStatus("UnderArrest", duration)
            }
            Logger.write(
                "${it.name} has been arrested and moved to $destination.",
                Logger.LogLevel.ACTION_VERBOSE
            )
        }
        sbjCharObj.forceMoveToPlace(destination)
        sbjCharObj.frozen += duration
    }

    override fun isValid(): Boolean {
        return parent.characters.containsKey(who) &&
            parent.characters[who]!!.place.name == tgtPlace &&
            parent.characters[sbjCharacter]!!.place.name == tgtPlace &&
            !parent.characters[who]!!.isUnconscious &&
            parent.characters[sbjCharacter]!!.trait.contains("soldier") &&
            sbjCharacter in (parent.parties["safety"]?.members ?: emptySet())
    }
}