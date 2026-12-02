package com.picdedup.android

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.system.Os
import android.system.OsConstants
import java.io.IOException
import java.io.InputStream

/** Local document providers only: cloud-only files must be downloaded before scanning. */
class SafMediaStore(private val resolver: ContentResolver) : MediaStore {
    companion object {
        val LOCAL_AUTHORITIES = setOf("com.android.externalstorage.documents", "com.android.providers.downloads.documents",
            "com.android.providers.media.documents")
        private val PROJECTION = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_FLAGS)
        fun root(tree: Uri): Folder {
            require(tree.authority in LOCAL_AUTHORITIES) { "Choose a local device or SD-card folder. Download cloud files first." }
            val id = DocumentsContract.getTreeDocumentId(tree)
            return Folder(DocumentsContract.buildDocumentUriUsingTree(tree, id).toString(), id.replace(':', '/'))
        }
    }

    override fun list(folder: Folder): Listing {
        val parent = Uri.parse(folder.id)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(parent, DocumentsContract.getDocumentId(parent))
        val folders = mutableListOf<Folder>()
        val files = mutableListOf<MediaFile>()
        val errors = mutableListOf<String>()
        val cursor = resolver.query(children, PROJECTION, null, null, null) ?: throw IOException("Cannot read ${folder.path}")
        cursor.use {
            while (it.moveToNext()) {
                val name = it.getString(1) ?: continue
                val mime = it.getString(2) ?: "application/octet-stream"
                val uri = DocumentsContract.buildDocumentUriUsingTree(parent, it.getString(0))
                val path = "${folder.path}/$name"
                val flags = it.getInt(5)
                if (flags and DocumentsContract.Document.FLAG_VIRTUAL_DOCUMENT != 0) continue
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    folders.add(Folder(uri.toString(), path))
                } else if (isMedia(name)) {
                    try {
                        if (it.isNull(3) || it.getLong(3) < 0) throw IOException("Unknown file size; download this file first.")
                        files.add(MediaFile(uri.toString(), folder.id, name, path, it.getLong(3),
                            if (it.isNull(4)) 0 else it.getLong(4), mime,
                            flags and DocumentsContract.Document.FLAG_SUPPORTS_DELETE != 0, physicalIdentity(uri)))
                    } catch (e: Exception) { errors.add("$path: ${e.message}") }
                }
            }
        }
        return Listing(folders, files, errors)
    }

    private fun physicalIdentity(uri: Uri): String? {
        resolver.openFileDescriptor(uri, "r")?.use { fd ->
            val stat = Os.fstat(fd.fileDescriptor)
            // Pipe-backed providers do not expose a physical identity. Do not mistake pipes for hard links.
            if (OsConstants.S_ISREG(stat.st_mode) && stat.st_ino != 0L) return "${stat.st_dev}:${stat.st_ino}"
        } ?: throw IOException("Cannot open $uri")
        return null
    }

    override fun snapshot(file: MediaFile): MediaFile {
        val uri = Uri.parse(file.id)
        val cursor = resolver.query(uri, PROJECTION, null, null, null) ?: throw IOException("Cannot read ${file.path}")
        cursor.use {
            if (!it.moveToFirst()) throw IOException("File no longer exists: ${file.path}")
            if (it.isNull(3)) throw IOException("Unknown file size: ${file.path}")
            return file.copy(name = it.getString(1), mime = it.getString(2), size = it.getLong(3),
                modified = if (it.isNull(4)) 0 else it.getLong(4),
                deletable = it.getInt(5) and DocumentsContract.Document.FLAG_SUPPORTS_DELETE != 0,
                identity = physicalIdentity(uri))
        }
    }

    override fun open(file: MediaFile): InputStream = resolver.openInputStream(Uri.parse(file.id))
        ?: throw IOException("Cannot open ${file.path}")

    fun delete(file: MediaFile) {
        if (!DocumentsContract.deleteDocument(resolver, Uri.parse(file.id))) throw IOException("Provider refused to recycle ${file.path}")
    }

    fun create(parent: String, mime: String, name: String): Uri =
        DocumentsContract.createDocument(resolver, Uri.parse(parent), mime, name)
            ?: throw IOException("Provider cannot restore to the original folder.")
}