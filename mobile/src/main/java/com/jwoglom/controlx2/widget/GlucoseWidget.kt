package com.jwoglom.controlx2.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.SizeF
import android.widget.RemoteViews

/**
 * What the service has said last, for a widget that is drawn by Android's request: when it is put on the home screen, and when the
 * phone has started and the launcher asks. It lives as long as the process does, and a process that Android has begun anew knows nothing,
 * so then the widget says that there is no reading yet, and never an old number as one of now.
 */
internal object WidgetBoard {
    @Volatile var face: WidgetFace? = null
        private set

    /** The service ended: the link to the pump is gone with it. */
    @Volatile var hasEnded: Boolean = false
        private set

    /** Makes the service say it again. Null where there is no service in this process. */
    @Volatile var ask: (() -> Unit)? = null
        private set

    /** When it was said, on the clock that runs while the phone sleeps. */
    @Volatile private var saidAt = 0L

    /** A widget has come into being, or the launcher has asked: the next thing the service says is drawn, whether it is new or not. */
    @Volatile var isOwed: Boolean = false

    fun said(face: WidgetFace, ask: () -> Unit) {
        this.face = face
        this.ask = ask
        hasEnded = false
        saidAt = SystemClock.elapsedRealtime()
    }

    /** What was said a while ago may only be true as of then: "3 min ago" is not true for long. */
    fun isOld(): Boolean = SystemClock.elapsedRealtime() - saidAt > FRESH_MS

    fun ended() {
        face = null
        ask = null
        hasEnded = true
    }

    /** What a widget that is drawn now says. */
    fun now(): WidgetFace = face ?: if (hasEnded) stoppedFace() else waitingFace()

    fun reset() {
        face = null
        ask = null
        hasEnded = false
        isOwed = false
    }

    private const val FRESH_MS = 90_000L
}

/**
 * The Glucose widget: glucose with its arrow and age, insulin on board, and the last three hours, according to the room it has. It asks
 * the pump for nothing and Android for no updates: the service draws it whenever the notification of the pump says something new
 * ([WidgetKeeper]).
 */
class GlucoseWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = drawAll(context, manager, ids)

    /** The widget was made larger or smaller, or the launcher has another grid now: it is drawn anew for exactly that room. */
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, newOptions: Bundle) = drawAll(context, manager, intArrayOf(id))

    override fun onDisabled(context: Context) {
        AndroidWidgets(context).cancelAgain()
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_AGAIN) {
            // Nothing has been said for a while. If the service is here, it says what is true now. If not, the widget says that it knows nothing.
            val ask = WidgetBoard.ask
            if (ask != null) ask() else drawAll(context, AppWidgetManager.getInstance(context), AndroidWidgets(context).ids())
        } else super.onReceive(context, intent)
    }

    companion object {
        const val ACTION_AGAIN = "com.jwoglom.controlx2.action.WIDGET_AGAIN"
    }
}

private fun drawAll(context: Context, manager: AppWidgetManager, ids: IntArray) {
    if (ids.isEmpty()) return
    // The age in a widget is only true when it was drawn. If the service is here and has not said anything for a while, it is asked, and
    // until it has answered there is nothing to show but what a widget shows before its first drawing.
    val ask = WidgetBoard.ask
    if (ask != null && WidgetBoard.isOld()) {
        WidgetBoard.isOwed = true
        ask()
        return
    }
    val face = WidgetBoard.now()
    for (id in ids) manager.updateAppWidget(id, viewsFor(context, manager, id, face))
}

/** Each widget has its own size, so each gets its own views. */
internal fun viewsFor(context: Context, manager: AppWidgetManager, id: Int, face: WidgetFace): RemoteViews = widgetViews(context, face, roomsOf(manager.getAppWidgetOptions(id)))

/**
 * The sizes this widget really has, upright first and then on its side. Android 12 and later have a list of them. Before, and with a
 * launcher that does not fill it, there are the least and the most: a phone held upright gives the least width and the most height, and
 * one on its side the other two. While nothing is said it is the usual room.
 */
internal fun roomsOf(options: Bundle?): List<SizeF> {
    fun List<SizeF>.real() = filter { it.width > 0f && it.height > 0f }.distinct().take(MOST_ROOMS)
    if (options == null) return listOf(USUAL_ROOM)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        @Suppress("DEPRECATION")
        val exact = options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES).orEmpty().filterNotNull().real()
        if (exact.isNotEmpty()) return exact
    }
    fun of(width: String, height: String) = SizeF(options.getInt(width, 0).toFloat(), options.getInt(height, 0).toFloat())
    return listOf(
        of(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT),
        of(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT),
    ).real().ifEmpty { listOf(USUAL_ROOM) }
}

/** Android takes no more than 16. A phone has two, one that folds has four. */
private const val MOST_ROOMS = 8

/** What the keeper needs of Android, so that it is tested without a launcher. */
internal interface WidgetSurface {
    /** The widgets that are on a home screen. Empty: there is nothing to draw and nothing to keep. */
    fun ids(): IntArray
    fun draw(face: WidgetFace)

    /** A reminder to look at the widget if the service has not been heard from for a while. */
    fun askAgainLater()
    fun cancelAgain()
}

internal class AndroidWidgets(private val context: Context) : WidgetSurface {
    private val manager get() = AppWidgetManager.getInstance(context)

    override fun ids(): IntArray = manager.getAppWidgetIds(ComponentName(context, GlucoseWidget::class.java))

    override fun draw(face: WidgetFace) {
        for (id in ids()) manager.updateAppWidget(id, viewsFor(context, manager, id, face))
    }

    private fun reminder(): PendingIntent = PendingIntent.getBroadcast(
        context, 3011, Intent(context, GlucoseWidget::class.java).setAction(GlucoseWidget.ACTION_AGAIN), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Not exact and not waking: if the phone sleeps, it is looked at when the phone wakes. */
    override fun askAgainLater() {
        context.getSystemService(AlarmManager::class.java)?.set(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + WidgetKeeper.SILENT_MS, reminder())
    }

    override fun cancelAgain() {
        context.getSystemService(AlarmManager::class.java)?.cancel(reminder())
    }
}
