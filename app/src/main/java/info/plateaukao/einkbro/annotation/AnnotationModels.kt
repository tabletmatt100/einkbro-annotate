package info.plateaukao.einkbro.annotation

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

@Serializable
data class StrokePoint(
    val x: Float,
    val y: Float,
    val p: Float = 0.5f,
)

enum class AnnotationTool(val wireName: String) {
    PEN("pen"),
    HIGHLIGHTER("highlighter"),
    ERASER("eraser"),
}

@Serializable
data class StrokeAnchor(
    val selector: String,
    val textSnippet: String = "",
    val originX: Float,
    val originY: Float,
    val width: Float = 0f,
    val height: Float = 0f,
)

@Serializable
data class AnnotationStroke(
    val id: String,
    val tool: String,
    val color: String,
    val width: Float,
    val points: List<StrokePoint>,
    val anchor: StrokeAnchor? = null,
)

object AnnotationUrlNormalizer {
    fun normalize(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        val hashIndex = trimmed.indexOf('#')
        return if (hashIndex >= 0) {
            trimmed.substring(0, hashIndex).trimEnd()
        } else {
            trimmed
        }
    }
}

object AnnotationJson {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val strokeListSerializer = ListSerializer(AnnotationStroke.serializer())

    fun encodeStrokes(strokes: List<AnnotationStroke>): String =
        json.encodeToString(strokeListSerializer, strokes)

    fun decodeStrokes(raw: String): List<AnnotationStroke> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            json.decodeFromString(strokeListSerializer, raw)
        }.getOrDefault(emptyList())
    }

    fun encodeStroke(stroke: AnnotationStroke): String =
        json.encodeToString(AnnotationStroke.serializer(), stroke)

    fun decodeAnchor(raw: String): StrokeAnchor? {
        val trimmed = raw.trim()
        if (trimmed.isBlank() || trimmed == "null") return null
        return runCatching {
            json.decodeFromString(StrokeAnchor.serializer(), trimmed)
        }.getOrNull()
    }
}
