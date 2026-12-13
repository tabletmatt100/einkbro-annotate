package info.plateaukao.einkbro.view.annotation

import info.plateaukao.einkbro.annotation.AnnotationStroke
import info.plateaukao.einkbro.annotation.StrokePoint
import kotlin.math.hypot

const val DEFAULT_MIN_CONTACT_PRESSURE = 0.06f
const val DEFAULT_TAIL_TRIM_RATIO = 0.25f
const val DEFAULT_LEAD_IN_TRIM_RATIO = 0.0f
const val DEFAULT_PRESSURE_SENSITIVITY = 1.0f
const val DEFAULT_SMOOTHING = 0.35f
const val DEFAULT_VELOCITY_THINNING = 0.25f
const val DEFAULT_END_TAPER = 0.40f
private const val TAP_MAX_TRAVEL_CSS = 8f

data class HandwritingSettings(
    val pressureSensitivity: Float = DEFAULT_PRESSURE_SENSITIVITY,
    val minContactPressure: Float = DEFAULT_MIN_CONTACT_PRESSURE,
    val tailTrimRatio: Float = DEFAULT_TAIL_TRIM_RATIO,
    val leadInTrimRatio: Float = DEFAULT_LEAD_IN_TRIM_RATIO,
    val smoothing: Float = DEFAULT_SMOOTHING,
    val velocityThinning: Float = DEFAULT_VELOCITY_THINNING,
    val endTaper: Float = DEFAULT_END_TAPER,
)

data class ViewportMetrics(
    val scrollX: Float,
    val scrollY: Float,
    val viewWidthPx: Int,
    val innerWidthCss: Float,
)

fun screenToViewport(
    screenX: Float,
    screenY: Float,
    metrics: ViewportMetrics,
): Pair<Float, Float> {
    val cssPerPx = if (metrics.viewWidthPx > 0 && metrics.innerWidthCss > 0f) {
        metrics.innerWidthCss / metrics.viewWidthPx
    } else {
        1f
    }
    return (screenX * cssPerPx) to (screenY * cssPerPx)
}

fun screenToPage(
    screenX: Float,
    screenY: Float,
    metrics: ViewportMetrics,
): Pair<Float, Float> {
    val (viewportX, viewportY) = screenToViewport(screenX, screenY, metrics)
    return (metrics.scrollX + viewportX) to (metrics.scrollY + viewportY)
}

fun simplifyPoints(
    points: List<StrokePoint>,
    minDistanceCss: Float = 1.2f,
): List<StrokePoint> {
    if (points.size <= 2 || minDistanceCss <= 0f) return points

    val minDistSq = minDistanceCss * minDistanceCss
    val result = ArrayList<StrokePoint>(points.size)
    var lastKept = points.first()
    result.add(lastKept)

    for (i in 1 until points.lastIndex) {
        val candidate = points[i]
        if (distanceSq(lastKept.x, lastKept.y, candidate.x, candidate.y) >= minDistSq) {
            result.add(candidate)
            lastKept = candidate
        }
    }

    result.add(points.last())
    return result
}

/**
 * Splits a raw stroke wherever stylus pressure drops below [minPressure] (e.g. light nib grazing
 * between letters), eliminating unwanted connecting lines. Preserves short taps (< 8 CSS px) and
 * strokes from devices that do not report pressure (all points <= 0).
 */
fun splitByPressureThreshold(
    points: List<StrokePoint>,
    minPressure: Float = DEFAULT_MIN_CONTACT_PRESSURE,
): List<List<StrokePoint>> {
    if (points.isEmpty() || minPressure <= 0f) return if (points.isEmpty()) emptyList() else listOf(points)

    val hasPressureData = points.any { it.p.isFinite() && it.p > 0f }
    if (!hasPressureData) return listOf(points)

    val segments = mutableListOf<List<StrokePoint>>()
    var current = mutableListOf<StrokePoint>()

    for (pt in points) {
        if (pt.p.isFinite() && pt.p >= minPressure) {
            current.add(pt)
        } else if (current.isNotEmpty()) {
            segments.add(current)
            current = mutableListOf()
        }
    }
    if (current.isNotEmpty()) {
        segments.add(current)
    }

    if (segments.isEmpty()) {
        var totalTravel = 0f
        for (i in 1 until points.size) {
            totalTravel += hypot(points[i].x - points[i - 1].x, points[i].y - points[i - 1].y)
        }
        if (totalTravel < TAP_MAX_TRAVEL_CSS) {
            return listOf(points)
        }
    }

    return segments
}

/**
 * Trims low-pressure trailing points at the end of a stroke (e.g. lift-off tails on "e")
 * whose pressure falls below [tailTrimRatio] of the stroke's own peak pressure.
 * Always preserves at least 2 points when given 2+ points.
 */
fun trimTrailingTail(
    points: List<StrokePoint>,
    tailTrimRatio: Float = DEFAULT_TAIL_TRIM_RATIO,
): List<StrokePoint> {
    if (points.size <= 2 || tailTrimRatio <= 0f) return points

    var peak = 0f
    for (pt in points) {
        if (pt.p.isFinite() && pt.p > peak) {
            peak = pt.p
        }
    }
    if (peak <= 0f) return points

    val threshold = peak * tailTrimRatio.coerceIn(0f, 0.9f)
    var endIndex = points.lastIndex
    while (endIndex > 1) {
        val p = points[endIndex].p
        if (!p.isFinite() || p < threshold) {
            endIndex--
        } else {
            break
        }
    }
    return if (endIndex == points.lastIndex) points else points.subList(0, endIndex + 1)
}

/**
 * Scales pressure variation around neutral (0.5f) by [sensitivity].
 * 0f produces flat uniform strokes (0.5f); 1f keeps raw pressure; >1f increases thin/thick contrast.
 */
fun applyPressureSensitivity(
    points: List<StrokePoint>,
    sensitivity: Float = DEFAULT_PRESSURE_SENSITIVITY,
): List<StrokePoint> {
    if (points.isEmpty()) return points
    val s = sensitivity.coerceIn(0f, 1.5f)
    if (s == 1f) return points
    if (s <= 0f) return points.map { it.copy(p = 0.5f) }
    return points.map { pt ->
        val raw = if (pt.p.isFinite()) pt.p.coerceIn(0f, 1f) else 0.5f
        val adjusted = (0.5f + (raw - 0.5f) * s).coerceIn(0.05f, 1f)
        pt.copy(p = adjusted)
    }
}

/**
 * Trims low-pressure leading points at the start of a stroke (landing hooks)
 * whose pressure falls below [leadInTrimRatio] of the stroke's own peak pressure.
 * Always preserves at least 2 points when given 2+ points.
 */
fun trimLeadInTail(
    points: List<StrokePoint>,
    leadInTrimRatio: Float = DEFAULT_LEAD_IN_TRIM_RATIO,
): List<StrokePoint> {
    if (points.size <= 2 || leadInTrimRatio <= 0f) return points

    var peak = 0f
    for (pt in points) {
        if (pt.p.isFinite() && pt.p > peak) {
            peak = pt.p
        }
    }
    if (peak <= 0f) return points

    val threshold = peak * leadInTrimRatio.coerceIn(0f, 0.9f)
    var startIndex = 0
    val maxStart = points.lastIndex - 1
    while (startIndex < maxStart) {
        val p = points[startIndex].p
        if (!p.isFinite() || p < threshold) {
            startIndex++
        } else {
            break
        }
    }
    return if (startIndex == 0) points else points.subList(startIndex, points.size)
}

/**
 * Smooths (x, y) coordinates with weighted neighbor averaging to reduce EMR micro-wobble
 * while anchoring start and end points.
 */
fun smoothStrokePoints(
    points: List<StrokePoint>,
    smoothing: Float = DEFAULT_SMOOTHING,
): List<StrokePoint> {
    val s = smoothing.coerceIn(0f, 1f)
    if (points.size <= 2 || s <= 0f) return points

    val passes = when {
        s >= 0.70f -> 3
        s >= 0.35f -> 2
        else -> 1
    }
    val weight = (s * 0.5f).coerceIn(0f, 0.48f)
    var current = points

    repeat(passes) {
        val next = ArrayList<StrokePoint>(current.size)
        next.add(current.first())
        for (i in 1 until current.lastIndex) {
            val prev = current[i - 1]
            val cur = current[i]
            val nxt = current[i + 1]
            val avgX = (prev.x + nxt.x) * 0.5f
            val avgY = (prev.y + nxt.y) * 0.5f
            val sx = cur.x * (1f - weight) + avgX * weight
            val sy = cur.y * (1f - weight) + avgY * weight
            next.add(cur.copy(x = sx, y = sy))
        }
        next.add(current.last())
        current = next
    }
    return current
}

/**
 * Reduces effective pressure on fast-moving segments (measured by step distance in CSS px
 * before simplification) so quick flicks and crossbars look sharper and thinner.
 */
fun applyVelocityThinning(
    points: List<StrokePoint>,
    velocityThinning: Float = DEFAULT_VELOCITY_THINNING,
): List<StrokePoint> {
    val v = velocityThinning.coerceIn(0f, 1f)
    if (points.size <= 2 || v <= 0f) return points

    val result = ArrayList<StrokePoint>(points.size)
    result.add(points.first())
    var smoothedStep = 0f

    for (i in 1 until points.size) {
        val prev = points[i - 1]
        val cur = points[i]
        val step = hypot(cur.x - prev.x, cur.y - prev.y)
        smoothedStep = if (i == 1) step else smoothedStep * 0.55f + step * 0.45f
        // Typical slow curve step is ~0.5–2 CSS px; fast flick is ~6–16+ CSS px.
        val speedNorm = ((smoothedStep - 1.5f) / 10f).coerceIn(0f, 1f)
        val rawP = if (cur.p.isFinite() && cur.p > 0f) cur.p.coerceIn(0f, 1f) else 0.5f
        val factor = 1f - v * 0.55f * speedNorm
        result.add(cur.copy(p = (rawP * factor).coerceIn(0.05f, 1f)))
    }
    return result
}

/**
 * Gently tapers pressure on the last few points so stroke endings look crisp instead of blunt.
 */
fun applyEndTaper(
    points: List<StrokePoint>,
    endTaper: Float = DEFAULT_END_TAPER,
): List<StrokePoint> {
    val t = endTaper.coerceIn(0f, 1f)
    if (points.size < 4 || t <= 0f) return points

    val taperCount = minOf(4, points.size / 2)
    if (taperCount < 2) return points

    val startIdx = points.size - taperCount
    val result = ArrayList<StrokePoint>(points.size)
    for (i in 0 until startIdx) {
        result.add(points[i])
    }
    for (i in startIdx until points.size) {
        val frac = (i - startIdx + 1).toFloat() / taperCount.toFloat() // 0..1 toward tip
        val scale = 1f - t * 0.72f * frac * frac
        val cur = points[i]
        val rawP = if (cur.p.isFinite() && cur.p > 0f) cur.p.coerceIn(0f, 1f) else 0.5f
        result.add(cur.copy(p = (rawP * scale).coerceIn(0.04f, 1f)))
    }
    return result
}

/**
 * Full pen stroke processing pipeline shared by live annotation/passthrough and the compare canvas.
 */
fun processPenStroke(
    points: List<StrokePoint>,
    settings: HandwritingSettings,
    minDistanceCss: Float = 1.0f,
): List<List<StrokePoint>> {
    if (points.isEmpty()) return emptyList()
    return splitByPressureThreshold(points, minPressure = settings.minContactPressure)
        .map { seg ->
            var s = trimLeadInTail(seg, leadInTrimRatio = settings.leadInTrimRatio)
            s = trimTrailingTail(s, tailTrimRatio = settings.tailTrimRatio)
            s = applyVelocityThinning(s, velocityThinning = settings.velocityThinning)
            s = smoothStrokePoints(s, smoothing = settings.smoothing)
            s = applyPressureSensitivity(s, sensitivity = settings.pressureSensitivity)
            s = simplifyPoints(s, minDistanceCss = minDistanceCss)
            if (settings.pressureSensitivity > 0f) {
                s = applyEndTaper(s, endTaper = settings.endTaper)
            }
            s
        }
        .filter { it.isNotEmpty() }
}

fun findErasedStrokeIds(
    strokes: List<AnnotationStroke>,
    eraserPoints: List<StrokePoint>,
    radiusCss: Float = 14f,
): Set<String> {
    if (strokes.isEmpty() || eraserPoints.isEmpty() || radiusCss < 0f) return emptySet()

    val radiusSq = radiusCss * radiusCss
    val hitIds = LinkedHashSet<String>()

    for (stroke in strokes) {
        if (strokeHitsEraser(stroke.points, eraserPoints, radiusSq)) {
            hitIds.add(stroke.id)
        }
    }

    return hitIds
}

private fun strokeHitsEraser(
    strokePoints: List<StrokePoint>,
    eraserPoints: List<StrokePoint>,
    radiusSq: Float,
): Boolean {
    if (strokePoints.isEmpty()) return false

    if (strokePoints.size == 1) {
        val pt = strokePoints[0]
        if (eraserPoints.size == 1) {
            return distanceSq(pt.x, pt.y, eraserPoints[0].x, eraserPoints[0].y) <= radiusSq
        }
        for (i in 0 until eraserPoints.lastIndex) {
            val e1 = eraserPoints[i]
            val e2 = eraserPoints[i + 1]
            if (pointToSegmentDistanceSq(pt.x, pt.y, e1.x, e1.y, e2.x, e2.y) <= radiusSq) {
                return true
            }
        }
        return false
    }

    // Check every eraser point against every stroke segment.
    for (ep in eraserPoints) {
        for (i in 0 until strokePoints.lastIndex) {
            val a = strokePoints[i]
            val b = strokePoints[i + 1]
            if (pointToSegmentDistanceSq(ep.x, ep.y, a.x, a.y, b.x, b.y) <= radiusSq) {
                return true
            }
        }
    }

    // Also check stroke vertices against eraser segments so fast swipes never skip strokes.
    if (eraserPoints.size >= 2) {
        for (sp in strokePoints) {
            for (i in 0 until eraserPoints.lastIndex) {
                val e1 = eraserPoints[i]
                val e2 = eraserPoints[i + 1]
                if (pointToSegmentDistanceSq(sp.x, sp.y, e1.x, e1.y, e2.x, e2.y) <= radiusSq) {
                    return true
                }
            }
        }
    }

    return false
}

private fun pointToSegmentDistanceSq(
    px: Float,
    py: Float,
    ax: Float,
    ay: Float,
    bx: Float,
    by: Float,
): Float {
    val dx = bx - ax
    val dy = by - ay
    val lenSq = dx * dx + dy * dy
    if (lenSq == 0f) return distanceSq(px, py, ax, ay)

    val t = (((px - ax) * dx + (py - ay) * dy) / lenSq).coerceIn(0f, 1f)
    val projX = ax + t * dx
    val projY = ay + t * dy
    return distanceSq(px, py, projX, projY)
}

private fun distanceSq(x1: Float, y1: Float, x2: Float, y2: Float): Float {
    val dx = x1 - x2
    val dy = y1 - y2
    return dx * dx + dy * dy
}
