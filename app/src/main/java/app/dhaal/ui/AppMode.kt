package app.dhaal.ui

import android.view.MotionEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * "Use as app": the site gets the whole screen (system bars hidden, swipe to peek at them) and
 * Dhaal's controls only come when asked for — Back, a swipe up from the bottom edge, or a tap
 * near it — then fade after a few seconds without a touch.
 */
@Stable
class AppModeChrome(private val density: Float) {
    var visible by mutableStateOf(false)
        private set
    /** Bumped on every touch while the controls are up; restarts the fade-out timer. */
    var pokes by mutableIntStateOf(0)
        private set
    /** First reveal after entering app mode also explains how to get the controls back. */
    var hint by mutableStateOf(false)
        private set

    private var downY = -1f
    private var viewH = 0

    fun reveal(withHint: Boolean = false) { visible = true; hint = withHint; pokes++ }
    fun poke() { if (visible) pokes++ }
    fun dismiss() { visible = false; hint = false }

    /** Watches touches on the page (they still reach the site): bottom-edge tap or swipe up. */
    fun onTouch(ev: MotionEvent, height: Int) {
        viewH = height
        val edge = 40 * density
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downY = if (ev.y > viewH - edge) ev.y else -1f; poke() }
            MotionEvent.ACTION_MOVE -> if (downY >= 0 && downY - ev.y > 24 * density) { downY = -1f; reveal() }
            MotionEvent.ACTION_UP -> { if (downY >= 0) reveal(); downY = -1f }
            MotionEvent.ACTION_CANCEL -> downY = -1f
        }
    }
}

/** The floating pill: Back · Rotate · Exit full screen · Menu (48 dp targets). */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun BoxScope.AppModePill(state: AppModeChrome, canGoBack: Boolean, onBack: () -> Unit, onExit: () -> Unit, onMenu: () -> Unit, onRotate: () -> Unit = {}) {
    LaunchedEffect(state.visible, state.pokes) {
        if (state.visible) { delay(if (state.hint) 4500 else 3000); state.dismiss() }
    }
    val haptic = LocalHapticFeedback.current
    AnimatedVisibility(
        state.visible,
        modifier = Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility.only(WindowInsetsSides.Bottom)).padding(bottom = 12.dp),
        enter = fadeIn() + slideInVertically(spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow)) { it / 2 } + scaleIn(initialScale = 0.9f),
        exit = fadeOut() + slideOutVertically { it / 3 } + scaleOut(targetScale = 0.95f),
    ) {
        Column(
            Modifier.pointerInput(Unit) {
                // Any touch on the controls keeps them up.
                awaitPointerEventScope { while (true) { awaitPointerEvent(PointerEventPass.Initial); state.poke() } }
            },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (state.hint) {
                Text(
                    "Press Back or tap the bottom edge for controls",
                    style = MaterialTheme.typography.labelMedium, color = Color.White,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(Color(0xFF101319)).padding(horizontal = 12.dp, vertical = 6.dp),
                )
                Spacer(Modifier.height(8.dp))
            }
            Row(
                Modifier.clip(RoundedCornerShape(50)).background(Color(0xFF151821))
                    .border(1.dp, Nova.Accent.copy(alpha = 0.45f), RoundedCornerShape(50))
                    .padding(4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                PillIcon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", enabled = canGoBack) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onBack() }
                // Landscape for a TV or a screen share (eShare, Miracast): the whole page turns.
                PillIcon(Icons.Rounded.ScreenRotation, "Rotate") { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onRotate() }
                Row(
                    Modifier.height(48.dp).clip(RoundedCornerShape(50)).background(Nova.Accent.copy(alpha = 0.22f))
                        .clickable { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onExit() }
                        .padding(horizontal = 16.dp)
                        .semantics { contentDescription = "Exit full screen" },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.CloseFullscreen, null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Exit", style = MaterialTheme.typography.labelLarge, color = Color.White)
                }
                PillIcon(Icons.Rounded.MoreVert, "Menu") { onMenu() }
            }
        }
    }
}

@Composable
private fun PillIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).clickable(enabled = enabled, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = if (enabled) Color.White else Color.White.copy(alpha = 0.35f)) }
}
