@file:OptIn(ExperimentalMaterialApi::class)

package com.jwoglom.controlx2.presentation.design

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.ExperimentalMaterialApi
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.pullrefresh.pullRefresh
import androidx.compose.material.pullrefresh.rememberPullRefreshState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.presentation.pump.PumpLinkPill
import com.jwoglom.controlx2.presentation.theme.Cx

/** Title line of a page. [closes] shows a cross instead of an arrow, for something that was opened on top. */
@Composable
fun CxTopBar(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    closes: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .heightIn(min = 60.dp)
            .padding(start = if (onBack != null) 4.dp else CxSpace.Screen + 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            CxIconButton(
                if (closes) Icons.Rounded.Close else Icons.AutoMirrored.Rounded.ArrowBack,
                if (closes) "Close" else "Back",
                onBack,
                tint = Cx.colors.text,
            )
            Spacer(Modifier.width(2.dp))
        }
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        actions()
    }
}

/**
 * Pull down to refresh. While a refresh runs, only a thin line moves at the top: the old values stay readable and
 * nothing covers the title.
 */
@Composable
fun CxRefreshBox(
    refreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    /** How far down the line and the pull marker start, when a bar lies over the top of this box. */
    topInset: Dp = 0.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val state = rememberPullRefreshState(refreshing, onRefresh)
    Box(modifier.fillMaxSize().pullRefresh(state)) {
        content()
        if (refreshing) {
            CxRefreshLine(Modifier.align(Alignment.TopCenter).padding(top = topInset))
        } else if (state.progress > 0f) {
            val pull = state.progress.coerceIn(0f, 1.4f)
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = topInset + (36 * pull).dp)
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(if (state.progress >= 1f) Cx.colors.accent else Cx.colors.surfaceRaised),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.Refresh, null,
                    tint = if (state.progress >= 1f) Cx.colors.onAccent else Cx.colors.textSecondary,
                    modifier = Modifier.size(22.dp).rotate(360f * pull),
                )
            }
        }
    }
}

/**
 * What scrolls out of sight fades at the edge instead of being cut through the middle of a line. Only where there is more to
 * see: a page that fits has no edges.
 */
@Composable
fun Modifier.softEdges(state: ScrollableState, top: Boolean = true, bottom: Boolean = true, page: Color = Cx.colors.background): Modifier {
    val clear = page.copy(alpha = 0f)
    return drawWithContent {
        drawContent()
        if (top && state.canScrollBackward) {
            val edge = 14.dp.toPx()
            drawRect(Brush.verticalGradient(listOf(page, clear), endY = edge), size = Size(size.width, edge))
        }
        if (bottom && state.canScrollForward) {
            val edge = 26.dp.toPx()
            val from = size.height - edge
            drawRect(Brush.verticalGradient(listOf(clear, page), startY = from, endY = size.height), Offset(0f, from), Size(size.width, edge))
        }
    }
}

/** How often the list around it has gone back to its top by itself. The field that is typed in may be out of sight then, and comes back (`wholeInView`). */
internal val LocalReturns = compositionLocalOf { 0 }

/**
 * A list holds on to its first row by the name of that row, so what comes in above it, a warning for example, lies out of sight. With this,
 * a list that stands at its top stays there. [CxPage] does it by itself; any other list with names (`item("name")`) needs it.
 */
@Composable
fun StayAtTop(list: LazyListState, onReturn: () -> Unit = {}) = LaunchedEffect(list) {
    // The name of the first row, for as long as the list stands at its top.
    var top: Any? = null
    snapshotFlow { (list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0) to list.layoutInfo.visibleItemsInfo }.collect { (isAtTop, rows) ->
        // No longer the first, and not moved up: something came in above it, and nobody has scrolled. It stands lower than it did
        // where there is not enough below it to fill the page. The list is at its end then.
        val isPushed = !isAtTop && rows.any { it.key == top && it.index > 0 && it.offset >= 0 }
        // Forgotten before the list is moved, so that it is moved once and never again and again.
        top = if (isAtTop) rows.firstOrNull { it.index == 0 }?.key else null
        if (isPushed) {
            list.requestScrollToItem(0)
            onReturn()
        }
    }
}

/**
 * A page of its own: title line, a scrolling list of cards, and room at the end for a button that stays in view.
 * [innerPadding] is what the surrounding screen gives (its bottom bar).
 *
 * On a phone on its side a page with a button has two columns: title and button at the left, the list at the right ([isLowAndWide]).
 */
@Composable
fun CxPage(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    /** A cross in place of the arrow, for a page that was opened on top of everything. */
    closes: Boolean = false,
    innerPadding: PaddingValues = PaddingValues(),
    refreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
    listState: LazyListState = rememberLazyListState(),
    /** Says in the title line when the pump is out of reach. Off for pages that have nothing to do with the pump. */
    showsLink: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
    /** What stands above [bottomBar] on a phone on its side, where the list has a column of its own. Upright it is not drawn. */
    beside: (@Composable () -> Unit)? = null,
    bottomBar: (@Composable () -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    val isLow = isLowAndWide()
    // Title and button at the left, the list at the right with all of the height
    val isSplit = isLow && bottomBar != null
    // On its side the title makes room for what is being typed.
    // Asked before the "&&": a composable that is only called at times made the list anew when the phone was turned, and the finger was out of its field.
    val isKeyboardUp = isKeyboardUp()
    val isVeryLow = isVeryLow()
    val hasTitle = !(isLow && isKeyboardUp)
    // Dose and button are seen together there, beside the keyboard and on a small phone too.
    val isTight = isSplit && (!hasTitle || isVeryLow)
    // The page ends at the keyboard, which covers the bottom bar: what is typed in would otherwise be scrolled to a place under the keyboard.
    val under = WindowInsets(bottom = innerPadding.calculateBottomPadding()).exclude(WindowInsets.ime)
    val edges = WindowInsets.safeDrawing.only(if (isLow) WindowInsetsSides.Top + WindowInsetsSides.Horizontal else WindowInsetsSides.Horizontal)
    var returns by remember { mutableIntStateOf(0) }
    StayAtTop(listState) { returns++ }

    val head: @Composable () -> Unit = {
        if (hasTitle) LessTextWhile(isTight) {
            CxTopBar(title, onBack = onBack, closes = closes) {
                if (showsLink) PumpLinkPill(Modifier.padding(end = 8.dp))
                actions()
            }
        }
    }
    val list: @Composable () -> Unit = {
        val rows: @Composable () -> Unit = {
            LazyColumn(
                state = listState,
                // Without a button at the end, the page goes on under the bar of the tabs.
                modifier = Modifier.fillMaxSize().softEdges(listState, bottom = false),
                contentPadding = (if (bottomBar == null || isSplit) under else WindowInsets(0))
                    .add(WindowInsets(CxSpace.Screen, if (isSplit) 8.dp else 4.dp, CxSpace.Screen, if (isSplit) 14.dp else 24.dp))
                    .asPaddingValues(),
                verticalArrangement = Arrangement.spacedBy(CxSpace.Cards),
                content = content,
            )
        }
        CompositionLocalProvider(LocalReturns provides returns) {
            Box { if (onRefresh != null) CxRefreshBox(refreshing, onRefresh) { rows() } else rows() }
        }
    }
    val bar: @Composable () -> Unit = {
        if (bottomBar != null) {
            // While there is more to see, the button stands on a bar with an edge, as the tabs do. At the end both go away.
            val edge = Cx.colors.hairline
            val ground = Cx.colors.surface
            // The button is what has to be seen, should there be no room for all of it.
            val scroll = rememberScrollState(Int.MAX_VALUE)
            LessTextWhile(isTight) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .drawBehind {
                            if (isSplit || !listState.canScrollForward) return@drawBehind
                            drawRect(ground)
                            drawRect(edge, size = Size(size.width, 1.dp.toPx()))
                        }
                        .then(if (isSplit) Modifier.verticalScroll(scroll) else Modifier)
                        .padding(under.asPaddingValues())
                        .padding(
                            start = CxSpace.Screen, end = if (isSplit) 0.dp else CxSpace.Screen,
                            top = if (isSplit) 4.dp else 10.dp, bottom = if (isSplit) 10.dp else 14.dp,
                        ),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) { bottomBar() }
            }
        }
    }
    val extra: @Composable () -> Unit = {
        if (isSplit && beside != null) LessTextWhile(isTight) { Box(Modifier.padding(start = CxSpace.Screen), contentAlignment = Alignment.Center) { beside() } }
    }
    val share = if (LocalDensity.current.fontScale > 1.25f) 0.46f else 0.42f

    // One layout for both, so that nothing is made anew when the phone is turned.
    Layout(
        contents = listOf(head, list, extra, bar),
        modifier = modifier
            .fillMaxSize()
            .background(Cx.colors.background)
            .windowInsetsPadding(edges)
            .imePadding(),
    ) { (tops, lists, extras, bars), constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val side = if (isSplit) (width * share).toInt().coerceAtMost(400.dp.roundToPx()) else width
        val top = tops.map { it.measure(Constraints(maxWidth = side, maxHeight = height)) }
        val topHeight = top.sumOf { it.height }
        val foot = bars.map { it.measure(Constraints(maxWidth = side, maxHeight = (height - topHeight).coerceAtLeast(0))) }
        val left = (height - topHeight - foot.sumOf { it.height }).coerceAtLeast(0)
        val between = extras.map { it.measure(Constraints.fixed(side, left)) }
        val main = lists.map { it.measure(if (isSplit) Constraints.fixed(width - side, height) else Constraints.fixed(width, left)) }
        layout(width, height) {
            top.forEach { it.place(0, 0) }
            main.forEach { if (isSplit) it.place(side, 0) else it.place(0, topHeight) }
            between.forEach { it.place(0, topHeight) }
            foot.forEach { it.place(0, height - it.height) }
        }
    }
}
