package com.example.pocketscanner.export

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.pocketscanner.data.PageStore
import java.io.File

/** Sharing and exporting. Shared files are always copies in cache/exports/, never the library itself. */
class ShareHelper(private val context: Context, private val store: PageStore) {

    companion object {
        /** Document name made safe for use as a file name. */
        fun sanitize(name: String): String {
            val cleaned = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trim('.')
            return cleaned.take(80).ifEmpty { "Scan" }
        }

        fun pdfName(docName: String) = sanitize(docName) + ".pdf"
        fun jpgName(docName: String, pageNumber: Int) = "${sanitize(docName)} - p$pageNumber.jpg"
    }

    fun makePdf(docName: String, pageFiles: List<File>, quality: PdfQuality): File {
        val f = store.newExportFile(pdfName(docName))
        f.outputStream().use { PdfExporter.write(pageFiles, quality, it) }
        return f
    }

    fun makeJpgs(docName: String, pageFiles: List<File>): List<File> =
        pageFiles.mapIndexed { i, src ->
            store.newExportFile(jpgName(docName, i + 1)).also { src.copyTo(it, overwrite = true) }
        }

    private fun uriFor(f: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.files", f)

    fun chooserFor(files: List<File>, mime: String, title: String): Intent {
        val uris = ArrayList(files.map(::uriFor))
        val send = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        }
        send.type = mime
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return Intent.createChooser(send, title).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    /** Copies [src] into a SAF document the user picked (CreateDocument). */
    fun copyTo(src: File, dest: Uri) {
        context.contentResolver.openOutputStream(dest)?.use { out -> src.inputStream().use { it.copyTo(out) } }
            ?: throw java.io.IOException("Cannot open destination")
    }

    /** Saves JPEGs to Photos via MediaStore (API 29+, no permission needed). */
    fun saveToPhotos(docName: String, pageFiles: List<File>): Int {
        var n = 0
        pageFiles.forEachIndexed { i, src ->
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, jpgName(docName, i + 1))
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/PocketScanner")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@forEachIndexed
            resolver.openOutputStream(uri)?.use { out -> src.inputStream().use { it.copyTo(out) } }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            }
            n++
        }
        return n
    }

    /** API 26-28 fallback: write JPEGs into a folder picked with OpenDocumentTree. */
    fun saveToFolder(treeUri: Uri, docName: String, pageFiles: List<File>): Int {
        val resolver = context.contentResolver
        val parent = DocumentsContract.buildDocumentUriUsingTree(
            treeUri, DocumentsContract.getTreeDocumentId(treeUri),
        )
        var n = 0
        pageFiles.forEachIndexed { i, src ->
            val doc = DocumentsContract.createDocument(resolver, parent, "image/jpeg", jpgName(docName, i + 1)) ?: return@forEachIndexed
            resolver.openOutputStream(doc)?.use { out -> src.inputStream().use { it.copyTo(out) } }
            n++
        }
        return n
    }
}
