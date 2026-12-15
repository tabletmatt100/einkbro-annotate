package info.plateaukao.einkbro.view.annotation

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.Rect
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import com.onyx.android.sdk.pen.RawInputCallback
import com.onyx.android.sdk.pen.TouchHelper
import com.onyx.android.sdk.data.note.TouchPoint
import com.onyx.android.sdk.pen.data.TouchPointList
import info.plateaukao.einkbro.annotation.AnnotationTool
import info.plateaukao.einkbro.annotation.StrokePoint

class AnnotationOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : SurfaceView(context, attrs, defStyleAttr) {

    var currentTool: AnnotationTool = AnnotationTool.PEN
        set(value) {
            field = value
            applyBooxPenStyle()
        }

    var strokeWidthPx: Float = 4f
        set(value) {
            field = value
            applyBooxPenStyle()
        }

    var strokeColorHex: String = "#000000"

    var deferBufferReset: Boolean = false

    var onRawStrokeFinished: ((
        rawPoints: List<StrokePoint>,
        tool: AnnotationTool,
        colorHex: String,
        widthPx: Float,
    ) -> Unit)? = null

    var onRawEraseFinished: ((rawPoints: List<StrokePoint>) -> Unit)? = null

    var onStylusHoverClick: ((rawX: Float, rawY: Float) -> Unit)? = null

    var onRawStrokeStarted: (() -> Unit)? = null

    private var touchHelper: TouchHelper? = null
    private var isSessionActive: Boolean = false
    private var isRawDrawingPaused: Boolean = false
    private var isSurfaceReady: Boolean = false
    @Volatile
    private var isRawStrokeActive: Boolean = false
    private var lastSideButtonDownTs: Long = 0L
    private var wasHoverSideBtnDown: Boolean = false
    private var hoverSideBtnDownTs: Long = 0L
    private var hoverSideBtnTouchedScreen: Boolean = false

    private val excludeWindowRects = mutableListOf<Rect>()

    // Live dashed trail while erasing with stylus side button / eraser.
    private val eraseTrailLock = Any()
    private val eraseTrailPath = Path()
    private var hasEraseTrailStart: Boolean = false
    private var lastEraseTrailX: Float = 0f
    private var lastEraseTrailY: Float = 0f
    private var lastEraseTrailDrawTs: Long = 0L
    private val eraseTrailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.rgb(68, 68, 68)
        strokeWidth = 2.0f * density
        pathEffect = DashPathEffect(floatArrayOf(5f * density, 6f * density), 0f)
    }

    // Non-Boox live preview drawing state.
    private val previewPath = Path()
    private val previewPoints = mutableListOf<StrokePoint>()
    private var isFallbackErasing: Boolean = false
    private val previewPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val resumeAfterScrollRunnable = Runnable {
        if (isSessionActive && isRawDrawingPaused) {
            resumeRawDrawing()
        }
    }

    private val idleBufferFlushRunnable = Runnable {
        if (isSessionActive && !isRawDrawingPaused && !isRawStrokeActive) {
            resetBooxRenderBuffer()
        }
    }

    private val surfaceCallback = object : SurfaceHolder.Callback {
        override fun surfaceCreated(holder: SurfaceHolder) {
            isSurfaceReady = true
            clearSurfaceCanvas()
            if (isSessionActive && BooxCompat.isBooxDevice) {
                openBooxRawDrawing()
            }
        }

        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            if (isSessionActive && BooxCompat.isBooxDevice) {
                updateBooxLimitRect()
            }
        }

        override fun surfaceDestroyed(holder: SurfaceHolder) {
            isSurfaceReady = false
            closeBooxRawDrawing()
        }
    }

    private val rawInputCallback = object : RawInputCallback() {
        override fun onBeginRawDrawing(b: Boolean, touchPoint: TouchPoint?) {
            isRawStrokeActive = true
            removeCallbacks(idleBufferFlushRunnable)
            clearEraseTrail()
            post { onRawStrokeStarted?.invoke() }
        }

        override fun onEndRawDrawing(b: Boolean, touchPoint: TouchPoint?) {
            isRawStrokeActive = false
        }

        override fun onRawDrawingTouchPointMoveReceived(touchPoint: TouchPoint?) = Unit

        override fun onRawDrawingTouchPointListReceived(touchPointList: TouchPointList?) {
            isRawStrokeActive = false
            val rawPoints = touchPointList?.points?.map { pt ->
                StrokePoint(pt.x, pt.y, pt.pressure)
            }.orEmpty()
            if (rawPoints.isEmpty()) return

            post {
                if (!isSessionActive) return@post
                val tool = currentTool
                val isSideButtonErase =
                    (SystemClock.uptimeMillis() - lastSideButtonDownTs) < SIDE_BUTTON_ERASE_WINDOW_MS
                if (tool == AnnotationTool.ERASER || isSideButtonErase) {
                    onRawEraseFinished?.invoke(rawPoints)
                    if (!deferBufferReset) {
                        resetBooxRenderBuffer()
                    }
                } else {
                    onRawStrokeFinished?.invoke(rawPoints, tool, strokeColorHex, strokeWidthPx)
                    if (!deferBufferReset) {
                        scheduleIdleBufferFlush()
                    }
                }
            }
        }

        override fun onBeginRawErasing(b: Boolean, touchPoint: TouchPoint?) {
            isRawStrokeActive = true
            removeCallbacks(idleBufferFlushRunnable)
            beginEraseTrail(touchPoint)
        }

        override fun onEndRawErasing(b: Boolean, touchPoint: TouchPoint?) {
            isRawStrokeActive = false
            clearEraseTrail()
        }

        override fun onRawErasingTouchPointMoveReceived(touchPoint: TouchPoint?) {
            appendEraseTrail(touchPoint)
        }

        override fun onRawErasingTouchPointListReceived(touchPointList: TouchPointList?) {
            isRawStrokeActive = false
            clearEraseTrail()
            val rawPoints = touchPointList?.points?.map { pt ->
                StrokePoint(pt.x, pt.y, pt.pressure)
            }.orEmpty()
            if (rawPoints.isEmpty()) return

            post {
                if (!isSessionActive) return@post
                onRawEraseFinished?.invoke(rawPoints)
                if (!deferBufferReset) {
                    resetBooxRenderBuffer()
                }
            }
        }
    }

    init {
        setZOrderOnTop(true)
        holder.setFormat(PixelFormat.TRANSLUCENT)
        holder.addCallback(surfaceCallback)
    }

    fun setExcludeRects(rects: List<Rect>) {
        excludeWindowRects.clear()
        rects.forEach { excludeWindowRects.add(Rect(it)) }
        if (isSessionActive && BooxCompat.isBooxDevice) {
            updateBooxLimitRect()
        }
    }

    fun startAnnotationSession() {
        isSessionActive = true
        isRawDrawingPaused = false
        clearSurfaceCanvas()
        if (BooxCompat.isBooxDevice && isSurfaceReady) {
            openBooxRawDrawing()
        }
    }

    fun stopAnnotationSession() {
        removeCallbacks(resumeAfterScrollRunnable)
        removeCallbacks(idleBufferFlushRunnable)
        isSessionActive = false
        isRawDrawingPaused = false
        isRawStrokeActive = false
        wasHoverSideBtnDown = false
        hoverSideBtnTouchedScreen = false
        previewPath.reset()
        previewPoints.clear()
        clearEraseTrail()
        closeBooxRawDrawing()
        clearSurfaceCanvas()
    }

    fun pauseRawDrawing() {
        if (!BooxCompat.isBooxDevice) return
        isRawDrawingPaused = true
        isRawStrokeActive = false
        clearEraseTrail()
        try {
            touchHelper?.setRawDrawingEnabled(false)
            touchHelper?.setRawDrawingRenderEnabled(false)
        } catch (_: Throwable) {
            // Ignore SDK errors when pausing raw drawing.
        }
    }

    fun resumeRawDrawing() {
        if (!BooxCompat.isBooxDevice || !isSessionActive) return
        isRawDrawingPaused = false
        try {
            touchHelper?.setRawDrawingEnabled(true)
            touchHelper?.setRawDrawingRenderEnabled(true)
        } catch (_: Throwable) {
            // Ignore SDK errors when resuming raw drawing.
        }
    }

    fun finishAndRefreshBuffer(immediate: Boolean = false) {
        if (immediate) {
            removeCallbacks(idleBufferFlushRunnable)
            if (!isRawStrokeActive) {
                resetBooxRenderBuffer()
            }
        } else {
            scheduleIdleBufferFlush()
        }
    }

    private fun scheduleIdleBufferFlush() {
        removeCallbacks(idleBufferFlushRunnable)
        postDelayed(idleBufferFlushRunnable, IDLE_BUFFER_FLUSH_DELAY_MS)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (isSessionActive && BooxCompat.isBooxDevice) {
            updateBooxLimitRect()
        }
    }

    override fun onDetachedFromWindow() {
        stopAnnotationSession()
        super.onDetachedFromWindow()
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        if (isSessionActive) {
            val toolType = event.getToolType(0)
            if (BooxCompat.isBooxDevice && isRawDrawingPaused &&
                (toolType == MotionEvent.TOOL_TYPE_STYLUS || toolType == MotionEvent.TOOL_TYPE_ERASER)
            ) {
                removeCallbacks(resumeAfterScrollRunnable)
                resumeRawDrawing()
            }
            if (hasStylusSideButton(event)) {
                lastSideButtonDownTs = SystemClock.uptimeMillis()
            }
            if (event.actionMasked == MotionEvent.ACTION_HOVER_EXIT) {
                wasHoverSideBtnDown = false
                hoverSideBtnTouchedScreen = false
            } else if (toolType == MotionEvent.TOOL_TYPE_STYLUS || toolType == MotionEvent.TOOL_TYPE_ERASER) {
                val sideDown = hasStylusSideButton(event)
                if (sideDown && !wasHoverSideBtnDown) {
                    wasHoverSideBtnDown = true
                    hoverSideBtnDownTs = SystemClock.uptimeMillis()
                    hoverSideBtnTouchedScreen = false
                } else if (!sideDown && wasHoverSideBtnDown) {
                    wasHoverSideBtnDown = false
                    val elapsed = SystemClock.uptimeMillis() - hoverSideBtnDownTs
                    if (!hoverSideBtnTouchedScreen && elapsed in 10L..650L) {
                        onStylusHoverClick?.invoke(event.x, event.y)
                    }
                }
            }
        }
        return super.onHoverEvent(event)
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (isSessionActive &&
            event.actionMasked == MotionEvent.ACTION_BUTTON_RELEASE &&
            (event.actionButton == MotionEvent.BUTTON_STYLUS_PRIMARY ||
                event.actionButton == MotionEvent.BUTTON_STYLUS_SECONDARY) &&
            wasHoverSideBtnDown
        ) {
            wasHoverSideBtnDown = false
            val elapsed = SystemClock.uptimeMillis() - hoverSideBtnDownTs
            if (!hoverSideBtnTouchedScreen && elapsed in 10L..650L) {
                onStylusHoverClick?.invoke(event.x, event.y)
            }
        }
        return super.onGenericMotionEvent(event)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isSessionActive) return false

        if (hasStylusSideButton(event)) {
            lastSideButtonDownTs = SystemClock.uptimeMillis()
        }

        val touchToolType = event.getToolType(0)
        if ((touchToolType == MotionEvent.TOOL_TYPE_STYLUS ||
                touchToolType == MotionEvent.TOOL_TYPE_ERASER) &&
            event.actionMasked == MotionEvent.ACTION_DOWN
        ) {
            hoverSideBtnTouchedScreen = true
            wasHoverSideBtnDown = false
        }

        if (BooxCompat.isBooxDevice) {
            val toolType = event.getToolType(0)
            if (toolType == MotionEvent.TOOL_TYPE_FINGER) {
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    removeCallbacks(idleBufferFlushRunnable)
                    removeCallbacks(resumeAfterScrollRunnable)
                    pauseRawDrawing()
                    // Returning false means Android won't deliver ACTION_UP/CANCEL to this view,
                    // so always schedule auto-resume here (and also resume immediately on stylus hover/touch).
                    postDelayed(resumeAfterScrollRunnable, FINGER_SCROLL_RESUME_DELAY_MS)
                }
                // Let finger touches pass through to the WebView for scrolling/tapping.
                return false
            }
            if (toolType == MotionEvent.TOOL_TYPE_STYLUS || toolType == MotionEvent.TOOL_TYPE_ERASER) {
                if (isRawDrawingPaused) {
                    removeCallbacks(resumeAfterScrollRunnable)
                    resumeRawDrawing()
                }
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> parent?.requestDisallowInterceptTouchEvent(true)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                        parent?.requestDisallowInterceptTouchEvent(false)
                }
                return true
            }
            return false
        }

        return handleFallbackTouchEvent(event)
    }

    private fun handleFallbackTouchEvent(event: MotionEvent): Boolean {
        val toolType = event.getToolType(0)
        val isStylusOrFinger = toolType == MotionEvent.TOOL_TYPE_STYLUS ||
            toolType == MotionEvent.TOOL_TYPE_ERASER ||
            toolType == MotionEvent.TOOL_TYPE_FINGER ||
            toolType == MotionEvent.TOOL_TYPE_MOUSE
        if (!isStylusOrFinger) return false

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                onRawStrokeStarted?.invoke()
                previewPath.reset()
                previewPoints.clear()
                isFallbackErasing = toolType == MotionEvent.TOOL_TYPE_ERASER ||
                    currentTool == AnnotationTool.ERASER ||
                    hasStylusSideButton(event)
                previewPath.moveTo(event.x, event.y)
                previewPoints.add(StrokePoint(event.x, event.y, event.pressure))
                drawFallbackPreview()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                isFallbackErasing = isFallbackErasing || hasStylusSideButton(event)
                for (i in 0 until event.historySize) {
                    val hx = event.getHistoricalX(i)
                    val hy = event.getHistoricalY(i)
                    val hp = event.getHistoricalPressure(i)
                    previewPath.lineTo(hx, hy)
                    previewPoints.add(StrokePoint(hx, hy, hp))
                }
                previewPath.lineTo(event.x, event.y)
                previewPoints.add(StrokePoint(event.x, event.y, event.pressure))
                drawFallbackPreview()
                return true
            }

            MotionEvent.ACTION_UP -> {
                previewPath.lineTo(event.x, event.y)
                previewPoints.add(StrokePoint(event.x, event.y, event.pressure))
                val finishedPoints = previewPoints.toList()
                previewPath.reset()
                previewPoints.clear()
                clearSurfaceCanvas()

                if (finishedPoints.isNotEmpty()) {
                    if (isFallbackErasing) {
                        onRawEraseFinished?.invoke(finishedPoints)
                    } else {
                        onRawStrokeFinished?.invoke(
                            finishedPoints,
                            currentTool,
                            strokeColorHex,
                            strokeWidthPx,
                        )
                    }
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                previewPath.reset()
                previewPoints.clear()
                clearSurfaceCanvas()
                return true
            }
        }
        return false
    }

    private fun drawFallbackPreview() {
        if (!isSurfaceReady) return
        val canvas = try {
            holder.lockCanvas()
        } catch (_: Throwable) {
            null
        } ?: return

        try {
            canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
            configurePreviewPaint()
            canvas.drawPath(previewPath, previewPaint)
        } finally {
            try {
                holder.unlockCanvasAndPost(canvas)
            } catch (_: Throwable) {
                // Surface may have been destroyed concurrently.
            }
        }
    }

    private fun configurePreviewPaint() {
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        if (isFallbackErasing) {
            previewPaint.color = Color.rgb(68, 68, 68)
            previewPaint.alpha = 255
            previewPaint.strokeWidth = 2.0f * density
            previewPaint.strokeCap = Paint.Cap.ROUND
            previewPaint.pathEffect = DashPathEffect(floatArrayOf(5f * density, 6f * density), 0f)
        } else if (currentTool == AnnotationTool.HIGHLIGHTER) {
            previewPaint.color = parseColorOrDefault(strokeColorHex, Color.GRAY)
            previewPaint.alpha = 82
            previewPaint.strokeWidth = strokeWidthPx.coerceAtLeast(14f)
            previewPaint.strokeCap = Paint.Cap.BUTT
            previewPaint.pathEffect = null
        } else {
            previewPaint.color = parseColorOrDefault(strokeColorHex, Color.BLACK)
            previewPaint.alpha = 255
            previewPaint.strokeWidth = strokeWidthPx
            previewPaint.strokeCap = Paint.Cap.ROUND
            previewPaint.pathEffect = null
        }
    }

    private fun parseColorOrDefault(hex: String, fallback: Int): Int {
        return try {
            Color.parseColor(hex)
        } catch (_: Throwable) {
            fallback
        }
    }

    private fun openBooxRawDrawing() {
        if (!BooxCompat.isBooxDevice) return
        try {
            val helper = touchHelper ?: TouchHelper.create(this, rawInputCallback).also {
                touchHelper = it
            } ?: return

            helper.openRawDrawing()
            updateBooxLimitRect()
            applyBooxPenStyle()
            try {
                helper.enableSideBtnErase(true)
            } catch (_: Throwable) {
                // Ignore if device SDK does not support side-button erase.
            }
            try {
                helper.setPenUpRefreshTimeMs(Int.MAX_VALUE)
            } catch (_: Throwable) {
                // Optional SDK tuning; ignore if unsupported on firmware.
            }
            helper.enableFingerTouch(false)
            helper.setRawDrawingEnabled(!isRawDrawingPaused)
            helper.setRawDrawingRenderEnabled(!isRawDrawingPaused)
        } catch (_: Throwable) {
            touchHelper = null
        }
    }

    private fun closeBooxRawDrawing() {
        try {
            touchHelper?.setRawDrawingEnabled(false)
            touchHelper?.setRawDrawingRenderEnabled(false)
            touchHelper?.closeRawDrawing()
        } catch (_: Throwable) {
            // Ignore close errors.
        }
    }

    private fun updateBooxLimitRect() {
        val helper = touchHelper ?: return
        val limitRect = Rect()
        if (!getLocalVisibleRect(limitRect) || limitRect.isEmpty) {
            limitRect.set(0, 0, width, height)
        }
        if (limitRect.isEmpty) return

        val loc = IntArray(2)
        getLocationInWindow(loc)
        val localExcludes = ArrayList<Rect>(excludeWindowRects.size)
        for (rect in excludeWindowRects) {
            localExcludes.add(
                Rect(
                    rect.left - loc[0],
                    rect.top - loc[1],
                    rect.right - loc[0],
                    rect.bottom - loc[1],
                )
            )
        }

        try {
            helper.setLimitRect(limitRect, localExcludes)
        } catch (_: Throwable) {
            // Ignore SDK limit rect update failures.
        }
    }

    private fun applyBooxPenStyle() {
        val helper = touchHelper ?: return
        try {
            val style = when (currentTool) {
                AnnotationTool.HIGHLIGHTER -> TouchHelper.STROKE_STYLE_MARKER
                AnnotationTool.PEN, AnnotationTool.ERASER -> TouchHelper.STROKE_STYLE_PENCIL
            }
            helper.setStrokeStyle(style)
            helper.setStrokeWidth(strokeWidthPx)
        } catch (_: Throwable) {
            // Ignore SDK style update failures.
        }
    }

    private fun resetBooxRenderBuffer() {
        val helper = touchHelper ?: return
        try {
            helper.setRawDrawingRenderEnabled(false)
            if (isSessionActive && !isRawDrawingPaused) {
                helper.setRawDrawingRenderEnabled(true)
            }
        } catch (_: Throwable) {
            // Ignore SDK refresh failures.
        }
    }

    private fun beginEraseTrail(touchPoint: TouchPoint?) {
        synchronized(eraseTrailLock) {
            eraseTrailPath.reset()
            hasEraseTrailStart = false
            lastEraseTrailDrawTs = 0L
            if (touchPoint != null) {
                eraseTrailPath.moveTo(touchPoint.x, touchPoint.y)
                lastEraseTrailX = touchPoint.x
                lastEraseTrailY = touchPoint.y
                hasEraseTrailStart = true
            }
        }
    }

    private fun appendEraseTrail(touchPoint: TouchPoint?) {
        if (touchPoint == null) return
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        val minStepSq = (3f * density) * (3f * density)
        val now = SystemClock.uptimeMillis()
        var shouldDraw = false
        synchronized(eraseTrailLock) {
            if (!hasEraseTrailStart) {
                eraseTrailPath.reset()
                eraseTrailPath.moveTo(touchPoint.x, touchPoint.y)
                lastEraseTrailX = touchPoint.x
                lastEraseTrailY = touchPoint.y
                hasEraseTrailStart = true
                return
            }
            val dx = touchPoint.x - lastEraseTrailX
            val dy = touchPoint.y - lastEraseTrailY
            if (dx * dx + dy * dy < minStepSq) return
            eraseTrailPath.lineTo(touchPoint.x, touchPoint.y)
            lastEraseTrailX = touchPoint.x
            lastEraseTrailY = touchPoint.y
            if (now - lastEraseTrailDrawTs >= ERASE_TRAIL_MIN_DRAW_INTERVAL_MS) {
                lastEraseTrailDrawTs = now
                shouldDraw = true
            }
        }
        if (shouldDraw) {
            drawEraseTrailOnSurface()
        }
    }

    private fun drawEraseTrailOnSurface() {
        if (!isSurfaceReady) return
        val canvas = try {
            holder.lockCanvas()
        } catch (_: Throwable) {
            null
        } ?: return

        try {
            canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
            synchronized(eraseTrailLock) {
                if (hasEraseTrailStart) {
                    canvas.drawPath(eraseTrailPath, eraseTrailPaint)
                }
            }
        } finally {
            try {
                holder.unlockCanvasAndPost(canvas)
            } catch (_: Throwable) {
                // Surface may have been destroyed concurrently.
            }
        }
    }

    private fun clearEraseTrail() {
        var hadTrail = false
        synchronized(eraseTrailLock) {
            hadTrail = hasEraseTrailStart
            eraseTrailPath.reset()
            hasEraseTrailStart = false
            lastEraseTrailDrawTs = 0L
        }
        if (hadTrail) {
            clearSurfaceCanvas()
        }
    }

    private fun clearSurfaceCanvas() {
        if (!isSurfaceReady) return
        val canvas = try {
            holder.lockCanvas()
        } catch (_: Throwable) {
            null
        } ?: return

        try {
            canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        } finally {
            try {
                holder.unlockCanvasAndPost(canvas)
            } catch (_: Throwable) {
                // Surface may have been destroyed concurrently.
            }
        }
    }

    private fun hasStylusSideButton(event: MotionEvent): Boolean {
        val stylusButtons = MotionEvent.BUTTON_STYLUS_PRIMARY or MotionEvent.BUTTON_STYLUS_SECONDARY
        return (event.buttonState and stylusButtons) != 0 ||
            event.actionButton == MotionEvent.BUTTON_STYLUS_PRIMARY ||
            event.actionButton == MotionEvent.BUTTON_STYLUS_SECONDARY
    }

    companion object {
        private const val FINGER_SCROLL_RESUME_DELAY_MS = 650L
        private const val IDLE_BUFFER_FLUSH_DELAY_MS = 1500L
        private const val SIDE_BUTTON_ERASE_WINDOW_MS = 350L
        private const val ERASE_TRAIL_MIN_DRAW_INTERVAL_MS = 20L
    }
}
