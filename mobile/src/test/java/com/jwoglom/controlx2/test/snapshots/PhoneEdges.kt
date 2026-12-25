package com.jwoglom.controlx2.test.snapshots

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsCompat.Type
import org.robolectric.Shadows.shadowOf

/** The window as it is drawn now. It does not wait for a new frame, so it can be used while the clock stands still. */
fun View.windowPicture(): Bitmap = Bitmap.createBitmap(rootView.width, rootView.height, Bitmap.Config.ARGB_8888).also {
    PixelCopy.request((context as Activity).window, it, {}, Handler(Looper.getMainLooper()))
    shadowOf(Looper.getMainLooper()).idle()
}

/** What a phone takes of its own screen. A picture without it shows more room than there is. */
data class Edges(val camera: Dp = 0.dp, val top: Dp = 24.dp, val bottom: Dp = 24.dp, val keyboard: Dp = 0.dp, val isCameraAtRight: Boolean = false)

/** A phone turned to the left: the camera is at the left edge, in the middle of its height. */
val ON_ITS_SIDE = Edges(camera = 46.dp)

/** The keyboard for numbers takes more than half of a phone on its side. */
fun Edges.typing(keyboard: Dp) = copy(keyboard = keyboard)

/** [content] in a window whose size can change while it is open, as when the phone is turned. */
@Composable
fun TurnableWindow(width: Int, height: Int, scale: Float = 1f, content: @Composable () -> Unit) {
    val turned = Configuration(LocalConfiguration.current).apply { screenWidthDp = width; screenHeightDp = height }
    CompositionLocalProvider(LocalConfiguration provides turned, LocalDensity provides Density(LocalDensity.current.density, scale)) {
        Box(Modifier.requiredSize(width.dp, height.dp)) { content() }
    }
}

/** [content] in a window that has these edges, with what covers them drawn as plain areas. */
@Composable
fun PhoneEdges(edges: Edges, content: @Composable () -> Unit) {
    val root = LocalView.current.rootView
    val density = LocalDensity.current
    LaunchedEffect(root, edges, density) {
        fun px(dp: Dp) = with(density) { dp.roundToPx() }
        val insets = WindowInsetsCompat.Builder()
            .setInsets(Type.statusBars(), Insets.of(0, px(edges.top), 0, 0))
            .setInsets(Type.navigationBars(), Insets.of(0, 0, 0, px(edges.bottom)))
            .setInsets(Type.displayCutout(), if (edges.isCameraAtRight) Insets.of(0, 0, px(edges.camera), 0) else Insets.of(px(edges.camera), 0, 0, 0))
            .setInsets(Type.ime(), Insets.of(0, 0, 0, px(edges.keyboard)))
            .setVisible(Type.ime(), edges.keyboard > 0.dp)
            .build()
        ViewCompat.setOnApplyWindowInsetsListener(root) { _: View, _ -> insets }
        root.requestApplyInsets()
        ViewCompat.dispatchApplyWindowInsets(root, insets)
    }
    Box(Modifier.fillMaxSize()) {
        content()
        val covered = Color(0x59888888)
        if (edges.camera > 0.dp) Box(Modifier.align(if (edges.isCameraAtRight) Alignment.CenterEnd else Alignment.CenterStart).fillMaxHeight().width(edges.camera).background(Color(0x22888888)))
        if (edges.keyboard > 0.dp) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(edges.keyboard).background(Color(0xFF55585F)))
        else Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(edges.bottom).background(covered.copy(alpha = 0.12f)))
        Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(edges.top).background(covered.copy(alpha = 0.12f)))
    }
}
