package com.titaniumPolitics.game.ui.widget

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SegmentedValueUITest {
    @Test
    fun largeValuesAndThresholdsShowUnsignedNumbers() {
        assertNull(segmentedValueText(6, 0))
        assertNull(segmentedValueText(2, 6))
        assertEquals("7", segmentedValueText(7, 0))
        assertEquals("7", segmentedValueText(-7, 0))
        assertEquals("2/8", segmentedValueText(2, 8))
        assertEquals("0/8", segmentedValueText(0, 8))
        assertEquals("3/8", segmentedValueText(-3, -8))
        assertEquals("2147483648", segmentedValueText(Int.MIN_VALUE, 0))
    }

    @Test
    fun reversedNegativeSegmentsFillFromTheSeparator() {
        assertFalse(segmentedValueFilled(-2, 0, 4, reverse = true))
        assertFalse(segmentedValueFilled(-2, 1, 4, reverse = true))
        assertTrue(segmentedValueFilled(-2, 2, 4, reverse = true))
        assertTrue(segmentedValueFilled(-2, 3, 4, reverse = true))
        assertTrue(segmentedValueFilled(2, 0, 4, reverse = false))
        assertFalse(segmentedValueFilled(2, 3, 4, reverse = false))
    }

    @Test
    fun allSegmentCountsAndNumericBarsHaveTheSameTotalWidth() {
        for (count in 1..6) {
            assertEquals(60f, segmentedBarWidth(count, 12f) * count, 0.0001f)
        }
        assertEquals(60f, segmentedBarWidth(1, 12f))
    }

    @Test
    fun barsAreTallerAndNumbersExtendBeyondThem() {
        assertEquals(10f, segmentedBarHeight(8f), 0.0001f)
        assertEquals(11f, segmentedTextHeight(8f), 0.0001f)
    }
}
