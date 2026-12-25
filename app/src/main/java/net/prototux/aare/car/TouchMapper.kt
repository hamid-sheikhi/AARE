package net.prototux.aare.car

import aap_protobuf.service.inputsource.message.PointerActionOuterClass.PointerAction
import aap_protobuf.service.inputsource.message.TouchEventOuterClass.TouchEvent
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import net.prototux.aare.car.calibration.TouchCalibration
import kotlin.math.abs

/**
 * Turns the head unit's touch reports into Android [MotionEvent]s in projection coordinates.
 *
 * Patched for TF790 (ZJ zlink5) / aftermarket panels:
 *  - [mapVisibleArea]: forces source extent to layout.visibleWidth x layout.visibleHeight when a
 *    head unit declares the full frame (e.g. 1280x720) but actually emits touch coordinates in
 *    the letterboxed visible area (e.g. 1280x480), avoiding vertical squash (+120px margin).
 *  - [preferDeclaredPanel]: forces scaling by declared touchWidth x touchHeight when a head unit
 *    reports raw panel pixels that happen to share an aspect ratio with the car's visible area.
 *  - observe() latches to maxOf(natW, visW) / maxOf(natH, visH) instead of crushing coordinates
 *    to a lower-resolution stream's visible size.
 *  - [onDiagnostic]: optional callback (null in JVM unit tests) logging mapping setup and the
 *    first 8 touch samples so offset mismatches can be read directly from DiagLog.
 */
class TouchMapper(
    touchWidth: Int,
    touchHeight: Int,
    private val layout: ProjectionLayout,
    nativeWidth: Int = layout.visibleWidth,
    nativeHeight: Int = layout.visibleHeight,
    private val calibration: TouchCalibration? = null,
    private val preferDeclaredPanel: Boolean = false,
    private val mapVisibleArea: Boolean = false,
    private val onDiagnostic: ((String) -> Unit)? = null,
) {
    private val visW = layout.visibleWidth.coerceAtLeast(1)
    private val visH = layout.visibleHeight.coerceAtLeast(1)
    private val natW = nativeWidth.coerceAtLeast(visW)
    private val natH = nativeHeight.coerceAtLeast(visH)
    private val declX = touchWidth
    private val declY = touchHeight

    /** The declared panel is larger than, but the same shape as, the car's visible area: visible-area pixels. */
    private val visiblePixels = !preferDeclaredPanel &&
        touchWidth > natW && touchHeight > natH &&
        aspectClose(touchWidth, touchHeight, natW, natH)

    // The source extent each axis's coordinates are expressed in; may latch upward on out-of-range input.
    private var srcX = when {
        mapVisibleArea -> visW
        visiblePixels -> natW
        touchWidth > 0 -> touchWidth
        else -> visW
    }
    private var srcY = when {
        mapVisibleArea -> visH
        visiblePixels -> natH
        touchHeight > 0 -> touchHeight
        else -> visH
    }

    private var downTime = 0L
    private val gesture = TouchGesture()
    private var diagSamples = 0

    /** The farthest raw position to believe, per axis: well past every size the head unit may count in. */
    private val maxX = 2 * maxOf(declX, natW)
    private val maxY = 2 * maxOf(declY, natH)

    /** The source resolution each axis is mapped from: the declared panel, or the visible area. */
    val panelWidth get() = srcX
    val panelHeight get() = srcY

    init {
        onDiagnostic?.invoke(
            "touch map: decl=${declX}x${declY}, nat=${natW}x${natH}, vis=${visW}x${visH}, " +
                "frame=${layout.width}x${layout.height}, margin=(${layout.marginLeft},${layout.marginTop},${layout.marginRight},${layout.marginBottom}), " +
                "visiblePixels=$visiblePixels, preferDeclared=$preferDeclaredPanel, mapVisibleArea=$mapVisibleArea, " +
                "src=${srcX}x${srcY}, calibrated=${calibration != null}"
        )
    }

    /** A coordinate past the declared panel means the panel is too small: fall back to the largest visible width/height. */
    internal fun observe(x: Int, y: Int) {
        if (mapVisibleArea) return
        if (declX > 0 && srcX == declX && x > declX) {
            srcX = maxOf(natW, visW)
            onDiagnostic?.invoke("touch latch: raw x=$x > declX=$declX -> srcX=$srcX (visW=$visW, natW=$natW)")
        }
        if (declY > 0 && srcY == declY && y > declY) {
            srcY = maxOf(natH, visH)
            onDiagnostic?.invoke("touch latch: raw y=$y > declY=$declY -> srcY=$srcY (visH=$visH, natH=$natH)")
        }
    }

    internal fun mapX(x: Int): Float = clampX(x * (visW.toFloat() / srcX) + layout.marginLeft)

    internal fun mapY(y: Int): Float = clampY(y * (visH.toFloat() / srcY) + layout.marginTop)

    private fun clampX(x: Float) = x.coerceIn(layout.marginLeft.toFloat(), (layout.marginLeft + visW).toFloat())
    private fun clampY(y: Float) = y.coerceIn(layout.marginTop.toFloat(), (layout.marginTop + visH).toFloat())

    fun map(e: TouchEvent): MotionEvent? {
        val n = e.pointerDataCount
        if (n == 0) return null
        val action = gesture.action(e)
        // A calibrated head unit's raw values can be in any unit: taken as they are.
        val positions = List(n) { i ->
            val p = e.getPointerData(i)
            if (calibration != null) p.x to p.y else gesture.position(p.pointerId, p.x, p.y, maxX, maxY)
        }
        gesture.done(e, action, positions)
        if (calibration == null) for ((x, y) in positions) if (believable(x, y)) observe(x, y)
        val now = SystemClock.uptimeMillis()
        val index = e.actionIndex.coerceIn(0, n - 1)
        val motion = when (action) {
            PointerAction.ACTION_DOWN -> { downTime = now; MotionEvent.ACTION_DOWN }
            PointerAction.ACTION_UP -> MotionEvent.ACTION_UP
            PointerAction.ACTION_MOVED -> MotionEvent.ACTION_MOVE
            PointerAction.ACTION_POINTER_DOWN -> MotionEvent.ACTION_POINTER_DOWN or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
            PointerAction.ACTION_POINTER_UP -> MotionEvent.ACTION_POINTER_UP or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
            else -> return null
        }
        if (downTime == 0L) downTime = now
        val props = Array(n) { i ->
            MotionEvent.PointerProperties().apply {
                id = e.getPointerData(i).pointerId
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
        }
        val coords = Array(n) { i ->
            val p = e.getPointerData(i)
            MotionEvent.PointerCoords().apply {
                if (calibration != null) {
                    // Raw values are uint32 on the wire.
                    val rx = (p.x.toLong() and 0xffffffffL).toDouble()
                    val ry = (p.y.toLong() and 0xffffffffL).toDouble()
                    x = clampX((calibration.x(rx, ry) * layout.width).toFloat())
                    y = clampY((calibration.y(rx, ry) * layout.height).toFloat())
                } else {
                    x = mapX(positions[i].first)
                    y = mapY(positions[i].second)
                }
                pressure = 1f
                size = 1f
            }
        }
        if (onDiagnostic != null && diagSamples < 8 && (action == PointerAction.ACTION_DOWN || action == PointerAction.ACTION_UP)) {
            diagSamples++
            val p0 = positions[0]
            val c0 = coords[0]
            onDiagnostic.invoke(
                "touch #${diagSamples} ${action.name}: raw=(${p0.first},${p0.second}) -> mapped=(${c0.x.toInt()},${c0.y.toInt()}) src=${srcX}x${srcY}"
            )
        }
        return MotionEvent.obtain(downTime, now, motion, n, props, coords, 0, 0, 1f, 1f, 0, 0,
            InputDevice.SOURCE_TOUCHSCREEN, 0)
    }

    private fun believable(x: Int, y: Int) = TouchGesture.plausible(x, maxX) && TouchGesture.plausible(y, maxY)

    private companion object {
        /** The two rectangles share an aspect ratio within ~1%. */
        fun aspectClose(aw: Int, ah: Int, bw: Int, bh: Int): Boolean {
            val a = aw.toFloat() / ah
            val b = bw.toFloat() / bh
            return abs(a - b) <= 0.01f * b
        }
    }
}
