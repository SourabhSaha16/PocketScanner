package com.example.pocketscanner

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.pocketscanner.data.db.DocumentEntity
import com.example.pocketscanner.data.db.PageEntity
import com.example.pocketscanner.data.db.ScanDatabase
import com.example.pocketscanner.export.PdfExporter
import com.example.pocketscanner.export.PdfQuality
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class DataAndExportInstrumentedTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test fun pdfExportKeepsPageCountAndAspectRatios() {
        val dir = File(context.cacheDir, "pdftest").also { it.mkdirs() }
        val sizes = listOf(900 to 1200, 1200 to 900, 1000 to 1000)
        val files = sizes.mapIndexed { i, (w, h) ->
            File(dir, "p$i.jpg").also { f ->
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFFFFFFF.toInt()) }
                f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            }
        }
        val pdf = File(dir, "out.pdf")
        pdf.outputStream().use { PdfExporter.write(files, PdfQuality.STANDARD, it) }

        ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { r ->
                assertEquals(3, r.pageCount)
                sizes.forEachIndexed { i, (w, h) ->
                    r.openPage(i).use { page ->
                        assertEquals(595, page.width)
                        assertEquals(h.toDouble() / w, page.height / 595.0, 0.01)
                    }
                }
            }
        }
    }

    @Test fun pageStoreWritesAtomicallyAndDecodesDownscaled() {
        val store = com.example.pocketscanner.data.PageStore(context)
        val docId = "store-test"
        try {
            val big = Bitmap.createBitmap(4000, 3000, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF336699.toInt()) }
            val f = store.orig(docId, "p1")
            store.saveJpeg(big, f, 80)
            assertEquals(true, f.exists())
            assertEquals(false, File(f.parentFile, f.name + ".tmp").exists())

            val small = store.decodeSampled(f, 3000)!!
            assertEquals(3000, maxOf(small.width, small.height))
            assertEquals(4.0 / 3.0, small.width.toDouble() / small.height, 0.01)
            assertEquals(null, store.decodeSampled(File(f.parentFile, "missing.jpg"), 3000))
        } finally {
            store.deleteDoc(docId)
        }
    }

    @Test fun deletingADocumentCascadesToItsPages() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, ScanDatabase::class.java).allowMainThreadQueries().build()
        try {
            val dao = db.dao()
            dao.insertDocument(DocumentEntity("d1", "Doc", 1, 1))
            for (i in 0..2) dao.insertPage(PageEntity("p$i", "d1", i, "0,0,1,0,1,1,0,1", 0, "MAGIC", 50, 0, 0, 0))
            assertEquals(3, dao.pages("d1").size)
            assertEquals(3, dao.observeDocuments().first().single().pageCount)

            dao.setPosition("p0", 2); dao.setPosition("p2", 0)
            assertEquals(listOf("p2", "p1", "p0"), dao.pages("d1").map { it.id })

            dao.deleteDocument("d1")
            assertEquals(0, dao.pages("d1").size)
            assertNull(dao.page("p1"))
        } finally {
            db.close()
        }
    }

    @Test fun draftsAreHiddenFromTheLibrary() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, ScanDatabase::class.java).allowMainThreadQueries().build()
        try {
            val dao = db.dao()
            dao.insertDocument(DocumentEntity("saved", "Saved", 1, 1, isDraft = false))
            dao.insertDocument(DocumentEntity("draft", "Draft", 2, 2, isDraft = true))
            assertEquals(listOf("saved"), dao.observeDocuments().first().map { it.id })
            assertEquals("draft", dao.observeDraft().first()?.id)
        } finally {
            db.close()
        }
    }
}
