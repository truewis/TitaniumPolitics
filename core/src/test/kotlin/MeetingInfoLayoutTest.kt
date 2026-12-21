package com.titaniumPolitics.game.ui.meeting

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MeetingInfoLayoutTest {
    @Test
    fun placesMultipleBubblesWithoutOverlappingAgendasOrEachOther() {
        val obstacles = mutableListOf(MeetingInfoLayout.Box(420f, 260f, 80f, 80f))
        val bounds = MeetingInfoLayout.Box(0f, 0f, 1000f, 600f)
        repeat(30) {
            val point = MeetingInfoLayout.place(
                MeetingInfoLayout.Point(460f, 300f), bounds, obstacles, 54f, 54f
            )
            val box = MeetingInfoLayout.Box(point.x - 27f, point.y - 27f, 54f, 54f)
            assertTrue(box.x >= bounds.x && box.y >= bounds.y)
            assertTrue(box.x + box.width <= bounds.x + bounds.width)
            assertTrue(box.y + box.height <= bounds.y + bounds.height)
            assertTrue(obstacles.none {
                box.x < it.x + it.width && box.x + box.width > it.x &&
                        box.y < it.y + it.height && box.y + box.height > it.y
            })
            obstacles.add(box)
        }
    }
}
