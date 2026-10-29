package app.dhaal.ui

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.ZoomOutMap
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import app.dhaal.browser.Tab
import app.dhaal.browser.WebMedia
import kotlinx.coroutines.delay

private val Speeds = listOf(0.5, 0.75, 1.0, 1.25, 1.5, 1.75, 2.0)

/**
 * Dhaal's controls over a fullscreen web video:
 *  - double-tap left / right third: back / forward 10 s, double-tap middle: play/pause
 *  - drag up/down on the left half: brightness; on the right half: volume
 *  - tap: show/hide the bar (seek, speed, save, PiP, lock, exit), lock: ignore touches
 *  - "Use page controls" hands touches back to the site until the next fullscreen.
 */
@Composable
fun VideoOverlay(tab: Tab, onPip: () -> Unit, onMessage: (String) -> Unit, onSave: () -> Unit = {}) {
    val media = tab.media ?: return
    val context = LocalContext.current
    val activity = context as? Activity
    val audio = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val hints = remember { context.getSharedPreferences("hints", Context.MODE_PRIVATE) }
    var passThrough by remember(tab.id) { mutableStateOf(false) }
    var visible by remember { mutableStateOf(true) }
    var locked by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf(!hints.getBoolean("videoGestures2", false)) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var position by remember { mutableDoubleStateOf(media.position()) }
    var scrubbing by remember { mutableStateOf<Float?>(null) }
    var brightness by remember { mutableFloatStateOf(activity?.window?.attributes?.screenBrightness?.takeIf { it >= 0 } ?: 0.5f) }

    // The time readout only ticks while the controls are on screen (not for the whole video).
    LaunchedEffect(media, visible) { position = media.position(); while (visible) { delay(500); position = media.position() } }
    LaunchedEffect(visible, media.playing, locked) { if (visible && media.playing && !locked) { delay(3500); visible = false } }
    LaunchedEffect(feedback) { if (feedback != null) { delay(700); feedback = null } }
    // Give the screen its normal brightness back after the video.
    DisposableEffect(Unit) {
        onDispose {
            tab.videoFill = false
            activity?.window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE } }
        }
    }
    if (passThrough) return

    Box(
        Modifier.fillMaxSize()
            .pointerInput(locked) {
                // Two fingers: spread to zoom the picture over the whole screen, pinch to fit it
                // back (owner, 26 Oct 2026). Seen first (Initial pass) and eaten, so a two-finger
                // touch never also skips, changes brightness or hides the controls.
                if (locked) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var start = 0f
                    var done = false
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        val down = ev.changes.filter { it.pressed }
                        if (down.isEmpty()) break
                        if (down.size < 2) { start = 0f; continue }
                        ev.changes.forEach { it.consume() }
                        val d = (down[0].position - down[1].position).getDistance()
                        if (start == 0f) { start = d; continue }
                        if (done || start < 1f) continue
                        val r = d / start
                        if (r > 1.15f || r < 0.87f) {
                            val fill = r > 1.15f
                            done = true
                            // Always sent: the page may have lost the zoom on its own, so a
                            // second spread must still reach it.
                            WebMedia.setFill(tab, fill)
                            feedback = if (fill) "Zoomed to fill" else "Fit to screen"
                        }
                    }
                }
            }
            .pointerInput(locked) {
                detectTapGestures(
                    onTap = { visible = !visible },
                    onDoubleTap = { o ->
                        if (locked) return@detectTapGestures
                        val third = size.width / 3
                        when {
                            o.x < third -> { media.seekBy(-10.0); feedback = "−10 s" }
                            o.x > 2 * third -> { media.seekBy(10.0); feedback = "+10 s" }
                            else -> if (media.playing) media.session.pause() else media.session.play()
                        }
                    },
                )
            }
            .pointerInput(locked) {
                if (locked) return@pointerInput
                var left = true
                var acc = 0f
                detectVerticalDragGestures(onDragStart = { o -> left = o.x < size.width / 2; acc = 0f }) { _, dy ->
                    val delta = -dy / size.height
                    if (left) {
                        brightness = (brightness + delta).coerceIn(0.02f, 1f)
                        activity?.window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = brightness } }
                        feedback = "☀ ${(brightness * 100).toInt()}%"
                    } else {
                        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                        // A full-height swipe ≈ 1.5× the whole volume range.
                        acc += delta * max * 1.5f
                        if (kotlin.math.abs(acc) >= 1f) {
                            val steps = acc.toInt()
                            acc -= steps
                            val next = (audio.getStreamVolume(AudioManager.STREAM_MUSIC) + steps).coerceIn(0, max)
                            audio.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0)
                            feedback = "🔊 ${next * 100 / max}%"
                        }
                    }
                }
            },
    ) {
        feedback?.let {
            Text(
                it, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.Center).clip(RoundedCornerShape(14.dp)).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 18.dp, vertical = 10.dp),
            )
        }

        if (locked) {
            AnimatedVisibility(visible, Modifier.align(Alignment.CenterStart).windowInsetsPadding(WindowInsets.safeDrawing).padding(24.dp), enter = fadeIn(), exit = fadeOut()) {
                IconButton(onClick = { locked = false; visible = true }, Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.5f))) {
                    Icon(Icons.Rounded.Lock, "Unlock controls", tint = Color.White)
                }
            }
            return@Box
        }

        // Save this video, or only its sound (owner, 29 Oct 2026). Top corner: the bottom row is
        // already full on an upright phone.
        AnimatedVisibility(visible, Modifier.align(Alignment.TopEnd).windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp), enter = fadeIn(), exit = fadeOut()) {
            IconButton(onClick = onSave, Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.5f))) {
                Icon(Icons.Rounded.Download, "Save video or audio", tint = Color.White)
            }
        }

        AnimatedVisibility(visible, Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) {
            Column(
                Modifier.fillMaxWidth().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f))))
                    // Clear of a navigation bar or the camera cut-out on any side (owner, 29 Oct 2026).
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                if (media.durationSec > 0) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(clock(scrubbing?.toDouble() ?: position), color = Color.White, style = androidx.compose.material3.MaterialTheme.typography.labelMedium)
                        Slider(
                            value = scrubbing ?: position.toFloat(),
                            onValueChange = { scrubbing = it },
                            onValueChangeFinished = { scrubbing?.let { media.session.seekTo(it.toDouble(), false); media.setPosition(it.toDouble(), media.durationSec, media.rate) }; scrubbing = null },
                            valueRange = 0f..media.durationSec.toFloat(),
                            modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color.White.copy(alpha = 0.3f)),
                        )
                        Text(clock(media.durationSec), color = Color.White, style = androidx.compose.material3.MaterialTheme.typography.labelMedium)
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { media.seekBy(-10.0) }) { Icon(Icons.Rounded.Replay10, "Back 10 seconds", tint = Color.White) }
                    IconButton(onClick = { if (media.playing) media.session.pause() else media.session.play() }) {
                        Icon(if (media.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (media.playing) "Pause" else "Play", tint = Color.White, modifier = Modifier.size(32.dp))
                    }
                    IconButton(onClick = { media.seekBy(10.0) }) { Icon(Icons.Rounded.Forward10, "Forward 10 seconds", tint = Color.White) }
                    TextButton(onClick = {
                        val next = Speeds[(Speeds.indexOf(tab.speed).coerceAtLeast(0) + 1) % Speeds.size]
                        if (WebMedia.setSpeed(tab, next)) feedback = "${fmtSpeed(next)}×" else onMessage("This page doesn't allow speed changes")
                    }) { Text("${fmtSpeed(tab.speed)}×", color = Color.White, fontWeight = FontWeight.Bold) }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = { passThrough = true }) { Icon(Icons.Rounded.TouchApp, "Use the page's own controls", tint = Color.White) }
                    IconButton(onClick = { locked = true }) { Icon(Icons.Rounded.LockOpen, "Lock controls", tint = Color.White) }
                    // Turn the video the other way (a portrait clip, or back from landscape).
                    val activity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
                    IconButton(onClick = {
                        activity?.let { a ->
                            a.requestedOrientation =
                                if (a.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE)
                                    android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                                else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                        }
                    }) { Icon(Icons.Rounded.ScreenRotation, "Rotate", tint = Color.White) }
                    IconButton(onClick = onPip) { Icon(Icons.Rounded.PictureInPictureAlt, "Picture in picture", tint = Color.White) }
                    IconButton(onClick = { tab.session.exitFullScreen() }) { Icon(Icons.Rounded.FullscreenExit, "Exit full screen", tint = Color.White) }
                }
            }
        }

        if (hint) {
            Column(
                Modifier.align(Alignment.Center).clip(RoundedCornerShape(20.dp)).background(Color.Black.copy(alpha = 0.8f)).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Video gestures", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                HintRow(Icons.Rounded.Replay10, "Double-tap left or right to skip 10 s")
                HintRow(Icons.Rounded.Brightness6, "Swipe up/down on the left for brightness")
                HintRow(Icons.Rounded.VolumeUp, "Swipe up/down on the right for volume")
                HintRow(Icons.Rounded.ZoomOutMap, "Spread two fingers to fill the screen, pinch to fit")
                HintRow(Icons.Rounded.TouchApp, "Tap ☝ to use the site's own buttons")
                TextButton(onClick = { hint = false; hints.edit { putBoolean("videoGestures2", true) } }) { Text("Got it") }
            }
        }
    }
}

@Composable
private fun HintRow(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, color = Color.White)
    }
}

private fun fmtSpeed(r: Double) = if (r % 1.0 == 0.0) r.toInt().toString() else r.toString()

private fun clock(sec: Double): String {
    val s = sec.toLong().coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
