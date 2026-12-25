package com.jwoglom.controlx2.presentation.design

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.ExperimentalWearFoundationApi
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyColumnDefaults
import androidx.wear.compose.foundation.lazy.ScalingLazyListScope
import androidx.wear.compose.foundation.lazy.ScalingLazyListState
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.foundation.rememberActiveFocusRequester
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.foundation.rotary.rotaryScrollable
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeSource
import androidx.wear.compose.material.TimeText
import androidx.wear.compose.material.TimeTextDefaults

/** While [held], a swipe to the right does not leave the page. WearApp gives it to every page. */
@Stable
class SwipeLock {
    var held by mutableStateOf(false)
}

val LocalSwipeLock = staticCompositionLocalOf { SwipeLock() }

/** Keeps the page on the screen while [held]: neither a swipe nor the back key leaves it. Only for the seconds an answer takes. */
@Composable
fun HoldPage(held: Boolean) {
    val lock = LocalSwipeLock.current
    BackHandler(enabled = held) {}
    DisposableEffect(lock, held) {
        lock.held = held
        onDispose { lock.held = false }
    }
}

/** The shorter side of the screen: its diameter on a round watch. */
@Composable
fun screenSize(): Dp = LocalConfiguration.current.let { min(it.screenWidthDp.dp, it.screenHeightDp.dp) }

/** True on the smallest watches (192 dp), where some things have to stand closer or stay away. */
@Composable
fun isSmallScreen(): Boolean = screenSize() < 210.dp

/** True from 44 mm on (225 dp). A 40 mm watch (216 dp) is neither small nor large: letters as on a large one, and less air. */
@Composable
fun isLargeScreen(): Boolean = screenSize() >= 225.dp

/**
 * For a view that must fit the screen whole, such as the first view of the home page: large text grows only up to
 * [max]. Everything in a list grows as much as the user has asked for.
 */
@Composable
fun CapFontScale(max: Float, content: @Composable () -> Unit) {
    val now = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(now.density, now.fontScale.coerceAtMost(max)), content = content)
}

/** One line that must not run into what stands beside it: where [text] is wider than [room] at the user's text size, all of it is a little smaller. */
@Composable
fun FitWidth(text: AnnotatedString, style: TextStyle, room: Dp, content: @Composable () -> Unit) {
    val now = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val fitting = remember(text, style, room, now) {
        fun wide(density: Density) = measurer.measure(text, style, softWrap = false, maxLines = 1, density = density).size.width / now.density
        // Android lets large letters grow less than small ones, so what fits is counted from letters that have not grown.
        // A little less than fits, because letters do not shrink evenly.
        if (wide(now) <= room.value) now else Density(now.density, room.value / wide(Density(now.density, 1f)) * 0.985f)
    }
    CompositionLocalProvider(LocalDensity provides fitting, content = content)
}

private object PictureTime : TimeSource {
    override val currentTime: String @Composable get() = "10:08"
}

/** The time of day along the top edge. [WxList] and [WxStill] bring it, so a screen seldom needs it itself. */
@Composable
fun WxClock(modifier: Modifier = Modifier) {
    CapFontScale(1.15f) {
        TimeText(
            modifier = modifier,
            timeSource = if (LocalInspectionMode.current) PictureTime else TimeTextDefaults.timeSource(TimeTextDefaults.timeFormat()),
            timeTextStyle = WxType.Note.copy(fontSize = 13.sp, color = Wx.colors.textSecondary),
        )
    }
}

/** How far a list has been scrolled from its top, in pixels. Large once its first item has left the screen. */
@Composable
fun rememberScrolled(state: ScalingLazyListState, topPadding: Dp = 0.dp): State<Float> {
    val padding = with(LocalDensity.current) { topPadding.toPx() }
    return remember(state, padding) {
        derivedStateOf {
            val info = state.layoutInfo
            if (info.totalItemsCount == 0 || !state.canScrollBackward) return@derivedStateOf 0f
            val first = info.visibleItemsInfo.firstOrNull { it.index == 0 } ?: return@derivedStateOf Float.MAX_VALUE
            val top = info.viewportSize.height / 2f + first.unadjustedOffset - first.unadjustedSize / 2f
            (padding - top).coerceAtLeast(0f)
        }
    }
}

private val ListTop = 34.dp
private val ListBottom = 56.dp

/**
 * A page that scrolls: the clock (it leaves when the list moves), the list, the mark that shows where you are, and the
 * crown or bezel. Use it for every page with rows.
 *
 * ```
 * WxList(title = "Alerts") {
 *     item { WxRow(...) }
 * }
 * ```
 */
@OptIn(ExperimentalWearFoundationApi::class)
@Composable
fun WxList(
    modifier: Modifier = Modifier,
    title: String? = null,
    state: ScalingLazyListState = rememberScalingLazyListState(initialCenterItemIndex = 0),
    contentPadding: PaddingValues? = null,
    /** The mark that shows where you are only appears once the list has moved. For a page whose edge is in use. */
    quietMark: Boolean = false,
    /** Drawn over the list, for things that belong to the edge of the screen. */
    overlay: @Composable BoxScope.() -> Unit = {},
    content: ScalingLazyListScope.() -> Unit,
) {
    val side = screenSize() * 0.055f
    val padding = contentPadding ?: PaddingValues(start = side, end = side, top = ListTop, bottom = ListBottom)
    val scrolled by rememberScrolled(state, padding.calculateTopPadding())
    val fadeOver = with(LocalDensity.current) { 28.dp.toPx() }
    Box(modifier.fillMaxSize().background(Wx.colors.background)) {
        ScalingLazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = state,
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(5.dp),
            autoCentering = null,
            // Narrower towards the round edge than Wear's default, so that the value at the end of a row stays on the screen.
            scalingParams = ScalingLazyColumnDefaults.scalingParams(edgeScale = 0.62f, edgeAlpha = 0.7f, minTransitionArea = 0.42f, maxTransitionArea = 0.62f),
            flingBehavior = ScrollableDefaults.flingBehavior(),
            rotaryScrollableBehavior = RotaryScrollableDefaults.behavior(state),
        ) {
            if (title != null) item { WxTitle(title) }
            content()
        }
        overlay()
        WxClock(
            Modifier.graphicsLayer {
                val gone = (scrolled / fadeOver).coerceIn(0f, 1f)
                alpha = 1f - gone
                translationY = -gone * fadeOver / 2
            }
        )
        PositionIndicator(state, if (quietMark) Modifier.graphicsLayer { alpha = (scrolled / fadeOver).coerceIn(0f, 1f) } else Modifier)
    }
}

/** The name of a page, the first thing in its list. */
@Composable
fun WxTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = WxType.Title,
        color = Wx.colors.text,
        textAlign = TextAlign.Center,
        modifier = modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 6.dp).semantics { heading() },
    )
}

/** Names a group of rows. */
@Composable
fun WxGroupTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = WxType.Note,
        color = Wx.colors.textMuted,
        modifier = modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 2.dp).semantics { heading() },
    )
}

/** What is free over a page that fills the screen. */
internal val StillTop = 26.dp

/**
 * A page with one thing on it, in the middle of the screen: a question, an answer, a wait. It scrolls, by finger and
 * by crown, only when the text is too long for the screen.
 *
 * @param clock false where the top is needed for something else
 * @param bottom drawn over the lower edge: room for a [WxEdgeButton]. Leave [bottomSpace] for it.
 */
@OptIn(ExperimentalWearFoundationApi::class)
@Composable
fun WxStill(
    modifier: Modifier = Modifier,
    clock: Boolean = true,
    bottomSpace: Dp = 22.dp,
    bottom: (@Composable BoxScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scroll = rememberScrollState()
    val height = LocalConfiguration.current.screenHeightDp.dp
    Box(modifier.fillMaxSize().background(Wx.colors.background)) {
        Column(
            Modifier
                .fillMaxSize()
                .rotaryScrollable(RotaryScrollableDefaults.behavior(scroll), rememberActiveFocusRequester())
                .verticalScroll(scroll)
                .heightIn(min = height)
                .padding(horizontal = Wx.Side)
                .padding(top = StillTop, bottom = bottomSpace),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
            content = content,
        )
        if (clock) WxClock(Modifier.graphicsLayer { alpha = 1f - (scroll.value / 40f).coerceIn(0f, 1f) })
        bottom?.invoke(this)
        if (scroll.maxValue > 0) PositionIndicator(scroll)
    }
}
