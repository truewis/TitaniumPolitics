package com.titaniumPolitics.game.core

import kotlin.random.Random

internal enum class ReactionKind { MUTUALITY, HEALTH, WILL }

internal object ReactionSpeech {
    fun choose(character: String, kind: ReactionKind, delta: Double, random: Random = Random.Default): String? {
        if (delta == 0.0 || random.nextInt(4) != 0) return null
        val direction = if (delta > 0) "positive" else "negative"
        val variant = random.nextInt(1, 3)
        val key = "Reaction-${kind.name.lowercase()}-$direction-$variant"
        return ReadOnly.scriptOrNull(key, character)
            ?: error("Missing reaction speech $key for $character")
    }
}
