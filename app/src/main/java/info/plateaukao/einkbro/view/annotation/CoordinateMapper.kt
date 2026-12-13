package info.plateaukao.einkbro.view.annotation

import info.plateaukao.einkbro.annotation.AnnotationStroke
import info.plateaukao.einkbro.annotation.StrokePoint
import kotlin.math.hypot

const val DEFAULT_MIN_CONTACT_PRESSURE = 0.06f
const val DEFAULT_TAIL_TRIM_RATIO = 0.25f
const val DEFAULT_PRESSURE_SENSITIVITY = 1.0f
private const val TAP_MAX_TRAVEL_CSS = 8f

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
