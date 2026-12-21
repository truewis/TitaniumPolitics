package com.titaniumPolitics.game.ui

import com.titaniumPolitics.game.core.Information
import com.titaniumPolitics.game.core.InformationType
import com.titaniumPolitics.game.core.ReadOnly
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Locale

class InformationDetailsTest {
    @Test
    fun allGenericInformationTypesProduceReadableSnapshotDetails() {
        ReadOnly.setLocale(Locale.ENGLISH)
        val types = InformationType.values().filterNot {
            it == InformationType.RESOURCES || it == InformationType.APPARATUS
        }
        types.forEach { type ->
            val info = Information(type = type, amount = 17, description = "Snapshot detail").apply {
                variables["sample"] = 3.5
            }
            val lines = InformationDetails.lines(info)
            assertTrue(lines.any { it.contains("Type:") && !it.contains("InfoBubbleUI-type-") }, "$type has a type label")
            assertTrue(lines.any { it.contains("Snapshot detail") }, "$type has its description")
            assertTrue(lines.any { it.contains("sample") && it.contains("3.5") }, "$type has its snapshot values")
        }
    }

    @Test
    fun workforceUsesRecordedCountRatherThanCurrentPlaceState() {
        ReadOnly.setLocale(Locale.ENGLISH)
        val info = Information(type = InformationType.HUMAN_RESOURCES, amount = 17)
        assertTrue(InformationDetails.lines(info).any { it == "Amount: 17" })
    }

    @Test
    fun accidentRetainsRecordedDescriptionAndSeverity() {
        ReadOnly.setLocale(Locale.ENGLISH)
        val info = Information(type = InformationType.ACCIDENT, amount = 2, description = "FIRE")
        val lines = InformationDetails.lines(info)
        assertTrue(lines.any { it == "Description: FIRE" })
        assertTrue(lines.any { it == "Amount: 2" })
        assertTrue(lines.any { it.startsWith("Source: Unknown") })
    }

    @Test
    fun koreanDetailsUseLocalizedLabels() {
        try {
            ReadOnly.setLocale(Locale.KOREAN)
            val lines = InformationDetails.lines(Information(type = InformationType.HUMAN_RESOURCES, amount = 17))
            assertTrue(lines.any { it == "종류: 인력" })
            assertTrue(lines.any { it == "수량: 17" })
            assertFalse(lines.any { it.contains("Unknown property") })
        } finally {
            ReadOnly.setLocale(Locale.ENGLISH)
        }
    }
}
