package com.titaniumPolitics.game.core

object AgendaRelationshipThresholds {
    fun praiseThreshold(character: Character, baseThreshold: Double): Double =
        (baseThreshold - personalityOffset(character)).coerceIn(
            ReadOnly.const("mutualityMin"),
            ReadOnly.const("mutualityMax")
        )

    fun denounceThreshold(character: Character, baseThreshold: Double): Double =
        (baseThreshold + personalityOffset(character)).coerceIn(
            ReadOnly.const("mutualityMin"),
            ReadOnly.const("mutualityMax")
        )

    private fun personalityOffset(character: Character): Double {
        val relativePathos = (character.stats.pScale - character.stats.eScale).coerceIn(-1.0, 1.0)
        return relativePathos * ReadOnly.const("AgendaMutualityPersonalityOffset")
    }
}
