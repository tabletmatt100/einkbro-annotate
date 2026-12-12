package info.plateaukao.einkbro.database

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "page_annotations")
data class PageAnnotation(
    @PrimaryKey val url: String,
    val strokesJson: String,
    val updatedAt: Long = System.currentTimeMillis(),
)
