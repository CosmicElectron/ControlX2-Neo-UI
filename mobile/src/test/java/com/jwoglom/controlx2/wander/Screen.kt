package com.jwoglom.controlx2.wander

import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inspector.WindowInspector
import android.widget.TextView
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutInfo
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.unit.dp

/** Something on the screen that can be touched, with what it is called. */
internal class Thing(val node: SemanticsNode, val shown: Rect, density: Float) {
    private val c = node.config
    val name: String = words(node).joinToString(" ").trim()
    val isButton = SemanticsActions.OnClick in c
    val isField = SemanticsActions.SetText in c
    val scrolls = SemanticsActions.ScrollBy in c
    val enabled = SemanticsProperties.Disabled !in c
    /** Compose takes a touch next to a small thing as well, up to 48 dp, so that is its size for a finger. */
    val widthDp = maxOf(node.size.width.toFloat(), node.touchBoundsInRoot.width) / density
    val heightDp = maxOf(node.size.height.toFloat(), node.touchBoundsInRoot.height) / density
    override fun toString() = "'$name' (${widthDp.toInt()}x${heightDp.toInt()} dp)"
}

private fun words(n: SemanticsNode): List<String> = with(n.config) {
    getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
        getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
        listOfNotNull(getOrNull(SemanticsProperties.EditableText)?.text, getOrNull(SemanticsProperties.StateDescription))
}

/**
 * What is on the screen at one moment. When something lies on top of everything else, a question or a page that covers
 * the tabs, then only that counts: it is all that can be touched.
 */
internal class Screen(rule: ComposeTestRule) {
    /** Windows of Android itself, such as its AlertDialog, have no Compose in them. */
    val androidDialog: View?
    val top: SemanticsNode?
    val isDialog: Boolean
    val isCovered: Boolean
    val nodes: List<SemanticsNode>
    val density: Float

    /** The title of a question that lies on its page and has no window of its own, such as the two about a bolus. */
    private val card: String?

    init {
        // The handles and the menu of a text field are windows as well, but lead nowhere and hold nothing up.
        val windows = WindowInspector.getGlobalWindowViews().filter { v ->
            v.isAttachedToWindow && (v.layoutParams as? WindowManager.LayoutParams)?.type.let { it == null || it < WindowManager.LayoutParams.FIRST_SUB_WINDOW }
        }
        val roots = rule.onAllNodes(isRoot()).fetchSemanticsNodes(atLeastOneRootRequired = false)
        fun windowOf(n: SemanticsNode) = windows.indexOf((n.root as ViewRootForTest).view.rootView)
        val last = windows.lastOrNull()
        val topRoot = roots.filter { windowOf(it) >= 0 }.maxByOrNull(::windowOf)
        androidDialog = last?.takeIf { topRoot != null && windowOf(topRoot) < windows.lastIndex }
        top = topRoot
        isDialog = topRoot != null && windowOf(topRoot) > 0
        density = topRoot?.layoutInfo?.density?.density ?: 1f
        val all = mutableListOf<SemanticsNode>()
        fun walk(n: SemanticsNode) {
            all += n
            n.children.forEach(::walk)
        }
        topRoot?.let(::walk)
        val whole = topRoot?.size
        val covering = all.mapNotNull { n -> cover(n.layoutInfo, whole?.width ?: 0, whole?.height ?: 0) }.lastOrNull()
        val within = if (covering == null) all else all.filter { n -> generateSequence(n.layoutInfo) { it.parentInfo }.any { it === covering } }
        // The app's own background takes touches as well, but nothing that can be pressed lies outside of it.
        isCovered = all.count { SemanticsActions.OnClick in it.config } > within.count { SemanticsActions.OnClick in it.config }
        nodes = if (isCovered) within else all
        // On a small phone the card fills the window, and what bears its title lies around it.
        card = all.firstNotNullOfOrNull { n -> n.config.getOrNull(SemanticsProperties.PaneTitle)?.takeIf { it.endsWith("?") } }
    }

    /** The page that covers the tabs (Landing's OnTop): as large as the window, and takes every touch. */
    private fun cover(from: LayoutInfo, width: Int, height: Int): LayoutInfo? = generateSequence(from) { it.parentInfo }.firstOrNull { l ->
        l.width == width && l.height == height && l.getModifierInfo().any { it.modifier.javaClass.simpleName == "SuspendPointerInputElement" }
    }

    val things: List<Thing> by lazy {
        // Material's typed time keeps a second field for each of hour and minute that is measured and never placed.
        nodes.filter { it.layoutInfo.isPlaced }
            .filter { SemanticsActions.OnClick in it.config || SemanticsActions.SetText in it.config || SemanticsActions.ScrollBy in it.config }
            .map { Thing(it, it.boundsInRoot, density) }
            .filter { it.shown.width > 1 && it.shown.height > 1 }
    }

    val texts: List<String> by lazy { nodes.flatMap(::words) }
    val androidTexts: List<String> get() = androidDialog?.let(::textsOf).orEmpty()

    val isQuestion: Boolean get() = isDialog || card != null

    /** The title of the page. A question has none of its own kind, so its first words stand for it. */
    val title: String by lazy {
        when {
            androidDialog != null -> "Android dialog"
            isDialog -> "? " + (texts.firstOrNull { it.isNotBlank() } ?: "")
            card != null -> "? $card"
            else -> nodes.lastOrNull { SemanticsProperties.Heading in it.config && it.positionInRoot.y < 150 * density }?.let { words(it).joinToString(" ") }
                ?: "Home"
        }
    }

    /** Only the words, without where they are. Two moments with the same are the same page in the same state. */
    val signature: String get() = title + "|" + isDialog + isCovered + androidDialog + "|" + texts.joinToString("|")

    private fun textsOf(v: View): List<String> = when (v) {
        is TextView -> listOf(v.text.toString())
        is ViewGroup -> (0 until v.childCount).flatMap { textsOf(v.getChildAt(it)) }
        else -> emptyList()
    }.filter { it.isNotBlank() }

    // --- What must hold for every screen ---

    fun problems(): List<Pair<String, String>> = buildList {
        // What an error brings along for whoever is asked for help is only there after "Show details".
        (texts + androidTexts).filterNot { "name: ERROR" in it }.forEach { t ->
            NONSENSE.forEach { (what, pattern) -> pattern.find(t.replace("API_SECRET", "")) // so it is called in Nightscout
                ?.let { add("nonsense: $what" to "'${it.value}' in '${t.take(160)}'") } }
        }
        val touch = things.filter { it.isButton || it.isField }
        touch.filter { it.name.isEmpty() }.forEach { add("no name" to "$it at ${it.shown}") }
        touch.filter { it.widthDp < 39.5f && it.heightDp < 39.5f }.forEach { add("too small" to it.toString()) }
        for (i in touch.indices) for (j in i + 1 until touch.size) {
            val a = touch[i]
            val b = touch[j]
            if (isInside(a.node, b.node) || isInside(b.node, a.node)) continue
            // Material's own clock has twelve numbers of 48 dp on its face. The nearest one gets the touch.
            if (ON_THE_CLOCK.matches(a.name) && ON_THE_CLOCK.matches(b.name)) continue
            // A bar at the edge covers what is scrolled under it. That is meant so, unless it cannot be scrolled out again.
            if (scrollerOf(a.node) !== scrollerOf(b.node)) continue
            val common = a.shown.intersect(b.shown)
            // The bolus button sticks out of the bar of the tabs by a few dp, on purpose.
            if (common.width > 8 * density && common.height > 8 * density) add("overlap" to "$a and $b by ${(common.width / density).toInt()}x${(common.height / density).toInt()} dp")
        }
        addAll(coveredForGood())
    }

    /** Scrolled to the very end, and still the last button lies under a bar. */
    private fun coveredForGood(): List<Pair<String, String>> = things.filter { it.scrolls }.flatMap { s ->
        val range = s.node.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) ?: return@flatMap emptyList()
        val atEnd = range.value() >= range.maxValue()
        val atStart = range.value() <= 0f
        val inside = things.filter { (it.isButton || it.isField) && scrollerOf(it.node) === s.node.layoutInfo }
        val bars = things.filter { it.isButton && scrollerOf(it.node) == null && !isInside(s.node, it.node) }
        val middle = s.shown.center.y
        inside.flatMap { t ->
            bars.filter { bar ->
                val common = bar.shown.intersect(t.shown)
                common.width > 2 * density && common.height > 2 * density && ((atEnd && bar.shown.center.y > middle) || (atStart && bar.shown.center.y < middle))
            }.map { "covered for good" to "$t under $it" }
        }
    }

    /** A finger on the middle of it would press the bar that it is scrolled under. */
    fun isUnderBar(t: Thing): Boolean = scrollerOf(t.node).let { mine ->
        mine != null && things.any { it.isButton && it.shown.contains(t.shown.center) && scrollerOf(it.node) !== mine && !isInside(it.node, t.node) && !isInside(t.node, it.node) }
    }

    private fun isInside(outer: SemanticsNode, inner: SemanticsNode) = generateSequence(inner.parent) { it.parent }.any { it.id == outer.id }
    private fun scrollerOf(n: SemanticsNode): LayoutInfo? =
        generateSequence(n.parent) { it.parent }.firstOrNull { SemanticsActions.ScrollBy in it.config }?.layoutInfo

    companion object {
        private val ON_THE_CLOCK = Regex("""\d+ (o'clock|minutes|hours)""")
        private val NONSENSE = listOf(
            "null" to Regex("""\bnull\b""", RegexOption.IGNORE_CASE),
            "NaN" to Regex("""\bNaN\b"""),
            "infinity" to Regex("""Infinity|∞"""),
            "minus nothing" to Regex("""(?<![\d.,:/a-zA-Z] ?)[-−]0(?:[.,]0+)?(?![\d.,]*[1-9]|\d)"""),
            "exception" to Regex("""Exception|Throwable|\bat com\.|\bjava\.|\bkotlin\."""),
            "object" to Regex("""[A-Za-z]@[0-9a-f]{5,}|\b[a-z]+(?:\.[a-z0-9]+){2,}\.[A-Z]"""),
            "code name" to Regex("""\b(?:[A-Z][a-z0-9]+){2,}(?:Request|Response|State|Status|Enum|Type)\b|\b[A-Z]{3,}_[A-Z_]+\b"""),
            "placeholder" to Regex("""%[sd]\b|%\d?\.\d?f|\$\{|\{\d\}"""),
        )
    }
}
