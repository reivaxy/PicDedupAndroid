package com.picdedup.android

import android.database.Cursor
import android.database.MatrixCursor
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import java.io.File
import java.io.FileNotFoundException

/** Test APK only. All operations are confined to its own fixture directory. */
class TestDocumentsProvider : DocumentsProvider() {
    private val dir get() = File(context!!.filesDir, "fixtures").apply { mkdirs() }
    private var refuseDelete = false
    private var refuseRead = false
    override fun onCreate() = true
    private val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
        Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS)
    private fun file(id: String): File {
        require(!id.contains('/') && !id.contains('\\') && id != "." && id != "..")
        return if (id == "root") dir else File(dir, id)
    }
    private fun add(cursor: MatrixCursor, id: String) {
        val f = file(id)
        val values = mapOf<String, Any>(Document.COLUMN_DOCUMENT_ID to id, Document.COLUMN_DISPLAY_NAME to f.name,
            Document.COLUMN_MIME_TYPE to if (id == "root") Document.MIME_TYPE_DIR else "image/jpeg",
            Document.COLUMN_SIZE to f.length(), Document.COLUMN_LAST_MODIFIED to f.lastModified(),
            Document.COLUMN_FLAGS to if (id == "root") Document.FLAG_DIR_SUPPORTS_CREATE else (Document.FLAG_SUPPORTS_DELETE or Document.FLAG_SUPPORTS_WRITE))
        cursor.addRow(cursor.columnNames.map { values[it] }.toTypedArray())
    }
    override fun queryRoots(projection: Array<out String>?): Cursor {
        val c = MatrixCursor(projection ?: arrayOf(Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE, Root.COLUMN_FLAGS))
        val values = mapOf<String, Any>(Root.COLUMN_ROOT_ID to "root", Root.COLUMN_DOCUMENT_ID to "root",
            Root.COLUMN_TITLE to "PicDedup test fixtures", Root.COLUMN_FLAGS to Root.FLAG_SUPPORTS_CREATE)
        c.addRow(c.columnNames.map { values[it] }.toTypedArray()); return c
    }
    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val c = MatrixCursor(projection ?: columns)
        if (file(documentId).exists()) add(c, documentId)
        return c
    }
    override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?): Cursor {
        val c = MatrixCursor(projection ?: columns)
        file(parentDocumentId).listFiles().orEmpty().sortedBy { it.name }.forEach { add(c, it.name) }
        return c
    }
    override fun isChildDocument(parentDocumentId: String, documentId: String) = parentDocumentId == "root" && documentId != "root"
    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        if (refuseRead && mode == "r") throw FileNotFoundException("Injected read failure")
        return ParcelFileDescriptor.open(file(documentId), ParcelFileDescriptor.parseMode(mode))
    }
    override fun deleteDocument(documentId: String) {
        if (refuseDelete) throw FileNotFoundException("Injected delete failure")
        if (!file(documentId).delete()) throw FileNotFoundException("Cannot delete fixture")
    }
    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
        require(parentDocumentId == "root")
        var name = displayName; var suffix = 1
        while (file(name).exists()) name = "${displayName.substringBeforeLast('.')} (${suffix++}).jpg"
        file(name).writeBytes(byteArrayOf()); return name
    }
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        when (method) {
            "fixture_reset" -> { dir.listFiles().orEmpty().forEach { it.delete() }; refuseDelete = false; refuseRead = false
                listOf("a.jpg", "b.jpg", "c.jpg").forEach { file(it).writeText("identical-media-bytes") } }
            "fixture_refuse_delete" -> refuseDelete = true
            "fixture_refuse_read" -> refuseRead = true
            "fixture_allow_read" -> refuseRead = false
            "fixture_change" -> file(arg!!).writeText("different-file-bytes")
            else -> return super.call(method, arg, extras)
        }
        return Bundle()
    }
}