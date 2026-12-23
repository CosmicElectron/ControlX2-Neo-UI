package com.jwoglom.controlx2.test.snapshots

import android.app.Application
import android.app.Notification
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.os.Build
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.View
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.test.core.app.ApplicationProvider
import org.robolectric.RuntimeEnvironment
import java.io.File
import kotlin.math.roundToInt

/**
 * Android's notification shade, as far as a picture needs it. The template around the content is Android's own, taken from the
 * same method that Android's shade uses, and the views are inflated as from another app, because that is what the shade is.
 * Only the card behind it is painted here, in the colours of a Pixel.
 */
class NotificationShade(val dark: Boolean, val widthDp: Int = 411, val fontScale: Float = 1f) {
    /** The shade is not this app. Fonts of an app, for example, are only loaded inside of it. */
    class SystemUi(base: Context) : ContextThemeWrapper(base, android.R.style.Theme_DeviceDefault_DayNight) {
        override fun getPackageName() = "com.android.systemui"
        override fun getOpPackageName() = "com.android.systemui"
    }

    /** How high Android lets a card be: from Android 12 on, on 9 to 11, and on 8. */
    enum class Form(private val now: Int, private val nine: Int, private val eight: Int) {
        CLOSED(88, 106, 93), HEADS_UP(136, 136, 148), OPEN(400, 294, 284);

        val maxDp: Int get() = if (Build.VERSION.SDK_INT >= 31) now else if (Build.VERSION.SDK_INT >= 28) nine else eight
    }

    val app: Application
        get() = ApplicationProvider.getApplicationContext()
    private val density get() = app.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).roundToInt()

    /** Makes the whole phone dark or light, narrow or wide. Call it before the notification is built. */
    fun set() {
        RuntimeEnvironment.setQualifiers("w${widthDp}dp-h923dp-${if (dark) "night" else "notnight"}-420dpi")
        RuntimeEnvironment.setFontScale(fontScale)
        // Robolectric begins in 1970, and Android writes the age of a notification into its header.
        if (SystemClock.uptimeMillis() < 1_000_000_000L) SystemClock.setCurrentTimeMillis(REAL)
        // Robolectric leaves out where the app is installed, and Android compares that before it inflates views of another app.
        val info = app.applicationInfo
        for ((field, path) in listOf("scanSourceDir" to info.sourceDir, "scanPublicSourceDir" to info.publicSourceDir)) {
            android.content.pm.ApplicationInfo::class.java.getDeclaredField(field).apply { isAccessible = true }.set(info, path ?: "app.apk")
        }
    }

    fun view(n: Notification, form: Form): View {
        val context = SystemUi(app)
        val builder = Notification.Builder.recoverBuilder(context, n)
        @Suppress("DEPRECATION")
        val views: RemoteViews = when (form) {
            Form.CLOSED -> builder.createContentView()
            Form.HEADS_UP -> builder.createHeadsUpContentView() ?: builder.createContentView()
            Form.OPEN -> builder.createBigContentView() ?: builder.createContentView()
        }
        val parent = FrameLayout(context)
        val view = views.apply(context, parent)
        parent.addView(view)
        parent.measure(View.MeasureSpec.makeMeasureSpec(dp(widthDp - 32), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(dp(form.maxDp), View.MeasureSpec.AT_MOST))
        parent.layout(0, 0, parent.measuredWidth, parent.measuredHeight)
        return parent
    }

    fun picture(n: Notification, form: Form): Bitmap {
        val view = view(n, form)
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val r = dp(28).toFloat()
        canvas.clipPath(Path().apply { addRoundRect(0f, 0f, view.width.toFloat(), view.height.toFloat(), r, r, Path.Direction.CW) })
        canvas.drawColor(if (dark) 0xFF2A2B2F.toInt() else 0xFFF8F8FC.toInt())
        view.draw(canvas)
        return bitmap
    }

    companion object {
        private val REAL = java.time.Instant.now().toEpochMilli()

        /** Columns of pictures with a line of text over each, on one sheet. */
        fun sheet(name: String, columns: List<Pair<Boolean, List<Pair<String, Bitmap>>>>) {
            val gap = 28
            val caption = 34
            val width = columns.sumOf { c -> c.second.maxOf { it.second.width } + 2 * gap }
            val height = columns.maxOf { c -> c.second.sumOf { it.second.height + caption + gap } } + gap
            val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            var x = 0
            for ((dark, cards) in columns) {
                val w = cards.maxOf { it.second.width } + 2 * gap
                canvas.drawRect(x.toFloat(), 0f, (x + w).toFloat(), height.toFloat(), Paint().apply { color = if (dark) 0xFF0E0F13.toInt() else 0xFFD5DAE4.toInt() })
                val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 22f; typeface = Typeface.MONOSPACE; color = if (dark) Color.LTGRAY else Color.DKGRAY }
                var y = gap
                for ((label, picture) in cards) {
                    canvas.drawText(label, (x + gap).toFloat(), y + 20f, text)
                    canvas.drawBitmap(picture, (x + gap).toFloat(), (y + caption).toFloat(), null)
                    y += picture.height + caption + gap
                }
                x += w
            }
            val file = File("src/test/snapshots/gallery/$name.png")
            file.parentFile?.mkdirs()
            file.outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
