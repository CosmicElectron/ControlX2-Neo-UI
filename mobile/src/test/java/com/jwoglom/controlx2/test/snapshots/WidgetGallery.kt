package com.jwoglom.controlx2.test.snapshots

import com.jwoglom.controlx2.widget.Room
import com.jwoglom.controlx2.widget.WidgetFace
import com.jwoglom.controlx2.widget.WidgetShade
import com.jwoglom.controlx2.widget.WidgetStates
import com.jwoglom.controlx2.widget.sizeFor
import com.jwoglom.controlx2.widget.widgetViews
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

    /** The picture for the list of widgets on an Android before 12: `src/main/res/drawable-nodpi/widget_preview.png` is this, made by hand from it. */
    @Test fun preview() {
        val shade = WidgetShade(false)
        shade.set()
        val room = Room.THREE_BY_TWO
        val picture = shade.picture(states.readings.first().second(), room)
        val m = (6 * shade.app.resources.displayMetrics.density).toInt()
        val out = android.graphics.Bitmap.createBitmap(picture, m, m, picture.width - 2 * m, picture.height - 2 * m)
        java.io.File("src/test/snapshots/gallery/widget-preview.png").outputStream().use { out.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** For the README: three sizes on no ground, as `widget-readme-<cells>.png`. */
    @Test fun readme() {
        val shade = WidgetShade(true)
        shade.set()
        val face = states.readings.first().second()
        for (room in listOf(Room.TWO_BY_ONE, Room.TWO_BY_TWO, Room.FOUR_BY_TWO)) {
            val (w, h) = room.widthDp.toFloat() to room.heightDp.toFloat()
            val picture = shade.picture(widgetViews(shade.app, face, sizeFor(w, h)), w, h, ground = 0)
            java.io.File("src/test/snapshots/gallery/widget-readme-${room.cells.replace(" ", "")}.png").outputStream().use { picture.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    /** The layout that Android 12 and later show in the list. */
    @Test fun previewLayout() {
        val pictures = listOf(true, false).map { dark ->
            val shade = WidgetShade(dark)
            shade.set()
            shade.picture(android.widget.RemoteViews(shade.app.packageName, com.jwoglom.controlx2.R.layout.widget_preview), 203f, 129f)
        }
        NotificationShade.sheet("widget-preview-layout", listOf(true to listOf("dark" to pictures[0]), false to listOf("light" to pictures[1])))
    }

    @Test fun readings() = inBoth("readings", states.readings)
    @Test fun notices() = inBoth("notices", states.notices)

    /** What matters most, where there is little room. */
    private val few get() = states.all.filter { it.first in listOf("in range", "LOW, below the scale", "old reading", "no sensor", "an alarm", "an alarm, old reading", "out of reach", "no reading yet (after a restart)") }
    @Test fun largerText() = inBoth("text-1.3", few, 1.3f, rooms + Room.THREE_BY_TWO)
    @Test fun muchLargerText() = inBoth("text-2.0", few, 2f, rooms + Room.THREE_BY_TWO)
}
