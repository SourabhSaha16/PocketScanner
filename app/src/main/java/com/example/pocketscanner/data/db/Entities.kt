package com.example.pocketscanner.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity
data class DocumentEntity(
    @PrimaryKey val id: String,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
    /** True while a scan session is unfinished (not yet saved from Review). */
    val isDraft: Boolean = false,
)

@Entity(
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["docId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("docId")],
)
data class PageEntity(
    @PrimaryKey val id: String,
    val docId: String,
    /** 0-based order within the document. */
    val position: Int,
    /** "x0,y0,x1,y1,x2,y2,x3,y3" normalized to the original image, TL,TR,BR,BL. */
    val quad: String,
    /** 0, 90, 180 or 270. */
    val rotation: Int,
    /** MAGIC | GRAY | BW | ORIGINAL */
    val filter: String,
    /** 0..100 */
    val strength: Int,
    /** Processed size in px (0 until the first render finishes). */
    val width: Int,
    val height: Int,
    /** 0 = not rendered yet; bumped on every re-render to bust thumbnail caches. */
    val version: Int,
)

/** A document row plus what the Library grid needs, in one query. */
data class DocumentSummary(
    val id: String,
    val name: String,
    val updatedAt: Long,
    val pageCount: Int,
    val firstPageId: String?,
    val firstPageVersion: Int?,
)
