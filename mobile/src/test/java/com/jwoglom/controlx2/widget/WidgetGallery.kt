package com.jwoglom.controlx2.widget

import com.jwoglom.controlx2.test.snapshots.NotificationShade
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The widget in every state, in the room of a launcher: 2 x 1, 4 x 1, 2 x 2 and 4 x 2 cells, dark and light, and in larger text. They are
 * made by the same code as on the phone. The sheets are `src/test/snapshots/gallery/widget-<name>.png`.
 *
 * Record: `./gradlew :mobile:recordRoborazziDebug --tests "*WidgetGallery*"`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h923dp-420dpi")
class WidgetGallery {
    private val states = WidgetStates()
    private val rooms = listOf(Room.TWO_BY_ONE, Room.FOUR_BY_ONE, Room.TWO_BY_TWO, Room.FOUR_BY_TWO)

    private fun sheet(name: String, some: List<Pair<String, () -> WidgetFace>>, shade: WidgetShade, rooms: List<Room> = this.rooms) {
        shade.set()
        val faces = some.map { it.first to it.second() }
        val columns = rooms.map { room -> shade.dark to faces.map { (label, face) -> "$label, ${room.cells}" to shade.picture(face, room) } }
        NotificationShade.sheet("widget-$name", columns)
    }

    private fun inBoth(name: String, some: List<Pair<String, () -> WidgetFace>>, scale: Float = 1f, rooms: List<Room> = this.rooms) {
        sheet("$name-dark", some, WidgetShade(true, scale), rooms)
        sheet("$name-light", some, WidgetShade(false, scale), rooms)
    }

    @Test fun readings() = inBoth("readings", states.readings)
    @Test fun notices() = inBoth("notices", states.notices)

    /** What matters most, where there is little room. */
    private val few get() = states.all.filter { it.first in listOf("in range", "LOW, below the scale", "old reading", "no sensor", "an alarm", "an alarm, old reading", "out of reach", "no reading yet (after a restart)") }
    @Test fun largerText() = inBoth("text-1.3", few, 1.3f, rooms + Room.THREE_BY_TWO)
    @Test fun muchLargerText() = inBoth("text-2.0", few, 2f, rooms + Room.THREE_BY_TWO)
}
