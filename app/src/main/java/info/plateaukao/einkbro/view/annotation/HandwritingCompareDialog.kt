package info.plateaukao.einkbro.view.annotation

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Icon
import androidx.compose.material.Slider
import androidx.compose.material.SliderDefaults
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import info.plateaukao.einkbro.annotation.StrokePoint
import kotlin.math.pow
import kotlin.math.roundToInt

private val CompareBg = Color(0xFFFFFFFF)
private val CompareSurface = Color(0xFFF4F4F4)
private val CompareInfoBg = Color(0xFFEAEAEA)
private val CompareBorder = Color(0xFFD4D4D4)
private val CompareInk = Color(0xFF111111)
private val CompareMuted = Color(0xFF555555)

const val SMOOTHING_MIN = 0.0f
const val SMOOTHING_MAX = 1.0f
const val VELOCITY_THINNING_MIN = 0.0f
const val VELOCITY_THINNING_MAX = 1.0f
const val END_TAPER_MIN = 0.0f
const val END_TAPER_MAX = 1.0f
const val LEAD_IN_TRIM_MIN = 0.0f
const val LEAD_IN_TRIM_MAX = 0.70f

@Composable
fun HandwritingSettingsSliders(
    settings: HandwritingSettings,
    onSettingsChange: (HandwritingSettings) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expandedHelpKey by remember { mutableStateOf<String?>(null) }

    fun toggleHelp(key: String) {
        expandedHelpKey = if (expandedHelpKey == key) null else key
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        SettingSliderRow(
            label = "Sensitivity",
            value = settings.pressureSensitivity,
            min = PRESSURE_SENSITIVITY_MIN,
            max = PRESSURE_SENSITIVITY_MAX,
            step = 0.10f,
            helpText = "How much stylus pressure changes line thickness. Off = flat uniform width; 100% = natural; 150% = stronger thin/thick contrast.",
            isHelpOpen = expandedHelpKey == "sensitivity",
            onToggleHelp = { toggleHelp("sensitivity") },
            onValueChange = { onSettingsChange(settings.copy(pressureSensitivity = it)) },
        )

        SettingSliderRow(
            label = "Tail trim",
            value = settings.tailTrimRatio,
            min = TAIL_TRIM_RATIO_MIN,
            max = TAIL_TRIM_RATIO_MAX,
            step = 0.05f,
            helpText = "Snips trailing lift-off flicks at the end of letters (like 'e') where pressure drops below this % of that stroke's peak.",
            isHelpOpen = expandedHelpKey == "tail_trim",
            onToggleHelp = { toggleHelp("tail_trim") },
            onValueChange = { onSettingsChange(settings.copy(tailTrimRatio = it)) },
        )

        SettingSliderRow(
            label = "Lift cutoff",
            value = settings.minContactPressure,
            min = MIN_CONTACT_PRESSURE_MIN,
            max = MIN_CONTACT_PRESSURE_MAX,
            step = 0.01f,
            helpText = "Minimum pressure to register ink. Splits or drops light nib grazes between letters so they don't leave connecting lines.",
            isHelpOpen = expandedHelpKey == "lift_cutoff",
            onToggleHelp = { toggleHelp("lift_cutoff") },
            onValueChange = { onSettingsChange(settings.copy(minContactPressure = it)) },
        )

        SettingSliderRow(
            label = "Smoothing",
            value = settings.smoothing,
            min = SMOOTHING_MIN,
            max = SMOOTHING_MAX,
            step = 0.05f,
            helpText = "Averages neighboring points to reduce stylus wobble on slow curves (o, e, s) while keeping endpoints anchored.",
            isHelpOpen = expandedHelpKey == "smoothing",
            onToggleHelp = { toggleHelp("smoothing") },
            onValueChange = { onSettingsChange(settings.copy(smoothing = it)) },
        )

        SettingSliderRow(
            label = "Velocity thinning",
            value = settings.velocityThinning,
            min = VELOCITY_THINNING_MIN,
            max = VELOCITY_THINNING_MAX,
            step = 0.05f,
            helpText = "Thins fast movements (quick flicks, t-crossbars) and keeps slow curves fuller, like a real fountain or gel pen.",
            isHelpOpen = expandedHelpKey == "velocity",
            onToggleHelp = { toggleHelp("velocity") },
            onValueChange = { onSettingsChange(settings.copy(velocityThinning = it)) },
        )

        SettingSliderRow(
            label = "End taper",
            value = settings.endTaper,
            min = END_TAPER_MIN,
            max = END_TAPER_MAX,
            step = 0.05f,
            helpText = "Gradually narrows the final few points of each stroke so letter endings look sharp instead of blunt.",
            isHelpOpen = expandedHelpKey == "end_taper",
            onToggleHelp = { toggleHelp("end_taper") },
            onValueChange = { onSettingsChange(settings.copy(endTaper = it)) },
        )

        SettingSliderRow(
            label = "Lead-in trim",
            value = settings.leadInTrimRatio,
            min = LEAD_IN_TRIM_MIN,
            max = LEAD_IN_TRIM_MAX,
            step = 0.05f,
            helpText = "Snips light accidental landing hooks at the very start of a stroke before you press down firmly.",
            isHelpOpen = expandedHelpKey == "lead_in",
            onToggleHelp = { toggleHelp("lead_in") },
            onValueChange = { onSettingsChange(settings.copy(leadInTrimRatio = it)) },
        )
    }
}

@Composable
private fun SettingSliderRow(
    label: String,
    value: Float,
    min: Float,
    max: Float,
    step: Float,
    helpText: String,
    isHelpOpen: Boolean,
    onToggleHelp: () -> Unit,
    onValueChange: (Float) -> Unit,
) {
    val clamped = value.coerceIn(min, max)
    val pct = (clamped * 100f).roundToInt()

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                fontSize = 12.sp,
                color = CompareInk,
            )
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(if (isHelpOpen) CompareInk else Color.Transparent)
                    .clickable(onClick = onToggleHelp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.HelpOutline,
                    contentDescription = "Explain $label",
                    tint = if (isHelpOpen) Color.White else CompareMuted,
                    modifier = Modifier.size(14.dp),
                )
            }
            Box(modifier = Modifier.weight(1f))
            Text(
                text = if (pct == 0) "Off" else "$pct%",
                fontSize = 12.sp,
                color = CompareMuted,
            )
        }

        if (isHelpOpen) {
            Text(
                text = helpText,
                fontSize = 11.sp,
                lineHeight = 14.sp,
                color = CompareInk,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(CompareInfoBg)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }

        Slider(
            value = clamped,
            onValueChange = { raw ->
                val inv = 1f / step
                val stepped = (raw * inv).roundToInt() / inv
                onValueChange(stepped.coerceIn(min, max))
            },
            valueRange = min..max,
            colors = SliderDefaults.colors(
                thumbColor = CompareInk,
                activeTrackColor = CompareInk,
                inactiveTrackColor = CompareBorder,
            ),
            modifier = Modifier.height(34.dp),
        )
    }
}

@Composable
fun HandwritingCompareOverlay(
    oldSettings: HandwritingSettings,
    currentSettings: HandwritingSettings,
    penWidthCss: Float,
    onSettingsChange: (HandwritingSettings) -> Unit,
    onRevert: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val rawStrokes = remember { mutableStateListOf<List<StrokePoint>>() }
    var liveStroke by remember { mutableStateOf<List<StrokePoint>>(emptyList()) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(CompareBg)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Header bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Compare writing",
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = CompareInk,
                modifier = Modifier.weight(1f),
            )

            CompareActionPill(
                label = "Clear",
                filled = false,
                onClick = {
                    rawStrokes.clear()
                    liveStroke = emptyList()
                },
            )

            CompareActionPill(
                label = "Revert",
                filled = false,
                onClick = onRevert,
            )

            CompareActionPill(
                label = "Done",
                filled = true,
                onClick = onClose,
            )
        }

        // Side-by-side canvases: write in New (left), mirrored in Old (right)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1.1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CompareCanvasCard(
                title = "New (write here)",
                rawStrokes = rawStrokes.toList(),
                liveStroke = liveStroke,
                settings = currentSettings,
                penWidthCss = penWidthCss,
                interactive = true,
                onLiveStrokeChanged = { liveStroke = it },
                onStrokeFinished = { finished ->
                    if (finished.isNotEmpty()) {
                        rawStrokes.add(finished)
                    }
                    liveStroke = emptyList()
                },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )

            CompareCanvasCard(
                title = "Old (saved)",
                rawStrokes = rawStrokes.toList(),
                liveStroke = liveStroke,
                settings = oldSettings,
                penWidthCss = penWidthCss,
                interactive = false,
                onLiveStrokeChanged = {},
                onStrokeFinished = {},
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
        }

        // Scrollable sliders panel
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.95f)
                .clip(RoundedCornerShape(14.dp))
                .background(CompareSurface)
                .border(1.dp, CompareBorder, RoundedCornerShape(14.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            HandwritingSettingsSliders(
                settings = currentSettings,
                onSettingsChange = onSettingsChange,
            )
        }
    }
}

@Composable
private fun CompareActionPill(
    label: String,
    filled: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (filled) CompareInk else CompareSurface)
            .border(1.dp, if (filled) CompareInk else CompareBorder, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            color = if (filled) Color.White else CompareInk,
        )
    }
}

@Composable
private fun CompareCanvasCard(
    title: String,
    rawStrokes: List<List<StrokePoint>>,
    liveStroke: List<StrokePoint>,
    settings: HandwritingSettings,
    penWidthCss: Float,
    interactive: Boolean,
    onLiveStrokeChanged: (List<StrokePoint>) -> Unit,
    onStrokeFinished: (List<StrokePoint>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(CompareBg)
            .border(1.dp, CompareBorder, shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(CompareSurface)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                fontSize = 12.sp,
                color = CompareMuted,
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            AndroidView(
                factory = { ctx ->
                    StylusCompareCanvasView(ctx).apply {
                        this.interactive = interactive
                        this.onLiveStrokeChanged = onLiveStrokeChanged
                        this.onStrokeFinished = onStrokeFinished
                    }
                },
                update = { view ->
                    view.interactive = interactive
                    view.onLiveStrokeChanged = onLiveStrokeChanged
                    view.onStrokeFinished = onStrokeFinished
                    view.updateRenderState(
                        rawStrokes = rawStrokes,
                        liveStroke = liveStroke,
                        settings = settings,
                        penWidthCss = penWidthCss,
                    )
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

private class StylusCompareCanvasView(context: Context) : View(context) {
    var interactive: Boolean = false
    var onLiveStrokeChanged: ((List<StrokePoint>) -> Unit)? = null
    var onStrokeFinished: ((List<StrokePoint>) -> Unit)? = null

    private var renderedStrokes: List<List<StrokePoint>> = emptyList()
    private var liveStroke: List<StrokePoint> = emptyList()
    private var currentSettings: HandwritingSettings = HandwritingSettings()
    private var penWidthCss: Float = 1.6f
    private val activeRawPoints = mutableListOf<StrokePoint>()

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.parseColor("#111111")
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.parseColor("#111111")
        style = Paint.Style.FILL
    }
    private val guidePaint = Paint().apply {
        color = AndroidColor.parseColor("#E6E6E6")
        strokeWidth = 1f
    }
    private val tempPath = Path()

    fun updateRenderState(
        rawStrokes: List<List<StrokePoint>>,
        liveStroke: List<StrokePoint>,
        settings: HandwritingSettings,
        penWidthCss: Float,
    ) {
        this.currentSettings = settings
        this.penWidthCss = penWidthCss
        this.liveStroke = liveStroke
        this.renderedStrokes = rawStrokes.flatMap { raw ->
            processPenStroke(raw, settings, minDistanceCss = 1.0f)
        }
        invalidate()
    }

    private fun extractPressure(raw: Float): Float {
        if (!raw.isFinite() || raw <= 0f) return 0f
        return if (raw > 1.5f) {
            BooxCompat.normalizeRawPressure(raw)
        } else {
            raw.coerceIn(0f, 1f)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!interactive) return false
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        val toolType = event.getToolType(0)
        // Reject palms on stylus devices while allowing stylus, mouse, or finger fallback
        if (toolType == MotionEvent.TOOL_TYPE_FINGER &&
            (event.touchMajor > 36f * density || event.touchMinor > 36f * density)
        ) {
            return false
        }

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                activeRawPoints.clear()
                activeRawPoints.add(
                    StrokePoint(
                        x = event.x / density,
                        y = event.y / density,
                        p = extractPressure(event.pressure),
                    )
                )
                onLiveStrokeChanged?.invoke(activeRawPoints.toList())
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.historySize) {
                    activeRawPoints.add(
                        StrokePoint(
                            x = event.getHistoricalX(i) / density,
                            y = event.getHistoricalY(i) / density,
                            p = extractPressure(event.getHistoricalPressure(i)),
                        )
                    )
                }
                activeRawPoints.add(
                    StrokePoint(
                        x = event.x / density,
                        y = event.y / density,
                        p = extractPressure(event.pressure),
                    )
                )
                onLiveStrokeChanged?.invoke(activeRawPoints.toList())
                return true
            }

            MotionEvent.ACTION_UP -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                activeRawPoints.add(
                    StrokePoint(
                        x = event.x / density,
                        y = event.y / density,
                        p = extractPressure(event.pressure),
                    )
                )
                val finished = activeRawPoints.toList()
                activeRawPoints.clear()
                onStrokeFinished?.invoke(finished)
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                activeRawPoints.clear()
                onLiveStrokeChanged?.invoke(emptyList())
                return true
            }
        }
        return false
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val density = resources.displayMetrics.density.coerceAtLeast(1f)

        // Subtle horizontal writing guide lines
        val spacing = 36f * density
        var y = spacing
        while (y < height) {
            canvas.drawLine(0f, y, width.toFloat(), y, guidePaint)
            y += spacing
        }

        for (stroke in renderedStrokes) {
            drawPressureStroke(canvas, stroke, density)
        }
        if (liveStroke.isNotEmpty()) {
            val previewSegments = processPenStroke(liveStroke, currentSettings, minDistanceCss = 1.0f)
            for (seg in previewSegments) {
                drawPressureStroke(canvas, seg, density)
            }
        }
    }

    private fun pressureToWidthPx(p: Float, density: Float): Float {
        val clamped = if (p.isFinite()) p.coerceIn(0f, 1f) else 0.5f
        val widthCss = (penWidthCss * (0.30f + 1.18f * clamped.toDouble().pow(0.75).toFloat()))
            .coerceAtLeast(0.45f)
        return widthCss * density
    }

    private fun drawPressureStroke(canvas: Canvas, pts: List<StrokePoint>, density: Float) {
        if (pts.isEmpty()) return
        if (pts.size == 1) {
            val pt = pts[0]
            val r = (pressureToWidthPx(pt.p, density) * 0.5f).coerceAtLeast(0.6f * density)
            canvas.drawCircle(pt.x * density, pt.y * density, r, fillPaint)
            return
        }
        if (pts.size == 2) {
            val a = pts[0]
            val b = pts[1]
            strokePaint.strokeWidth = pressureToWidthPx((a.p + b.p) * 0.5f, density)
            canvas.drawLine(a.x * density, a.y * density, b.x * density, b.y * density, strokePaint)
            return
        }

        var lastMidX = pts[0].x * density
        var lastMidY = pts[0].y * density
        for (i in 1 until pts.lastIndex) {
            val cur = pts[i]
            val nxt = pts[i + 1]
            val cx = cur.x * density
            val cy = cur.y * density
            val mx = (cx + nxt.x * density) * 0.5f
            val my = (cy + nxt.y * density) * 0.5f
            val segP = (pts[i - 1].p + cur.p) * 0.5f
            strokePaint.strokeWidth = pressureToWidthPx(segP, density)
            tempPath.reset()
            tempPath.moveTo(lastMidX, lastMidY)
            tempPath.quadTo(cx, cy, mx, my)
            canvas.drawPath(tempPath, strokePaint)
            lastMidX = mx
            lastMidY = my
        }
        val last = pts.last()
        strokePaint.strokeWidth = pressureToWidthPx(last.p, density)
        canvas.drawLine(lastMidX, lastMidY, last.x * density, last.y * density, strokePaint)
    }
}
