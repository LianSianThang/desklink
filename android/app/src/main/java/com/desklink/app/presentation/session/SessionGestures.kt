package com.desklink.app.presentation.session

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

/**
 * Touch input grammar:
 *  - tap = click, hold 480 ms = left-button drag/hold
 *  - two-finger tap = right click
 *  - two-finger drag = wheel scroll, pinch = local zoom
 *  - single drag while zoomed pans the view instead of moving the cursor
 */
internal fun Modifier.sessionGestures(
    enabled: Boolean,
    frameWidth: Int,
    frameHeight: Int,
    viewport: IntSize,
    zoomProvider: () -> Float,
    panProvider: () -> Offset,
    onTap: (Float, Float) -> Unit,
    onRightClick: (Float, Float) -> Unit,
    onMove: (Float, Float) -> Unit,
    onHoldStart: (Float, Float) -> Unit,
    onHoldEnd: (Float, Float) -> Unit,
    onScroll: (Float, Float, Int, Boolean) -> Unit,
    onZoom: (Float, Offset) -> Unit,
    onPan: (Offset) -> Unit,
    onLongPressFeedback: () -> Unit,
    onInteraction: () -> Unit
): Modifier = pointerInput(enabled, frameWidth, frameHeight, viewport) {
    if (!enabled) return@pointerInput

    val density = this.density
    val tapSlop = 10.dp.toPx()
    val twoSlop = 10.dp.toPx()
    val pinchSlop = 14.dp.toPx()
    val scrollStep = 42.dp.toPx()
    val longPressMs = 480L
    val tapMaxMs = 350L
    val moveIntervalMs = 16L

    class Single(
        val id: PointerId,
        val start: Offset,
        var last: Offset,
        val startedAt: Long
    ) {
        var moved = false
        var held = false
        var lastScreen = start
    }

    class Two(
        val startDist: Float,
        val startCenter: Offset,
        val startedAt: Long
    ) {
        var lastDist = startDist
        var lastCenter = startCenter
        var mode: String? = null
        var moved = false
        var accX = 0f
        var accY = 0f
    }

    val gestureScope = CoroutineScope(currentCoroutineContext())
    val pointers = LinkedHashMap<PointerId, Offset>()
    var single: Single? = null
    var two: Two? = null
    var longPressJob: Job? = null
    var lastMoveAt = 0L

    fun normalized(position: Offset): Pair<Float, Float>? {
        if (frameWidth <= 0 || frameHeight <= 0) return null
        if (viewport.width <= 0 || viewport.height <= 0) return null
        val zoom = zoomProvider().coerceAtLeast(1f)
        val fit = min(
            viewport.width.toFloat() / frameWidth.toFloat(),
            viewport.height.toFloat() / frameHeight.toFloat()
        )
        val drawWidth = frameWidth * fit * zoom
        val drawHeight = frameHeight * fit * zoom
        if (drawWidth <= 1f || drawHeight <= 1f) return null
        val pan = panProvider()
        val centerX = viewport.width / 2f + pan.x
        val centerY = viewport.height / 2f + pan.y
        val x = ((position.x - centerX) / drawWidth + 0.5f).coerceIn(0f, 1f)
        val y = ((position.y - centerY) / drawHeight + 0.5f).coerceIn(0f, 1f)
        return x to y
    }

    fun cancelLongPress() {
        longPressJob?.cancel()
        longPressJob = null
    }

    fun releaseSingleIfHeld() {
        val current = single ?: return
        cancelLongPress()
        if (current.held) {
            normalized(current.last)?.let { (x, y) -> onHoldEnd(x, y) }
        }
        single = null
    }

    fun startSingle(id: PointerId, position: Offset) {
        cancelLongPress()
        val state = Single(id, position, position, System.currentTimeMillis())
        single = state
        onInteraction()
        longPressJob = gestureScope.launch {
            delay(longPressMs)
            val active = single
            if (active == null || active.id != id || active.moved || pointers.size != 1) return@launch
            active.held = true
            onLongPressFeedback()
            normalized(active.last)?.let { (x, y) ->
                lastMoveAt = System.currentTimeMillis()
                onMove(x, y)
                onHoldStart(x, y)
            }
        }
    }

    fun startTwo() {
        cancelLongPress()
        releaseSingleIfHeld()
        val points = pointers.values.take(2)
        if (points.size < 2) return
        two = Two(
            startDist = hypot(points[1].x - points[0].x, points[1].y - points[0].y).coerceAtLeast(1f),
            startCenter = Offset((points[0].x + points[1].x) / 2f, (points[0].y + points[1].y) / 2f),
            startedAt = System.currentTimeMillis()
        )
    }

    fun flushScroll(center: Offset, state: Two) {
        val point = normalized(center) ?: return
        val stepsY = (state.accY / scrollStep).toInt()
        if (stepsY != 0) {
            state.accY -= stepsY * scrollStep
            onScroll(point.first, point.second, stepsY.coerceIn(-10, 10), false)
        }
        val stepsX = (state.accX / scrollStep).toInt()
        if (stepsX != 0) {
            state.accX -= stepsX * scrollStep
            onScroll(point.first, point.second, (-stepsX).coerceIn(-10, 10), true)
        }
    }

    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Main)
            val now = System.currentTimeMillis()

            for (change in event.changes) {
                if (change.pressed && !change.previousPressed) {
                    pointers[change.id] = change.position
                    when (pointers.size) {
                        1 -> startSingle(change.id, change.position)
                        2 -> startTwo()
                        else -> {
                            releaseSingleIfHeld()
                            two = null
                        }
                    }
                }
            }

            if (two != null && pointers.size >= 2) {
                for (change in event.changes) {
                    if (change.pressed) pointers[change.id] = change.position
                }
                val state = two
                if (state != null && pointers.size >= 2) {
                    val points = pointers.values.take(2)
                    val center = Offset(
                        (points[0].x + points[1].x) / 2f,
                        (points[0].y + points[1].y) / 2f
                    )
                    val spread = hypot(
                        points[1].x - points[0].x,
                        points[1].y - points[0].y
                    ).coerceAtLeast(1f)

                    if (state.mode == null) {
                        if (abs(spread - state.startDist) > pinchSlop) {
                            state.mode = "pinch"
                        } else if (hypot(center.x - state.startCenter.x, center.y - state.startCenter.y) > twoSlop) {
                            state.mode = "scroll"
                            state.moved = true
                        }
                    }

                    when (state.mode) {
                        "pinch" -> {
                            val factor = spread / state.lastDist
                            if (factor.isFinite() && factor > 0f) {
                                onZoom(factor, center)
                            }
                            state.moved = true
                        }

                        "scroll" -> {
                            state.accX += center.x - state.lastCenter.x
                            state.accY += center.y - state.lastCenter.y
                            state.moved = true
                            flushScroll(center, state)
                        }
                    }
                    state.lastCenter = center
                    state.lastDist = spread
                }
            } else {
                val state = single
                if (state != null) {
                    val change = event.changes.firstOrNull { it.id == state.id }
                    if (change != null && change.pressed) {
                        if (change.position != change.previousPosition) {
                            val travel = hypot(
                                change.position.x - state.start.x,
                                change.position.y - state.start.y
                            )
                            if (travel > tapSlop && !state.moved) {
                                state.moved = true
                                cancelLongPress()
                            }
                            state.last = change.position

                            val panDelta = change.position - state.lastScreen
                            state.lastScreen = change.position

                            if (zoomProvider() > 1.005f && !state.held) {
                                onPan(panDelta)
                            } else if (now - lastMoveAt >= moveIntervalMs) {
                                lastMoveAt = now
                                normalized(change.position)?.let { (x, y) -> onMove(x, y) }
                            }
                            pointers[change.id] = change.position
                        }
                    }
                }
            }

            for (change in event.changes) {
                if (!change.pressed && change.previousPressed) {
                    pointers.remove(change.id)
                    val twoState = two
                    if (twoState != null) {
                        if (pointers.isEmpty()) {
                            if (!twoState.moved && now - twoState.startedAt <= tapMaxMs) {
                                normalized(twoState.startCenter)?.let { (x, y) -> onRightClick(x, y) }
                            }
                            two = null
                        }
                    } else {
                        val state = single
                        if (state != null && state.id == change.id) {
                            cancelLongPress()
                            if (state.held) {
                                normalized(change.position)?.let { (x, y) -> onHoldEnd(x, y) }
                            } else if (!state.moved && now - state.startedAt <= tapMaxMs) {
                                normalized(change.position)?.let { (x, y) -> onTap(x, y) }
                            }
                            single = null
                        }
                    }
                }
            }

            for (change in event.changes) {
                if (change.position != change.previousPosition) change.consume()
            }
        }
    }
}
