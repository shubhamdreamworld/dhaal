package app.dhaal.ui

import android.content.Context
import android.graphics.Point
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView

/** One of Dhaal's own pages (the PDF viewer, uBlock's popup) as a part of a Compose screen. */
@Composable
fun GeckoPage(session: GeckoSession, modifier: Modifier = Modifier) =
    AndroidView(factory = { c -> PlacedGeckoView(c).apply { setSession(session) } }, onRelease = { it.releaseSession() }, modifier = modifier)

/**
 * GeckoView whose links and buttons are where you see them, for TalkBack.
 *
 * The engine learns where its view is on the screen when Android asks views what they cover, and
 * Compose answers that for the views inside it. So on the PDF screen it took the page to begin at
 * the top of the screen, and TalkBack's frames were as far too high as the bars above the page are
 * tall (31 Dec 2026). Telling it later is no cure: it then counts the distance twice. Instead each
 * answer is moved by the difference between where the view is and where the engine puts the page.
 * (What a finger touches is found by its place in the page, which was right all along.)
 */
open class PlacedGeckoView(context: Context) : GeckoView(context) {
    private var engine: AccessibilityNodeProvider? = null
    private var placed: AccessibilityNodeProvider? = null

    override fun getAccessibilityNodeProvider(): AccessibilityNodeProvider? {
        val p = super.getAccessibilityNodeProvider() ?: return null
        if (p !== engine) { engine = p; placed = Placed(p) }
        return placed
    }

    private val at = IntArray(2)
    private val box = Rect()
    private val start = Point() // where the engine puts the top left of the page
    private fun place(info: AccessibilityNodeInfo) {
        // The page as a whole; zoomed in, it is larger than the view and doesn't say.
        engine?.createAccessibilityNodeInfo(AccessibilityNodeProvider.HOST_VIEW_ID)?.getBoundsInScreen(box)
        if (box.width() == width) start.set(box.left, box.top)
        getLocationOnScreen(at)
        if (at[0] == start.x && at[1] == start.y) return
        info.getBoundsInScreen(box)
        box.offset(at[0] - start.x, at[1] - start.y)
        info.setBoundsInScreen(box)
    }

    private inner class Placed(private val p: AccessibilityNodeProvider) : AccessibilityNodeProvider() {
        override fun createAccessibilityNodeInfo(id: Int): AccessibilityNodeInfo? = p.createAccessibilityNodeInfo(id)?.also(::place)
        override fun findFocus(focus: Int): AccessibilityNodeInfo? = p.findFocus(focus)?.also(::place)
        override fun findAccessibilityNodeInfosByText(text: String, id: Int): List<AccessibilityNodeInfo>? = p.findAccessibilityNodeInfosByText(text, id)
        override fun performAction(id: Int, action: Int, arguments: Bundle?) = p.performAction(id, action, arguments)
        override fun addExtraDataToAccessibilityNodeInfo(id: Int, info: AccessibilityNodeInfo, key: String, arguments: Bundle?) = p.addExtraDataToAccessibilityNodeInfo(id, info, key, arguments)
    }
}
