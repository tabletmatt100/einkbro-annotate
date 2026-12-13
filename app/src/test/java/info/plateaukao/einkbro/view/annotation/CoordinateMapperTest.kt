package info.plateaukao.einkbro.view.annotation

import info.plateaukao.einkbro.annotation.AnnotationStroke
import info.plateaukao.einkbro.annotation.StrokePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CoordinateMapperTest {

    @Test
    fun `screenToViewport maps coordinates with dpr scale without scroll offset`() {
        val metrics = ViewportMetrics(
            scrollX = 40f,
            scrollY = 300f,
            viewWidthPx = 1080,
            innerWidthCss = 360f,
        )

        val (viewportX, viewportY) = screenToViewport(300f, 600f, metrics)
        assertEquals(100f, viewportX, 0.001f)
        assertEquals(200f, viewportY, 0.001f)
    }

    @Test
    fun `screenToViewport falls back to 1x scale when view dimensions are invalid`() {
        val metrics = ViewportMetrics(
            scrollX = 10f,
            scrollY = 20f,
            viewWidthPx = 0,
            innerWidthCss = 360f,
        )

        val (viewportX, viewportY) = screenToViewport(50f, 75f, metrics)
        assertEquals(50f, viewportX, 0.001f)
        assertEquals(75f, viewportY, 0.001f)
    }

    @Test
    fun `screenToPage maps coordinates with scroll and dpr scale`() {
        // 1080px physical view width showing 360 CSS px -> 3x DPR (cssPerPx = 1/3)
        val metrics = ViewportMetrics(
            scrollX = 40f,
            scrollY = 300f,
            viewWidthPx = 1080,
            innerWidthCss = 360f,
        )

        val (pageX, pageY) = screenToPage(300f, 600f, metrics)
        assertEquals(140f, pageX, 0.001f)
        assertEquals(500f, pageY, 0.001f)
    }

    @Test
    fun `screenToPage falls back to 1x scale when view dimensions are invalid`() {
        val metrics = ViewportMetrics(
            scrollX = 10f,
            scrollY = 20f,
            viewWidthPx = 0,
            innerWidthCss = 360f,
        )

        val (pageX, pageY) = screenToPage(50f, 75f, metrics)
        assertEquals(60f, pageX, 0.001f)
        assertEquals(95f, pageY, 0.001f)
    }

    @Test
    fun `simplifyPoints decimates dense points while keeping first and last`() {
        val dense = listOf(
            StrokePoint(0f, 0f),
            StrokePoint(0.4f, 0.2f),
            StrokePoint(0.8f, 0.3f),
            StrokePoint(2.0f, 0f),
            StrokePoint(2.3f, 0.1f),
            StrokePoint(2.5f, 0.2f),
        )

        val simplified = simplifyPoints(dense, minDistanceCss = 1.2f)
        assertEquals(
            listOf(
                StrokePoint(0f, 0f),
                StrokePoint(2.0f, 0f),
                StrokePoint(2.5f, 0.2f),
            ),
            simplified,
        )
    }

    @Test
    fun `simplifyPoints returns input unchanged when two or fewer points`() {
        val single = listOf(StrokePoint(5f, 5f))
        assertEquals(single, simplifyPoints(single))

        val pair = listOf(StrokePoint(0f, 0f), StrokePoint(0.2f, 0.2f))
        assertEquals(pair, simplifyPoints(pair))
    }

    @Test
    fun `findErasedStrokeIds hits strokes within radius and ignores distant ones`() {
        val hitSegmentStroke = AnnotationStroke(
            id = "s1",
            tool = "pen",
            color = "#000000",
            width = 2.5f,
            points = listOf(StrokePoint(0f, 100f), StrokePoint(100f, 100f)),
        )
        val hitDotStroke = AnnotationStroke(
            id = "s2",
            tool = "pen",
            color = "#000000",
            width = 2.5f,
            points = listOf(StrokePoint(55f, 108f)),
        )
        val distantStroke = AnnotationStroke(
            id = "s3",
            tool = "highlighter",
            color = "#888888",
            width = 16f,
            points = listOf(StrokePoint(0f, 200f), StrokePoint(100f, 200f)),
        )

        val eraser = listOf(
            StrokePoint(50f, 92f),
            StrokePoint(50f, 106f),
        )

        val erased = findErasedStrokeIds(
            strokes = listOf(hitSegmentStroke, hitDotStroke, distantStroke),
            eraserPoints = eraser,
            radiusCss = 14f,
        )

        assertEquals(setOf("s1", "s2"), erased)
    }

    @Test
    fun `findErasedStrokeIds returns empty set on empty inputs`() {
        val stroke = AnnotationStroke(
            id = "s1",
            tool = "pen",
            color = "#000000",
            width = 2f,
            points = listOf(StrokePoint(0f, 0f), StrokePoint(10f, 10f)),
        )
        assertTrue(findErasedStrokeIds(emptyList(), listOf(StrokePoint(0f, 0f))).isEmpty())
        assertTrue(findErasedStrokeIds(listOf(stroke), emptyList()).isEmpty())
    }

    @Test
    fun `splitByPressureThreshold splits strokes across light-pressure grazes`() {
        val points = listOf(
            StrokePoint(0f, 0f, 0.02f),
            StrokePoint(2f, 0f, 0.25f),
            StrokePoint(5f, 0f, 0.45f),
            StrokePoint(10f, 0f, 0.03f),
            StrokePoint(18f, 0f, 0.01f),
            StrokePoint(25f, 0f, 0.30f),
            StrokePoint(30f, 0f, 0.50f),
            StrokePoint(32f, 0f, 0.02f),
        )

        val segments = splitByPressureThreshold(points, minPressure = 0.06f)
        assertEquals(2, segments.size)
        assertEquals(listOf(StrokePoint(2f, 0f, 0.25f), StrokePoint(5f, 0f, 0.45f)), segments[0])
        assertEquals(listOf(StrokePoint(25f, 0f, 0.30f), StrokePoint(30f, 0f, 0.50f)), segments[1])
    }

    @Test
    fun `splitByPressureThreshold drops long ghost drags but keeps short taps`() {
        val ghostDrag = listOf(
            StrokePoint(0f, 0f, 0.02f),
            StrokePoint(15f, 0f, 0.03f),
            StrokePoint(30f, 0f, 0.01f),
        )
        assertTrue(splitByPressureThreshold(ghostDrag, minPressure = 0.06f).isEmpty())

        val lightTap = listOf(
            StrokePoint(10f, 10f, 0.02f),
            StrokePoint(11f, 11f, 0.03f),
        )
        assertEquals(listOf(lightTap), splitByPressureThreshold(lightTap, minPressure = 0.06f))
    }

    @Test
    fun `splitByPressureThreshold preserves strokes without pressure data`() {
        val noPressure = listOf(
            StrokePoint(0f, 0f, 0f),
            StrokePoint(20f, 0f, 0f),
        )
        assertEquals(listOf(noPressure), splitByPressureThreshold(noPressure, minPressure = 0.06f))
    }

    @Test
    fun `normalizeRawPressure scales raw Boox values to unit range`() {
        assertEquals(0f, BooxCompat.normalizeRawPressure(0f, 4096f), 0.0001f)
        assertEquals(0.5f, BooxCompat.normalizeRawPressure(2048f, 4096f), 0.0001f)
        assertEquals(1f, BooxCompat.normalizeRawPressure(5000f, 4096f), 0.0001f)
        assertEquals(0.4f, BooxCompat.normalizeRawPressure(0.4f, 1f), 0.0001f)
    }

    @Test
    fun `trimTrailingTail removes lift-off tail below ratio of stroke peak`() {
        val stroke = listOf(
            StrokePoint(0f, 0f, 0.30f),
            StrokePoint(4f, 0f, 0.60f),
            StrokePoint(8f, 0f, 0.55f),
            StrokePoint(12f, 0f, 0.35f),
            StrokePoint(16f, 0f, 0.14f),
            StrokePoint(22f, 0f, 0.09f),
            StrokePoint(30f, 0f, 0.06f),
        )

        // Peak = 0.60, ratio = 0.30 -> threshold = 0.18 -> trims last 3 points
        val trimmed = trimTrailingTail(stroke, tailTrimRatio = 0.30f)
        assertEquals(4, trimmed.size)
        assertEquals(StrokePoint(12f, 0f, 0.35f), trimmed.last())
    }

    @Test
    fun `trimTrailingTail keeps stroke unchanged when ratio is zero or no pressure`() {
        val stroke = listOf(
            StrokePoint(0f, 0f, 0.5f),
            StrokePoint(5f, 0f, 0.1f),
            StrokePoint(10f, 0f, 0.05f),
        )
        assertEquals(stroke, trimTrailingTail(stroke, tailTrimRatio = 0f))

        val noPressure = listOf(
            StrokePoint(0f, 0f, 0f),
            StrokePoint(5f, 0f, 0f),
            StrokePoint(10f, 0f, 0f),
        )
        assertEquals(noPressure, trimTrailingTail(noPressure, tailTrimRatio = 0.4f))
    }

    @Test
    fun `applyPressureSensitivity flattens at zero and scales contrast around neutral`() {
        val pts = listOf(
            StrokePoint(0f, 0f, 0.2f),
            StrokePoint(5f, 0f, 0.5f),
            StrokePoint(10f, 0f, 0.8f),
        )

        val flat = applyPressureSensitivity(pts, sensitivity = 0f)
        assertTrue(flat.all { it.p == 0.5f })

        val mild = applyPressureSensitivity(pts, sensitivity = 0.5f)
        assertEquals(0.35f, mild[0].p, 0.001f)
        assertEquals(0.50f, mild[1].p, 0.001f)
        assertEquals(0.65f, mild[2].p, 0.001f)

        val high = applyPressureSensitivity(pts, sensitivity = 1.5f)
        assertEquals(0.05f, high[0].p, 0.001f)
        assertEquals(0.50f, high[1].p, 0.001f)
        assertEquals(0.95f, high[2].p, 0.001f)
    }

    @Test
    fun `trimLeadInTail removes landing hooks below ratio of stroke peak`() {
        val stroke = listOf(
            StrokePoint(0f, 0f, 0.08f),
            StrokePoint(3f, 0f, 0.12f),
            StrokePoint(6f, 0f, 0.45f),
            StrokePoint(10f, 0f, 0.60f),
        )
        val trimmed = trimLeadInTail(stroke, leadInTrimRatio = 0.25f)
        assertEquals(2, trimmed.size)
        assertEquals(StrokePoint(6f, 0f, 0.45f), trimmed.first())
    }

    @Test
    fun `smoothStrokePoints reduces jitter while anchoring endpoints`() {
        val jittery = listOf(
            StrokePoint(0f, 0f, 0.5f),
            StrokePoint(5f, 4f, 0.5f),
            StrokePoint(10f, 0f, 0.5f),
        )
        val smoothed = smoothStrokePoints(jittery, smoothing = 0.6f)
        assertEquals(jittery.first(), smoothed.first())
        assertEquals(jittery.last(), smoothed.last())
        assertTrue(smoothed[1].y < jittery[1].y)
    }

    @Test
    fun `applyVelocityThinning thins fast steps more than slow steps`() {
        val slow = listOf(
            StrokePoint(0f, 0f, 0.6f),
            StrokePoint(1f, 0f, 0.6f),
            StrokePoint(2f, 0f, 0.6f),
        )
        val fast = listOf(
            StrokePoint(0f, 0f, 0.6f),
            StrokePoint(12f, 0f, 0.6f),
            StrokePoint(24f, 0f, 0.6f),
        )
        val slowOut = applyVelocityThinning(slow, velocityThinning = 0.8f)
        val fastOut = applyVelocityThinning(fast, velocityThinning = 0.8f)
        assertTrue(fastOut.last().p < slowOut.last().p)
    }

    @Test
    fun `applyEndTaper tapers final points smoothly`() {
        val pts = (0..5).map { i -> StrokePoint(i * 4f, 0f, 0.6f) }
        val tapered = applyEndTaper(pts, endTaper = 0.8f)
        assertEquals(0.6f, tapered.first().p, 0.001f)
        assertTrue(tapered.last().p < tapered[tapered.lastIndex - 1].p)
        assertTrue(tapered.last().p < 0.4f)
    }

    @Test
    fun `processPenStroke runs full pipeline cleanly`() {
        val raw = listOf(
            StrokePoint(0f, 0f, 0.02f),
            StrokePoint(4f, 0f, 0.40f),
            StrokePoint(8f, 2f, 0.60f),
            StrokePoint(12f, 0f, 0.55f),
            StrokePoint(16f, 0f, 0.50f),
            StrokePoint(22f, 0f, 0.10f),
        )
        val out = processPenStroke(raw, HandwritingSettings())
        assertEquals(1, out.size)
        assertTrue(out[0].size >= 3)
    }
}
