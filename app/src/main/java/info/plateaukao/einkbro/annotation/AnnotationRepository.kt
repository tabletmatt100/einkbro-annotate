package info.plateaukao.einkbro.annotation

import info.plateaukao.einkbro.database.PageAnnotation
import info.plateaukao.einkbro.database.PageAnnotationDao

class AnnotationRepository(
    private val dao: PageAnnotationDao,
) {
    suspend fun loadStrokes(url: String): List<AnnotationStroke> {
        val key = AnnotationUrlNormalizer.normalize(url)
        if (key.isEmpty()) return emptyList()
        val row = dao.getByUrl(key) ?: return emptyList()
        return AnnotationJson.decodeStrokes(row.strokesJson)
    }

    suspend fun saveStrokes(url: String, strokes: List<AnnotationStroke>) {
        val key = AnnotationUrlNormalizer.normalize(url)
        if (key.isEmpty()) return
        if (strokes.isEmpty()) {
            dao.deleteByUrl(key)
        } else {
            dao.upsert(
                PageAnnotation(
                    url = key,
                    strokesJson = AnnotationJson.encodeStrokes(strokes),
                    updatedAt = System.currentTimeMillis(),
                )
            )
        }
    }

    suspend fun addStroke(url: String, stroke: AnnotationStroke): List<AnnotationStroke> {
        val updated = loadStrokes(url) + stroke
        saveStrokes(url, updated)
        return updated
    }

    suspend fun removeStroke(url: String, strokeId: String): List<AnnotationStroke> =
        removeStrokes(url, setOf(strokeId))

    suspend fun removeStrokes(url: String, strokeIds: Set<String>): List<AnnotationStroke> {
        val existing = loadStrokes(url)
        if (strokeIds.isEmpty()) return existing
        val updated = existing.filterNot { it.id in strokeIds }
        saveStrokes(url, updated)
        return updated
    }

    suspend fun clearPage(url: String) {
        val key = AnnotationUrlNormalizer.normalize(url)
        if (key.isEmpty()) return
        dao.deleteByUrl(key)
    }
}
