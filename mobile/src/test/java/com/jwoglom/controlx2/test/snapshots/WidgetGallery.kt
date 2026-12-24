package com.jwoglom.controlx2.test.snapshots

import android.graphics.Bitmap
import android.widget.RemoteViews
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.widget.Room
import com.jwoglom.controlx2.widget.WidgetFace
import com.jwoglom.controlx2.widget.WidgetShade
import com.jwoglom.controlx2.widget.WidgetStates
import com.jwoglom.controlx2.widget.widgetViews
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * The widget in every state, in the room that real launchers give it, to scale: dark and light, and in larger text. They are made by the
 * same code as on the phone. The sheets are `src/test/snapshots/gallery/widget-<name>.png`.
 *
 * Record: `./gradlew :mobile:recordRoborazziDebug --tests "*WidgetGallery*"`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h923dp-420dpi")
class WidgetGallery {
    private val states = WidgetStates()
    private val usual = listOf(Room.PIXEL_2X1, Room.PIXEL_4X1, Room.PIXEL_2X2, Room.PIXEL_4X2)
    private val others = listOf(Room.SMALLEST, Room.FIVE_COLUMNS, Room.SAMSUNG_2X1, Room.SAMSUNG_4X1, Room.SAMSUNG_2X2, Room.SAMSUNG_4X2)

    private fun sheet(name: String, some: List<Pair<String, () -> WidgetFace>>, shade: WidgetShade, rooms: List<Room>) {
        shade.set()
        val faces = some.map { it.first to it.second() }
        NotificationShade.sheet("widget-$name", rooms.map { room -> shade.dark to faces.map { (label, face) -> "$label, ${room.cells}" to shade.picture(face, room) } })
    }

    private fun inBoth(name: String, some: List<Pair<String, () -> WidgetFace>>, scale: Float = 1f, rooms: List<Room> = usual) {
        sheet("$name-dark", some, WidgetShade(true, scale), rooms)
        sheet("$name-light", some, WidgetShade(false, scale), rooms)
    }

    private fun save(name: String, picture: Bitmap) = File("src/test/snapshots/gallery/$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }

    /** One reading in every room, to see how it grows. */
    @Test fun rooms() {
        for (dark in listOf(true, false)) {
            val shade = WidgetShade(dark)
            shade.set()
            val face = states.readings.first().second()
            val columns = listOf(
                listOf(Room.SMALLEST, Room.FIVE_COLUMNS, Room.SAMSUNG_2X1, Room.PIXEL_2X1, Room.SAMSUNG_2X2, Room.PIXEL_2X2),
                listOf(Room.PIXEL_3X1, Room.SAMSUNG_4X1, Room.PIXEL_4X1, Room.SAMSUNG_4X2, Room.PIXEL_4X2),
                listOf(Room.PIXEL_4X3, Room.SIDEWAYS_2X1), listOf(Room.SIDEWAYS_4X1, Room.SIDEWAYS_4X2),
            )
            NotificationShade.sheet("widget-rooms-${if (dark) "dark" else "light"}", columns.map { c ->
                dark to c.map { "${it.cells}, ${it.widthDp.toInt()} x ${it.heightDp.toInt()}" to shade.picture(face, it) }
            })
        }
    }

    /** The picture for the list of widgets on an Android before 12: `src/main/res/drawable-nodpi/widget_preview.png` is this, copied by hand. */
    @Test fun preview() {
        val shade = WidgetShade(false)
        shade.set()
        val room = Room.PIXEL_2X1
        save("widget-preview", shade.picture(widgetViews(shade.app, states.readings.first().second(), room.size), room.widthDp, room.heightDp, ground = 0, marginDp = 0))
    }

    /** For the README: three sizes on no ground, as `widget-readme-<cells>.png`. */
    @Test fun readme() {
        val shade = WidgetShade(true)
        shade.set()
        val face = states.readings.first().second()
        for ((name, room) in listOf("2x1" to Room.PIXEL_2X1, "2x2" to Room.PIXEL_2X2, "4x2" to Room.PIXEL_4X2)) {
            save("widget-readme-$name", shade.picture(widgetViews(shade.app, face, room.size), room.widthDp, room.heightDp, ground = 0))
        }
    }

    /** The layout that Android 12 and later show in the list, at the size of a Pixel and at the lowest there is. */
    @Test fun previewLayout() {
        NotificationShade.sheet("widget-preview-layout", listOf(true, false).map { dark ->
            val shade = WidgetShade(dark)
            shade.set()
            dark to listOf(172f to 104f, 140f to 80f, 267f to 104f).map { (w, h) -> "${w.toInt()} x ${h.toInt()}" to shade.picture(RemoteViews(shade.app.packageName, R.layout.widget_preview), w, h) }
        })
    }

    @Test fun readings() = inBoth("readings", states.readings)
    @Test fun readingsElsewhere() = inBoth("readings-others", states.readings, rooms = others)
    @Test fun notices() = inBoth("notices", states.notices)
    @Test fun noticesElsewhere() = inBoth("notices-others", states.notices, rooms = others)

    /** What matters most, where there is little room. */
    private val few get() = states.all.filter { it.first in listOf("in range", "LOW, below the scale", "old reading", "no sensor", "an alarm", "an alarm, old reading", "out of reach", "no reading yet (after a restart)") }
    @Test fun largerText() = inBoth("text-1.3", few, 1.3f, usual + others)
    @Test fun muchLargerText() = inBoth("text-2.0", few, 2f, usual + others)
}
