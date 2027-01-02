package com.titaniumPolitics.game.core.gameActions

import com.titaniumPolitics.game.core.GameState
import kotlinx.serialization.Serializable

@Serializable
data class ShareInformation(
    override val sbjCharacter: String,
    override val tgtPlace: String,
    val infoKey: String,
    val recipient: String
) : GameAction() {
    constructor(
        sbjCharacter: String,
        tgtPlace: String,
        infoKey: String,
        recipient: String,
        gameState: GameState
    ) : this(sbjCharacter, tgtPlace, infoKey, recipient) {
        injectParent(gameState)
    }

    override fun execute() {
        parent.informations[infoKey]?.knownTo?.add(recipient)
    }

    override fun isValid(): Boolean {
        val info = parent.informations[infoKey] ?: return false
        return sbjCharacter in info.knownTo && recipient in parent.characters
    }

    override fun isProofOfWork(info: com.titaniumPolitics.game.core.Information): Boolean =
        info.type == com.titaniumPolitics.game.core.InformationType.ACTION &&
            (info.action as? ShareInformation)?.let {
                it.infoKey == infoKey && it.recipient == recipient
            } == true
}
