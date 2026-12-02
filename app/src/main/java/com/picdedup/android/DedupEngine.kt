package com.picdedup.android

import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

const val CHUNK_SIZE = 1024 * 1024
val IMAGE_EXTENSIONS = ".jpg .jpeg .jpe .png .gif .bmp .tif .tiff .webp .heic .heif .avif .ico".split(" ").toSet()
val VIDEO_EXTENSIONS = ".mp4 .m4v .mov .avi .mkv .wmv .webm .mpg .mpeg .mpe .3gp .3g2 .mts .m2ts .ts .vob .ogv .flv".split(" ").toSet()
private val MEDIA_EXTENSIONS = IMAGE_EXTENSIONS + VIDEO_EXTENSIONS
fun String.folded() = lowercase(Locale.ROOT)
fun isMedia(name: String) = ("." + name.substringAfterLast('.', "").folded()) in MEDIA_EXTENSIONS

data class MediaFile(
    val id: String,
    val parentId: String,
    val name: String,
    val path: String,
    val size: Long,
    val modified: Long,
    val mime: String,
    val deletable: Boolean = true,
    val identity: String? = null,
)
data class Folder(val id: String, val path: String)
data class Listing(val folders: List<Folder>, val files: List<MediaFile>, val errors: List<String> = emptyList())
data class DuplicateGroup(val digest: String, val files: List<MediaFile>) {
    val size: Long get() = files.first().size
    val redundantBytes: Long get() = size * (files.size - 1)
}
data class ScanResult(val groups: List<DuplicateGroup>, val mediaCount: Int, val errors: List<String>)
data class CleanupResult(val removed: List<String>, val errors: List<String>)
class ScanCancelled : Exception()
typealias Progress = (String, Int, Int) -> Unit

interface MediaStore {
    fun list(folder: Folder): Listing
    fun snapshot(file: MediaFile): MediaFile
    fun open(file: MediaFile): InputStream
}

fun defaultKept(group: DuplicateGroup): Set<String> {
    val pictureFolders = setOf("camera", "dcim", "pictures", "camera roll")
    val outside = group.files.filter { file ->
        file.path.replace('\\', '/').split('/').dropLast(1).none { it.folded() in pictureFolders }
    }
    return (outside.ifEmpty { listOf(group.files.first()) }).map { it.id }.toSet()
}

/** Session-only decisions. Unopened groups always retain every copy. */
class ReviewSession {
    val choices = mutableMapOf<String, Set<String>>()
    val reviewed = mutableSetOf<String>()
    fun kept(group: DuplicateGroup) = choices[group.digest] ?: group.files.map { it.id }.toSet()
    fun open(group: DuplicateGroup) { choices.getOrPut(group.digest) { defaultKept(group) } }
    fun toggle(group: DuplicateGroup, id: String, keep: Boolean): Boolean {
        require(group.files.any { it.id == id })
        val next = kept(group).toMutableSet()
        if (keep) next.add(id) else next.remove(id)
        if (next.isEmpty()) return false
        choices[group.digest] = next
        reviewed.remove(group.digest)
        return true
    }
    fun keepAll(group: DuplicateGroup) {
        choices[group.digest] = group.files.map { it.id }.toSet()
        reviewed.add(group.digest)
    }
    fun clear() { choices.clear(); reviewed.clear() }
}

class DedupEngine(private val store: MediaStore) {
    private fun checkCancel(cancel: AtomicBoolean) { if (cancel.get()) throw ScanCancelled() }
    private fun unchanged(file: MediaFile) {
        if (store.snapshot(file) != file) throw IOException("File changed since scanning: ${file.path}")
    }

    fun digest(file: MediaFile, cancel: AtomicBoolean = AtomicBoolean()): String {
        checkCancel(cancel)
        unchanged(file)
        val hash = MessageDigest.getInstance("SHA-256")
        var readBytes = 0L
        store.open(file).use { input ->
            val buffer = ByteArray(CHUNK_SIZE)
            while (true) {
                checkCancel(cancel)
                val count = input.read(buffer)
                if (count < 0) break
                if (count == 0) continue
                hash.update(buffer, 0, count)
                readBytes += count
            }
        }
        unchanged(file)
        if (readBytes != file.size) throw IOException("Size changed while reading: ${file.path}")
        return hash.digest().joinToString("") { "%02x".format(it) }
    }

    fun scan(root: Folder, cancel: AtomicBoolean, progress: Progress): ScanResult {
        val bySize = mutableMapOf<Long, MutableList<MediaFile>>()
        val visited = mutableSetOf<String>()
        val identities = mutableSetOf<String>()
        val pending = ArrayDeque<Folder>().apply { add(root) }
        val errors = mutableListOf<String>()
        var count = 0
        while (pending.isNotEmpty()) {
            checkCancel(cancel)
            val folder = pending.removeLast()
            if (!visited.add(folder.id)) continue
            try {
                val listing = store.list(folder)
                errors.addAll(listing.errors)
                pending.addAll(listing.folders)
                for (file in listing.files) {
                    checkCancel(cancel)
                    if (!isMedia(file.name) || !visited.add(file.id)) continue
                    if (file.identity != null && !identities.add(file.identity)) continue
                    bySize.getOrPut(file.size) { mutableListOf() }.add(file)
                    progress("Discovering media", ++count, 0)
                }
            } catch (e: ScanCancelled) { throw e }
            catch (e: Exception) { errors.add("${folder.path}: ${e.message}") }
        }
        val candidates = bySize.values.filter { it.size > 1 }.flatten()
        val byDigest = mutableMapOf<Pair<Long, String>, MutableList<MediaFile>>()
        candidates.forEachIndexed { index, file ->
            checkCancel(cancel)
            progress("Hashing ${file.name}", index, candidates.size)
            try {
                byDigest.getOrPut(file.size to digest(file, cancel)) { mutableListOf() }.add(file)
            } catch (e: ScanCancelled) { throw e }
            catch (e: Exception) { errors.add("${file.path}: ${e.message}") }
            progress("Checking exact duplicates", index + 1, candidates.size)
        }
        checkCancel(cancel)
        val groups = byDigest.filterValues { it.size > 1 }.map { (key, files) ->
            DuplicateGroup(key.second, files.sortedBy { it.path.folded() })
        }.sortedWith(compareByDescending<DuplicateGroup> { it.size }.thenBy { it.files.first().path.folded() })
        return ScanResult(groups, count, errors)
    }

    /** All copies are verified before any action; each pair is rechecked immediately before recycling. */
    fun recycle(group: DuplicateGroup, keptIds: Set<String>, trash: (MediaFile, String, () -> Unit) -> Unit,
                progress: Progress): CleanupResult {
        require(keptIds.isNotEmpty() && keptIds.all { id -> group.files.any { it.id == id } }) {
            "Select at least one existing copy to keep."
        }
        val kept = group.files.filter { it.id in keptIds }
        val unwanted = group.files.filter { it.id !in keptIds }
        if (unwanted.isEmpty()) return CleanupResult(emptyList(), emptyList())
        fun verify(file: MediaFile) {
            if (digest(file) != group.digest) throw IOException("Contents changed since scanning: ${file.path}")
        }
        try {
            if (unwanted.any { !it.deletable }) throw IOException("Provider does not support recycling these files.")
            group.files.forEachIndexed { i, file ->
                progress("Rechecking media before cleanup", i, group.files.size)
                verify(file)
            }
        } catch (e: Exception) { return CleanupResult(emptyList(), listOf("Nothing recycled: ${e.message}")) }
        val removed = mutableListOf<String>()
        val errors = mutableListOf<String>()
        unwanted.forEachIndexed { i, file ->
            if (errors.isNotEmpty()) return@forEachIndexed
            progress("Moving copies to Recycle Bin", i, unwanted.size)
            try {
                verify(kept.first())
                verify(file)
                // The adapter must invoke this again after backing up, immediately before deletion.
                trash(file, group.digest) { verify(kept.first()); verify(file) }
                removed.add(file.id)
            } catch (e: Exception) { errors.add("Stopped cleanup at ${file.path}: ${e.message}") }
        }
        return CleanupResult(removed, errors)
    }
}