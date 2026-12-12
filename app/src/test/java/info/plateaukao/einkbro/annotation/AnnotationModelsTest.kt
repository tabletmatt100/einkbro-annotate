package info.plateaukao.einkbro.annotation

import info.plateaukao.einkbro.database.PageAnnotation
import info.plateaukao.einkbro.database.PageAnnotationDao
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnnotationModelsTest {

    private class FakePageAnnotationDao : PageAnnotationDao {
        private val store = LinkedHashMap<String, PageAnnotation>()

        override suspend fun getByUrl(url: String): PageAnnotation? = store[url]

        override suspend fun upsert(annotation: PageAnnotation) {
            store[annotation.url] = annotation
        }

        override suspend fun deleteByUrl(url: String) {
            store.remove(url)
        }

        override suspend fun count(): Int = store.size
    }

    private fun sampleStroke(id: String, tool: AnnotationTool = AnnotationTool.PEN) =
        AnnotationStroke(
            id = id,
            tool = tool.wireName,
            color = "#000000",
            width = 3.5f,
            points = listOf(
                StrokePoint(10f, 20f, 0.75f),
                StrokePoint(30f, 40f),
            ),
        )

    @Test
    fun urlNormalizerStripsFragmentAndWhitespacePreservingQuery() {
        assertEquals(
            "https://example.com/article?id=42&lang=en",
            AnnotationUrlNormalizer.normalize("  https://example.com/article?id=42&lang=en#section-2  "),
        )
        assertEquals(
            "https://example.com/page",
            AnnotationUrlNormalizer.normalize("https://example.com/page#"),
        )
        assertEquals(
            "https://example.com/page?a=1",
            AnnotationUrlNormalizer.normalize("https://example.com/page?a=1   "),
        )
    }

    @Test
    fun jsonRoundTripPreservesStrokesAndDefaults() {
        val strokes = listOf(
            sampleStroke("s1", AnnotationTool.PEN),
            sampleStroke("s2", AnnotationTool.HIGHLIGHTER),
        )
        val encoded = AnnotationJson.encodeStrokes(strokes)
        assertTrue(encoded.contains("\"p\":0.5"))
        val decoded = AnnotationJson.decodeStrokes(encoded)
        assertEquals(strokes, decoded)

        val singleEncoded = AnnotationJson.encodeStroke(strokes.first())
        assertTrue(singleEncoded.contains("\"id\":\"s1\""))
        assertTrue(singleEncoded.contains("\"tool\":\"pen\""))
    }

    @Test
    fun jsonDecodeHandlesBlankAndUnknownKeys() {
        assertEquals(emptyList<AnnotationStroke>(), AnnotationJson.decodeStrokes(""))
        assertEquals(emptyList<AnnotationStroke>(), AnnotationJson.decodeStrokes("   "))
        val withUnknown = """[{"id":"x","tool":"pen","color":"#111","width":2.0,"points":[{"x":1.0,"y":2.0}],"extra":123}]"""
        val decoded = AnnotationJson.decodeStrokes(withUnknown)
        assertEquals(1, decoded.size)
        assertEquals("x", decoded.first().id)
        assertEquals(0.5f, decoded.first().points.first().p)
        assertEquals(null, decoded.first().anchor)
    }

    @Test
    fun jsonRoundTripPreservesStrokeAnchor() {
        val anchor = StrokeAnchor(
            selector = "#rso > div:nth-of-type(2)",
            textSnippet = "Example search result",
            originX = 16.5f,
            originY = 240.0f,
            width = 360.0f,
            height = 120.0f,
        )
        val stroke = sampleStroke("anchored").copy(anchor = anchor)
        val encoded = AnnotationJson.encodeStrokes(listOf(stroke))
        val decoded = AnnotationJson.decodeStrokes(encoded)
        assertEquals(listOf(stroke), decoded)
        assertEquals(anchor, AnnotationJson.decodeAnchor(
            """{"selector":"#rso > div:nth-of-type(2)","textSnippet":"Example search result","originX":16.5,"originY":240.0,"width":360.0,"height":120.0}"""
        ))
        assertEquals(null, AnnotationJson.decodeAnchor("null"))
        assertEquals(null, AnnotationJson.decodeAnchor(""))
    }

    @Test
    fun repositoryCrudAndFragmentNormalization() = runTest {
        val dao = FakePageAnnotationDao()
        val repo = AnnotationRepository(dao)

        val baseUrl = "https://example.com/doc?v=1"
        val anchorUrl = "https://example.com/doc?v=1#heading"

        val s1 = sampleStroke("s1")
        val s2 = sampleStroke("s2", AnnotationTool.HIGHLIGHTER)

        assertEquals(listOf(s1), repo.addStroke(baseUrl, s1))
        assertEquals(listOf(s1, s2), repo.addStroke(anchorUrl, s2))
        assertEquals(1, dao.count())
        assertEquals(listOf(s1, s2), repo.loadStrokes(baseUrl))

        val afterRemove = repo.removeStroke(anchorUrl, "s1")
        assertEquals(listOf(s2), afterRemove)
        assertEquals(1, dao.count())

        val afterRemoveAll = repo.removeStrokes(baseUrl, setOf("s2"))
        assertEquals(emptyList<AnnotationStroke>(), afterRemoveAll)
        assertEquals(0, dao.count())

        repo.saveStrokes(baseUrl, listOf(s1, s2))
        assertEquals(1, dao.count())
        repo.clearPage(anchorUrl)
        assertEquals(0, dao.count())
        assertEquals(emptyList<AnnotationStroke>(), repo.loadStrokes(baseUrl))
    }
}
