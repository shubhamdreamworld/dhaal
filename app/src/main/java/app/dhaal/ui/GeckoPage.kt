package app.dhaal.ui

import android.content.Context
import android.graphics.Point
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider
import android.view.inputmethod.CursorAnchorInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView

/**
 * The keyboard stays away once it was put away.
 *
 * When the cursor leaves a box the engine asks Android for a new connection to the keyboard, and
 * that alone brought a keyboard you had closed back up for a third of a second (31 Dec 2026).
 */
private class CalmKeyboard(private val engine: GeckoSession.TextInputDelegate) : GeckoSession.TextInputDelegate {
    private var leaving = false
    override fun restartInput(session: GeckoSession, reason: Int) {
        leaving = reason == GeckoSession.TextInputDelegate.RESTART_REASON_BLUR
        try { engine.restartInput(session, reason) } finally { leaving = false }
    }
    override fun showSoftInput(session: GeckoSession) { if (!leaving) engine.showSoftInput(session) }
    override fun hideSoftInput(session: GeckoSession) = engine.hideSoftInput(session)
    override fun updateSelection(session: GeckoSession, start: Int, end: Int, composingStart: Int, composingEnd: Int) =
        engine.updateSelection(session, start, end, composingStart, composingEnd)
    override fun updateExtractedText(session: GeckoSession, request: ExtractedTextRequest, text: ExtractedText) = engine.updateExtractedText(session, request, text)
    override fun updateCursorAnchorInfo(session: GeckoSession, info: CursorAnchorInfo) = engine.updateCursorAnchorInfo(session, info)
}

/**
 * Tells the page again that it is the one in front.
 *
 * Opened from another app while Dhaal was closed, a PDF took no typing at all: the engine was told
 * while it was still starting, and forgot (31 Dec 2026). Said again once the page is there.
 */
fun GeckoSession.refocus() { setFocused(false); setFocused(true) }

/** One of Dhaal's own pages (the PDF viewer, uBlock's popup) as a part of a Compose screen. */
@Composable
fun GeckoPage(session: GeckoSession, modifier: Modifier = Modifier, comebacks: Int = 0) =
    AndroidView(
        factory = { c -> PlacedGeckoView(c).apply { setSession(session); tag = comebacks } },
        update = { v -> if (v.tag != comebacks) { v.tag = comebacks; v.releaseSession(); v.setSession(session) } },
        onRelease = { it.releaseSession() },
        modifier = modifier,
    )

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
    override fun setSession(session: GeckoSession) {
        super.setSession(session)
        val d = session.textInput.delegate
        if (d !is CalmKeyboard) session.textInput.setDelegate(CalmKeyboard(d))
    }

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
