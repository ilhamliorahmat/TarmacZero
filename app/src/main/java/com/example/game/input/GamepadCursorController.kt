package com.example.game.input

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import com.example.game.model.InputMode
import com.example.game.model.RacePhase
import com.example.game.model.ScreenRoute
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt

data class CursorUiState(
    val visible: Boolean = false,
    val x: Float = 0f,
    val y: Float = 0f,
    val pressed: Boolean = false
)

object CursorMath {
    fun shouldShowCursor(
        screen: ScreenRoute,
        racePhase: RacePhase,
        inputMode: InputMode
    ): Boolean {
        if (inputMode != InputMode.GAMEPAD) return false
        return screen != ScreenRoute.RACING ||
            racePhase == RacePhase.PAUSED ||
            racePhase == RacePhase.FINISHED
    }

    fun computeVelocityPxPerSec(
        inputX: Float,
        inputY: Float,
        maxSpeedPxPerSec: Float
    ): Pair<Float, Float> {
        val mag = sqrt(inputX * inputX + inputY * inputY)
        if (mag < 0.01f) return 0f to 0f

        val clampedMag = mag.coerceAtMost(1f)
        val nx = inputX / mag
        val ny = inputY / mag
        // Non-linear response keeps fine targeting steady while allowing fast full-tilt travel
        val curvedMag = clampedMag.pow(1.45f)
        val speed = curvedMag * maxSpeedPxPerSec
        return (nx * speed) to (ny * speed)
    }

    fun clampToBounds(
        x: Float,
        y: Float,
        widthPx: Float,
        heightPx: Float,
        marginPx: Float = 6f
    ): Pair<Float, Float> {
        if (widthPx <= marginPx * 2f || heightPx <= marginPx * 2f) {
            return x.coerceAtLeast(0f) to y.coerceAtLeast(0f)
        }
        return x.coerceIn(marginPx, widthPx - marginPx) to y.coerceIn(marginPx, heightPx - marginPx)
    }
}

class GamepadCursorController(
    private val dispatchSyntheticTouch: (MotionEvent) -> Unit
) {
    private val _state = MutableStateFlow(CursorUiState())
    val state: StateFlow<CursorUiState> = _state.asStateFlow()

    private var viewportWidthPx = 0f
    private var viewportHeightPx = 0f
    private var density = 1f
    private var initializedPos = false

    private var cursorX = 0f
    private var cursorY = 0f
    private var clickDown = false
    private var clickDownTimeMs = 0L

    private var scrollDown = false
    private var scrollDownTimeMs = 0L
    private var scrollTouchX = 0f
    private var scrollTouchY = 0f

    fun updateViewport(widthPx: Float, heightPx: Float, density: Float) {
        if (widthPx <= 0f || heightPx <= 0f) return
        this.viewportWidthPx = widthPx
        this.viewportHeightPx = heightPx
        this.density = density.coerceAtLeast(1f)
        if (!initializedPos) {
            cursorX = widthPx * 0.5f
            cursorY = heightPx * 0.5f
            initializedPos = true
            _state.value = _state.value.copy(x = cursorX, y = cursorY)
        } else {
            val (cx, cy) = CursorMath.clampToBounds(cursorX, cursorY, widthPx, heightPx)
            cursorX = cx
            cursorY = cy
            _state.value = _state.value.copy(x = cursorX, y = cursorY)
        }
    }

    fun step(dtSec: Float, input: GamepadCursorInput, cursorAllowed: Boolean) {
        if (!cursorAllowed || viewportWidthPx <= 0f || viewportHeightPx <= 0f) {
            cancelActiveGestures()
            if (_state.value.visible || _state.value.pressed) {
                _state.value = _state.value.copy(visible = false, pressed = false)
            }
            return
        }

        val dt = dtSec.coerceIn(0.001f, 0.05f)
        val maxSpeed = 760f * density
        val (vx, vy) = CursorMath.computeVelocityPxPerSec(input.moveX, input.moveY, maxSpeed)
        val moved = abs(vx) > 0.1f || abs(vy) > 0.1f
        if (moved) {
            val (nx, ny) = CursorMath.clampToBounds(
                cursorX + vx * dt,
                cursorY + vy * dt,
                viewportWidthPx,
                viewportHeightPx
            )
            cursorX = nx
            cursorY = ny
        }

        // Primary A/Cross tap and drag gesture
        val wantClick = input.clickHeld
        if (wantClick && !clickDown) {
            endScrollGesture()
            clickDown = true
            clickDownTimeMs = SystemClock.uptimeMillis()
            emitTouch(MotionEvent.ACTION_DOWN, clickDownTimeMs, clickDownTimeMs, cursorX, cursorY)
        } else if (wantClick && clickDown && moved) {
            val now = SystemClock.uptimeMillis()
            emitTouch(MotionEvent.ACTION_MOVE, clickDownTimeMs, now, cursorX, cursorY)
        } else if (!wantClick && clickDown) {
            val now = SystemClock.uptimeMillis()
            emitTouch(MotionEvent.ACTION_UP, clickDownTimeMs, now, cursorX, cursorY)
            clickDown = false
        }

        // Right-stick smooth scrolling / drag (only when primary click is not active)
        val scrollActive = !clickDown && (abs(input.scrollX) > 0.12f || abs(input.scrollY) > 0.12f)
        if (scrollActive) {
            val scrollSpeed = 620f * density
            val now = SystemClock.uptimeMillis()
            if (!scrollDown) {
                scrollDown = true
                scrollDownTimeMs = now
                scrollTouchX = cursorX.coerceIn(viewportWidthPx * 0.12f, viewportWidthPx * 0.88f)
                scrollTouchY = cursorY.coerceIn(viewportHeightPx * 0.18f, viewportHeightPx * 0.82f)
                emitTouch(MotionEvent.ACTION_DOWN, scrollDownTimeMs, now, scrollTouchX, scrollTouchY)
            }
            // Opposite direction emulates natural finger drag on touch lists & 3D turntable
            scrollTouchX -= input.scrollX * scrollSpeed * dt
            scrollTouchY -= input.scrollY * scrollSpeed * dt
            val pad = 16f * density
            if (scrollTouchX < pad || scrollTouchX > viewportWidthPx - pad ||
                scrollTouchY < pad || scrollTouchY > viewportHeightPx - pad
            ) {
                // Re-anchor smoothly at bounds so continuous scrolling never stalls
                emitTouch(MotionEvent.ACTION_UP, scrollDownTimeMs, now, scrollTouchX.coerceIn(pad, viewportWidthPx - pad), scrollTouchY.coerceIn(pad, viewportHeightPx - pad))
                scrollDownTimeMs = now
                scrollTouchX = cursorX.coerceIn(viewportWidthPx * 0.15f, viewportWidthPx * 0.85f)
                scrollTouchY = cursorY.coerceIn(viewportHeightPx * 0.22f, viewportHeightPx * 0.78f)
                emitTouch(MotionEvent.ACTION_DOWN, scrollDownTimeMs, now, scrollTouchX, scrollTouchY)
            } else {
                emitTouch(MotionEvent.ACTION_MOVE, scrollDownTimeMs, now, scrollTouchX, scrollTouchY)
            }
        } else if (scrollDown) {
            endScrollGesture()
        }

        val current = _state.value
        if (!current.visible || current.x != cursorX || current.y != cursorY || current.pressed != clickDown) {
            _state.value = CursorUiState(
                visible = true,
                x = cursorX,
                y = cursorY,
                pressed = clickDown
            )
        }
    }

    fun cancelActiveGestures() {
        val now = SystemClock.uptimeMillis()
        if (clickDown) {
            emitTouch(MotionEvent.ACTION_CANCEL, clickDownTimeMs, now, cursorX, cursorY)
            clickDown = false
        }
        if (scrollDown) {
            emitTouch(MotionEvent.ACTION_CANCEL, scrollDownTimeMs, now, scrollTouchX, scrollTouchY)
            scrollDown = false
        }
    }

    private fun endScrollGesture() {
        if (!scrollDown) return
        val now = SystemClock.uptimeMillis()
        emitTouch(MotionEvent.ACTION_UP, scrollDownTimeMs, now, scrollTouchX, scrollTouchY)
        scrollDown = false
    }

    private fun emitTouch(
        action: Int,
        downTime: Long,
        eventTime: Long,
        x: Float,
        y: Float
    ) {
        val ev = MotionEvent.obtain(downTime, eventTime, action, x, y, 0)
        ev.source = InputDevice.SOURCE_TOUCHSCREEN
        try {
            dispatchSyntheticTouch(ev)
        } finally {
            ev.recycle()
        }
    }
}
