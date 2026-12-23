package com.jwoglom.controlx2.testutil

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import org.robolectric.Shadows.shadowOf
import java.lang.reflect.Proxy

/** The notification as Android draws it, and a finger. */
class NotificationButtons(private val context: Context, private val notification: Notification) {
    @Suppress("DEPRECATION")
    val closed: RemoteViews? get() = notification.contentView
    @Suppress("DEPRECATION")
    val open: RemoteViews? get() = notification.bigContentView
    @Suppress("DEPRECATION")
    val headsUp: RemoteViews? get() = notification.headsUpContentView

    private var pressed: PendingIntent? = null

    /** Draws [views] in such a way that a tap is caught here instead of being sent off. */
    fun draw(views: RemoteViews): View {
        val handler = Class.forName("android.widget.RemoteViews\$InteractionHandler")
        val catcher = Proxy.newProxyInstance(handler.classLoader, arrayOf(handler)) { _, _, args ->
            pressed = args[1] as PendingIntent
            true
        }
        return RemoteViews::class.java.getMethod("apply", Context::class.java, ViewGroup::class.java, handler).invoke(views, context, FrameLayout(context), catcher) as View
    }

    private fun View.isInSight(): Boolean = generateSequence(this) { it.parent as? View }.all { it.visibility == View.VISIBLE }
    private fun View.all(): Sequence<View> = sequenceOf(this) + ((this as? ViewGroup)?.let { g -> (0 until g.childCount).asSequence().flatMap { g.getChildAt(it).all() } } ?: emptySequence())
    private fun View.words(): String? =
        all().filterIsInstance<TextView>().filter { it.isInSight() }.joinToString(" ") { it.text }.ifEmpty { null } ?: contentDescription?.toString()

    /** What can be seen and pressed, by its words. */
    private fun buttons(views: RemoteViews): List<Pair<String, View>> =
        draw(views).all().filter { it.hasOnClickListeners() && it.isInSight() }.map { (it.words() ?: "a button without words") to it }.toList()

    val inOpen: List<String> get() = open?.let(::buttons).orEmpty().map { it.first }
    val inClosed: List<String> get() = closed?.let(::buttons).orEmpty().map { it.first }

    val inHeadsUp: List<String> get() = headsUp?.let(::buttons).orEmpty().map { it.first }

    fun textsOf(views: RemoteViews): List<String> = views.apply(context, FrameLayout(context)).all().filterIsInstance<TextView>().filter { it.isInSight() }.map { it.text.toString() }.toList()

    /** What a tap on this button sends. It has to be the same wherever the button is. */
    fun intent(button: String): Intent {
        val sent = listOfNotNull(open, closed, headsUp).mapNotNull { views ->
            pressed = null
            val view = buttons(views).firstOrNull { it.first.startsWith(button) }?.second ?: return@mapNotNull null
            view.performClick()
            checkNotNull(pressed) { "$button does nothing" }
        }
        check(sent.isNotEmpty()) { "no $button among $inOpen" }
        check(sent.distinct().size == 1) { "$button does different things" }
        return shadowOf(sent.first()).savedIntent
    }
}
