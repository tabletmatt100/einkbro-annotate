package info.plateaukao.einkbro.view.annotation

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.Rect
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import com.onyx.android.sdk.api.device.epd.EpdController
import com.onyx.android.sdk.api.device.epd.UpdateMode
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

    var onRawStrokeFinished: ((
        rawPoints: List<StrokePoint>,
        tool: AnnotationTool,
        colorHex: String,
        widthPx: Float,
    ) -> Unit)? = null

    var onRawEraseFinished: ((rawPoints: List<StrokePoint>) -> Unit)? = null

    private var touchHelper: TouchHelper? = null
    private var isSessionActive: Boolean = false
    private var isRawDrawingPaused: Boolean = false
    private var isSurfaceReady: Boolean = false

    private val excludeWindowRects = mutableListOf<Rect>()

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
        override fun onBeginRawDrawing(b: Boolean, touchPoint: TouchPoint?) = Unit

        override fun onEndRawDrawing(b: Boolean, touchPoint: TouchPoint?) = Unit

        override fun onRawDrawingTouchPointMoveReceived(touchPoint: TouchPoint?) = Unit

        override fun onRawDrawingTouchPointListReceived(touchPointList: TouchPointList?) {
            val rawPoints = touchPointList?.points?.map { pt ->
                StrokePoint(pt.x, pt.y, pt.pressure)
            }.orEmpty()
            if (rawPoints.isEmpty()) return

            post {
                if (!isSessionActive) return@post
                val tool = currentTool
                if (tool == AnnotationTool.ERASER) {
                    onRawEraseFinished?.invoke(rawPoints)
                } else {
                    onRawStrokeFinished?.invoke(rawPoints, tool, strokeColorHex, strokeWidthPx)
                }
                resetBooxRenderBuffer()
            }
        }

        override fun onBeginRawErasing(b: Boolean, touchPoint: TouchPoint?) = Unit

        override fun onEndRawErasing(b: Boolean, touchPoint: TouchPoint?) = Unit

        override fun onRawErasingTouchPointMoveReceived(touchPoint: TouchPoint?) = Unit

        override fun onRawErasingTouchPointListReceived(touchPointList: TouchPointList?) {
            val rawPoints = touchPointList?.points?.map { pt ->
                StrokePoint(pt.x, pt.y, pt.pressure)
            }.orEmpty()
            if (rawPoints.isEmpty()) return

            post {
                if (!isSessionActive) return@post
                onRawEraseFinished?.invoke(rawPoints)
                resetBooxRenderBuffer()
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
        isSessionActive = false
        isRawDrawingPaused = false
        previewPath.reset()
        previewPoints.clear()
        closeBooxRawDrawing()
        clearSurfaceCanvas()
    }

    fun pauseRawDrawing() {
        if (!BooxCompat.isBooxDevice) return
        isRawDrawingPaused = true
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

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isSessionActive) return false

        if (BooxCompat.isBooxDevice) {
            val toolType = event.getToolType(0)
            if (toolType == MotionEvent.TOOL_TYPE_FINGER) {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        removeCallbacks(resumeAfterScrollRunnable)
                        pauseRawDrawing()
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        removeCallbacks(resumeAfterScrollRunnable)
                        postDelayed(resumeAfterScrollRunnable, FINGER_SCROLL_RESUME_DELAY_MS)
                    }
                }
                // Let finger touches pass through to the WebView for scrolling/tapping.
                return false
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
                previewPath.reset()
                previewPoints.clear()
                isFallbackErasing = toolType == MotionEvent.TOOL_TYPE_ERASER ||
                    currentTool == AnnotationTool.ERASER
                previewPath.moveTo(event.x, event.y)
                previewPoints.add(StrokePoint(event.x, event.y, event.pressure))
                drawFallbackPreview()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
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
        if (isFallbackErasing) {
            previewPaint.color = Color.argb(120, 120, 120, 120)
            previewPaint.strokeWidth = 20f
            previewPaint.strokeCap = Paint.Cap.ROUND
        } else if (currentTool == AnnotationTool.HIGHLIGHTER) {
            previewPaint.color = parseColorOrDefault(strokeColorHex, Color.GRAY)
            previewPaint.alpha = 82
            previewPaint.strokeWidth = strokeWidthPx.coerceAtLeast(14f)
            previewPaint.strokeCap = Paint.Cap.BUTT
        } else {
            previewPaint.color = parseColorOrDefault(strokeColorHex, Color.BLACK)
            previewPaint.alpha = 255
            previewPaint.strokeWidth = strokeWidthPx
            previewPaint.strokeCap = Paint.Cap.ROUND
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
            clearSurfaceCanvas()
            if (isSessionActive && !isRawDrawingPaused) {
                helper.setRawDrawingRenderEnabled(true)
            }
            EpdController.invalidate(this, UpdateMode.DU)
        } catch (_: Throwable) {
            // Ignore SDK refresh failures.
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

    companion object {
        private const val FINGER_SCROLL_RESUME_DELAY_MS = 300L
    }
}
