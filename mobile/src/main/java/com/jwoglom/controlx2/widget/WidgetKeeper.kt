package com.jwoglom.controlx2.widget

import android.content.Context
import android.os.PowerManager
import com.jwoglom.controlx2.pump.PumpNotificationContent

/**
 * Keeps the widget as true as the notification of the pump. It belongs to the service, like [com.jwoglom.controlx2.pump.PumpCardKeeper].
 *
 * Whenever the content of the notification is made, it is said here too. What it says is drawn when it differs from what was drawn. While the screen
 * is off nobody reads it: the minutes that go by are not drawn then, and news without the chart, which is ten pictures. So there is never an old number to
 * be seen when the screen comes on, which says it again at once, with the chart. With no widget on a home screen it does nothing but remember what was said, which costs a few bytes.
 *
 * @param ask makes the service say it again (the pump's notification does, and with it this)
 */
internal class WidgetKeeper(
    private val ask: () -> Unit,
    private val surface: WidgetSurface,
    private val screenIsOn: () -> Boolean,
    /** What changes how it is drawn besides the face: the size of the text, and dark or light on a phone that cannot do it by itself. */
    private val setting: () -> Any? = { null },
) {
    constructor(context: Context, ask: () -> Unit) : this(
        ask, AndroidWidgets(context.applicationContext), { context.getSystemService(PowerManager::class.java)?.isInteractive != false },
        { context.resources.configuration.let { listOf(it.fontScale, it.uiMode, it.screenWidthDp, context.resources.displayMetrics.density) } },
    )

    private var drawn: Any? = null

    /** @param onlyTime nothing but time has gone by since the notification was made */
    @Synchronized
    fun onContent(content: PumpNotificationContent, onlyTime: Boolean) {
        val face = widgetFace(content.card, content.chart, content.unit)
        WidgetBoard.said(face, ask)
        if (surface.ids().isEmpty()) {
            surface.cancelAgain()
            drawn = null
            WidgetBoard.isOwed = false
            return
        }
        val isOwed = WidgetBoard.isOwed
        val isRead = screenIsOn()
        if (!isOwed && onlyTime && !isRead) return
        val shown = if (isRead) face else face.copy(chart = null)
        val key = shown to setting()
        if (isOwed || key != drawn) {
            surface.draw(shown)
            drawn = key
            WidgetBoard.isOwed = false
        }
        surface.askAgainLater()
    }

    /** The service ends, and with it the link to the pump. What is on the screen says so, and not what it said last. */
    @Synchronized
    fun stop() {
        WidgetBoard.ended()
        if (surface.ids().isEmpty()) return
        surface.draw(stoppedFace())
        surface.cancelAgain()
        drawn = null
    }

    companion object {
        /** Without a word from the service for this long the widget is looked at again, by whoever is there. */
        const val SILENT_MS = 11 * 60 * 1000L
    }
}
