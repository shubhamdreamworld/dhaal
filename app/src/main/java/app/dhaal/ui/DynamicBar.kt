package app.dhaal.ui

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.mozilla.geckoview.GeckoView

/**
 * The toolbar that follows your finger, like Chrome's and Firefox's on Android.
 *
 * The page (GeckoView) always fills the whole screen; the toolbar is drawn over it and slid
 * away by [offset] pixels (0 = fully shown, [maxPx] = fully hidden). Gecko is told the
 * toolbar's height once ([GeckoView.setDynamicToolbarMaxHeight]) and how much of it is on
 * screen on every frame ([GeckoView.setVerticalClipping]), so the page never relayouts and
 * `position: fixed` footers ride just above the bar.
 *
 * Clipping follows android-components' EngineViewClippingBehavior: 0 while the bar is fully
 * shown, −maxPx once it is fully hidden (Gecko already leaves room for a shown bar).
 */
@Stable
class DynamicBar(private val scope: CoroutineScope, private val density: Float) {
    /** Height the bar can slide away (the toolbar's own height), in px. */
    var maxPx by mutableIntStateOf(0)
    /** How far the bar has slid away right now, 0..[maxPx]. */
    var offset by mutableFloatStateOf(0f)
        private set

    /** The bar must stay on screen (Find/Zoom open, new-tab page…): scrolling doesn't move it. */
    var pinned = false
        set(v) { if (v && !field) show(); field = v }

    private var fingerDown = false
    private var lastDir = 0
    private var anim: Job? = null
    private var settle: Job? = null

    /** The page scrolled by [dyCss] CSS pixels and is now at [y]. */
    fun onScroll(dyCss: Int, y: Int) {
        if (pinned || maxPx == 0) return
        if (y <= 0) { show(); return }
        if (dyCss == 0) return
        anim?.cancel()
        offset = (offset + dyCss * density).coerceIn(0f, maxPx.toFloat())
        lastDir = if (dyCss > 0) 1 else -1
        scheduleSettle()
    }

    /** Every touch on the page: the bar only snaps open/closed once the finger is up. */
    fun onTouch(ev: MotionEvent) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { fingerDown = true; settle?.cancel() }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { fingerDown = false; scheduleSettle() }
        }
    }

    /** Scrolling (or a fling) stopped part-way: finish the move in the direction it was going. */
    private fun scheduleSettle() {
        settle?.cancel()
        if (fingerDown) return
        settle = scope.launch {
            delay(140)
            val max = maxPx.toFloat()
            if (max <= 0f || offset <= 0f || offset >= max) return@launch
            val f = offset / max
            val hide = if (lastDir > 0) f > 0.2f else f > 0.8f
            animateTo(if (hide) max else 0f)
        }
    }

    fun show() = animateTo(0f)
    fun hide() = animateTo(maxPx.toFloat())

    private fun animateTo(target: Float) {
        settle?.cancel()
        if (offset == target) { anim?.cancel(); return }
        anim?.cancel()
        anim = scope.launch {
            animate(offset, target, animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)) { v, _ -> offset = v }
        }
    }
}

/** GeckoView that tells the dynamic toolbar about every touch (to know when the finger lifts). */
@SuppressLint("ViewConstructor")
class DhaalGeckoView(context: Context) : GeckoView(context) {
    var onAnyTouch: ((MotionEvent) -> Unit)? = null
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        onAnyTouch?.invoke(ev)
        return super.dispatchTouchEvent(ev)
    }
}
