package com.livingbuddy.launcher

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * Transparent layer above the icon grid. Draws the whole world on one Canvas (no touch handling),
 * and adds one small touch box per buddy, so everywhere else touches still reach the app icons.
 * The loop only runs while the Home Screen is visible (battery), at 30 fps (15 in battery-saver mode).
 */
@Composable
fun BuddyLayer(vm: LauncherViewModel, platforms: () -> Map<String, Rect>) {
    val world = vm.world
    val settings = vm.settings
    val density = LocalDensity.current
    world.basePx = with(density) { 110.dp.toPx() }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val active = vm.homeVisible && settings.enabled.value
    val minDt = if (settings.battery.value) 1f / 15f else 1f / 30f

    // keep the set of active buddies in sync with settings
    val ids = settings.activeIds()
    LaunchedEffect(ids.joinToString(","), settings.battery.value, settings.maxActive.value) {
        world.syncActive(ids)
    }

    LaunchedEffect(active, size, minDt) {
        if (!active || size == IntSize.Zero) return@LaunchedEffect
        world.w = size.width.toFloat()
        world.h = size.height.toFloat()
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                if (last == 0L) { last = now; return@withFrameNanos }
                val dt = (now - last) / 1_000_000_000f
                if (dt >= minDt) {
                    world.plats = platforms()
                    world.update(dt.coerceAtMost(0.1f))
                    last = now
                }
            }
        }
    }

    Box(Modifier.fillMaxSize().onSizeChanged { size = it }) {
        Canvas(Modifier.fillMaxSize()) {
            val unused = world.tick   // reading it makes the canvas redraw every frame
            if (unused >= 0L) drawWorld(world)
        }
        if (active) {
            for (sim in world.sims) key(sim.profile.id) { BuddyTouch(sim, vm) }
        }
    }
}

@Composable
private fun BuddyTouch(sim: BuddySim, vm: LauncherViewModel) {
    val world = vm.world
    Box(
        Modifier
            .layout { m, c ->
                val tk = world.tick
                val sz = sim.sizePx(world.basePx)
                val bw = (sz * 0.8f).roundToInt().coerceAtLeast(1)
                val bh = sz.roundToInt().coerceAtLeast(1)
                val pl = m.measure(Constraints.fixed(bw, bh))
                layout(c.maxWidth, c.maxHeight) {
                    if (tk >= 0L) pl.place((sim.x - bw / 2f).roundToInt(), (sim.y - bh).roundToInt())
                }
            }
            // tap / double tap: different reactions for head, hands, body, feet
            .pointerInput(sim) {
                detectTapGestures(
                    onTap = { o -> world.onTap(sim, o.x / size.width, o.y / size.height) },
                    onDoubleTap = { world.onDouble(sim) },
                )
            }
            // drag to move; on drop he lands on the platform below and may interact with a neighbour
            .pointerInput(sim) {
                detectDragGestures(
                    onDragStart = { sim.dragging = true; world.userTouched(sim) },
                    onDragEnd = { sim.dragging = false; world.dropped(sim) },
                    onDragCancel = { sim.dragging = false; world.dropped(sim) },
                ) { change, drag ->
                    change.consume()
                    sim.x = (sim.x + drag.x).coerceIn(0f, world.w)
                    sim.y = (sim.y + drag.y).coerceIn(sim.sizePx(world.basePx), world.h)
                }
            }
            // hold 3 seconds without moving -> action menu
            .pointerInput(sim) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var finished = false
                    withTimeoutOrNull(3000L) { waitForUpOrCancellation(); finished = true }
                    if (!finished) {
                        vm.menuTarget = sim.profile.id
                        waitForUpOrCancellation()
                    }
                }
            }
    )
}
