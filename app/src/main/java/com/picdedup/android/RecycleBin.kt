package com.picdedup.android

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID

data class TrashEntry(val key: String, val original: MediaFile, val digest: String, val time: Long, val state: String)

/**
 * Durable write-ahead journal: original deletion is never attempted until a fully verified,
 * fsynced backup AND an atomic manifest exist. A crash can leave two copies, never zero.
 * Storage is deliberately outside cache and Android backup; app uninstall destroys this bin.
 */
class RecycleBin(private val context: Context, private val store: SafMediaStore,
                 rootDir: File = File(context.noBackupFilesDir, "recycle-bin")) {
    private val dir = rootDir.apply {
        if (!isDirectory && !mkdirs()) throw IOException("Cannot create Recycle Bin")
    }
    private fun syncDirectory(folder: File = dir) {
        val fd = Os.open(folder.path, OsConstants.O_RDONLY, 0)
        try { Os.fsync(fd) } finally { Os.close(fd) }
    }
    private fun payload(key: String) = File(dir, "$key.bin")
    private fun manifest(key: String) = AtomicFile(File(dir, "$key.json"))

    private fun write(entry: TrashEntry) {
        val f = entry.original
        val json = JSONObject().put("key", entry.key).put("digest", entry.digest).put("time", entry.time)
            .put("state", entry.state).put("id", f.id).put("parent", f.parentId).put("name", f.name)
            .put("path", f.path).put("size", f.size).put("modified", f.modified).put("mime", f.mime)
        val atomic = manifest(entry.key)
        val stream = atomic.startWrite()
        try {
            stream.write(json.toString().toByteArray(Charsets.UTF_8))
            // AtomicFile's internal sync helper can log failures instead of throwing; explicitly require success.
            stream.fd.sync()
            atomic.finishWrite(stream)
        }
        catch (e: Exception) { atomic.failWrite(stream); throw e }
        // fsync the directory too: file fsync alone does not make creation/rename durable after power loss.
        syncDirectory()
        dir.parentFile?.let { syncDirectory(it) }
    }

    fun entries(): List<TrashEntry> {
        val keys = dir.listFiles().orEmpty().filter { it.name.endsWith(".json") || it.name.endsWith(".json.bak") }
            .map { it.name.substringBefore(".json") }.distinct()
        return keys.map { key ->
            val j = JSONObject(manifest(key).openRead().bufferedReader().use { it.readText() })
            TrashEntry(key, MediaFile(j.getString("id"), j.getString("parent"), j.getString("name"), j.getString("path"),
                j.getLong("size"), j.getLong("modified"), j.getString("mime")), j.getString("digest"),
                j.getLong("time"), j.getString("state"))
        }.sortedByDescending { it.time }
    }

    private fun fileDigest(file: File): String {
        val hash = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(CHUNK_SIZE)
            while (true) { val n = input.read(buffer); if (n < 0) break; hash.update(buffer, 0, n) }
        }
        return hash.digest().joinToString("") { "%02x".format(it) }
    }

    fun recycle(file: MediaFile, expected: String, beforeDelete: () -> Unit) {
        if (StatFs(dir.path).availableBytes < file.size + 16L * 1024 * 1024) {
            throw IOException("Not enough internal storage for a recoverable backup. Nothing recycled.")
        }
        val entry = TrashEntry(UUID.randomUUID().toString(), file, expected, System.currentTimeMillis(), "staging")
        write(entry)
        val backup = payload(entry.key)
        // If this fails, original remains untouched and the journal exposes the interrupted operation.
        FileOutputStream(backup).use { output ->
            store.open(file).use { it.copyTo(output, CHUNK_SIZE) }
            output.fd.sync()
        }
        if (backup.length() != file.size || fileDigest(backup) != expected) throw IOException("Backup verification failed; original untouched.")
        write(entry.copy(state = "ready"))
        beforeDelete()
        store.delete(file)
        // The ready manifest is already a valid recovery record if a crash happens here.
        runCatching { write(entry.copy(state = "recycled")) }
    }

    fun restore(entry: TrashEntry): String {
        val backup = payload(entry.key)
        if (!backup.exists() || backup.length() != entry.original.size || fileDigest(backup) != entry.digest) {
            throw IOException("Backup is incomplete or changed. Original was not deleted during an incomplete backup.")
        }
        val parent = Folder(entry.original.parentId, entry.original.path.substringBeforeLast('/'))
        val sameName = store.list(parent).files.firstOrNull { it.name == entry.original.name }
        if (sameName != null && DedupEngine(store).digest(sameName) == entry.digest) {
            remove(entry)
            return "Original already exists: ${entry.original.path}"
        }
        // Never overwrite an existing file. Providers may also append a conflict suffix.
        val name = if (sameName == null) entry.original.name else {
            val base = entry.original.name.substringBeforeLast('.', entry.original.name)
            val ext = entry.original.name.substringAfterLast('.', "")
            "$base (restored ${System.currentTimeMillis()})" + if (ext.isEmpty()) "" else ".$ext"
        }
        val uri = store.create(parent.id, entry.original.mime, name)
        val fd = context.contentResolver.openFileDescriptor(uri, "w")
            ?: throw IOException("Cannot write restored file; backup retained.")
        ParcelFileDescriptor.AutoCloseOutputStream(fd).use { out ->
            FileInputStream(backup).use { it.copyTo(out, CHUNK_SIZE) }
            out.flush()
            // Unsupported durable writes are not silently accepted: retain the backup and report failure.
            out.fd.sync()
        }
        val restored = store.snapshot(entry.original.copy(id = uri.toString(), name = name,
            path = "${parent.path}/$name", identity = null))
        if (DedupEngine(store).digest(restored) != entry.digest) throw IOException("Restoration verification failed; backup retained.")
        remove(entry)
        return "Restored: ${restored.path}"
    }

    private fun remove(entry: TrashEntry) {
        val backup = payload(entry.key)
        if (backup.exists() && !backup.delete()) throw IOException("Cannot remove backup from Recycle Bin")
        manifest(entry.key).delete()
        syncDirectory()
    }

    /** Only called after a separate, explicit permanent-deletion confirmation. */
    fun empty() {
        // Parse manifests first; corrupt journals stop the operation instead of silently hiding recovery data.
        entries().forEach { remove(it) }
    }
}