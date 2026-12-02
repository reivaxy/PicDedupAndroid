package com.picdedup.android

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** Retained across Activity recreation; contains no Activity reference when detached. */
class AppController(private val app: Application) {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val previews = Executors.newFixedThreadPool(2)
    private val cancel = AtomicBoolean()
    private val previewToken = AtomicLong()
    val store = SafMediaStore(app.contentResolver)
    private val engine = DedupEngine(store)
    private val bin by lazy { RecycleBin(app, store) }
    val review = ReviewSession()
    var observer: (() -> Unit)? = null
    var folderUri: Uri? = app.getSharedPreferences("settings", 0).getString("folder", null)?.let { Uri.parse(it) }
        private set
    var groups = listOf<DuplicateGroup>(); private set
    var selected = -1; private set
    var mediaCount = 0; private set
    var removedCount = 0; private set
    var busy = false; private set
    var scanning = false; private set
    var message = "Choose a folder to find exact duplicate photos and videos."; private set
    var progress = 0; private set
    var total = 0; private set
    var errors = listOf<String>(); private set
    var selectedFile: MediaFile? = null; private set
    var preview: Bitmap? = null; private set
    var previewMessage = "Select a copy to preview it."; private set
    var trashEntries = listOf<TrashEntry>(); private set
    var showTrash = false; private set
    private var progressTime = 0L
    private fun notifyUi() { observer?.invoke() }

    private val report: Progress = { text, done, max ->
        val now = System.nanoTime()
        if (now - progressTime > 100_000_000L || (max > 0 && done == max)) {
            progressTime = now
            main.post { message = text; progress = done; total = max; notifyUi() }
        }
    }

    fun folderChosen(uri: Uri) {
        if (busy) return
        SafMediaStore.root(uri) // Reject remote providers before persisting any state.
        folderUri = uri
        app.getSharedPreferences("settings", 0).edit().putString("folder", uri.toString()).apply()
        resetResults()
        message = "Folder selected. Tap Scan media."
        notifyUi()
    }

    private fun resetResults() {
        groups = emptyList(); selected = -1; mediaCount = 0; removedCount = 0; errors = emptyList()
        review.clear(); selectedFile = null; preview = null; previewToken.incrementAndGet()
        previewMessage = "Select a copy to preview it."
    }

    fun scan() {
        if (busy || folderUri == null) return
        val root = try { SafMediaStore.root(folderUri!!) } catch (e: Exception) { message = e.message ?: "Invalid folder"; notifyUi(); return }
        resetResults(); busy = true; scanning = true; showTrash = false
        cancel.set(false); progress = 0; total = 0; message = "Discovering media"; notifyUi()
        worker.execute {
            try {
                val result = engine.scan(root, cancel, report)
                main.post {
                    groups = result.groups; mediaCount = result.mediaCount; errors = result.errors
                    finish("Scan complete${if (errors.isEmpty()) "" else " • ${errors.size} warnings"}")
                    if (groups.isNotEmpty()) select(0)
                }
            } catch (_: ScanCancelled) { main.post { finish("Scan cancelled. No files changed.") } }
            catch (e: Exception) { main.post { errors = listOf(e.message ?: "Scan failed"); finish("Scan failed. Check folder access.") } }
        }
    }

    fun cancelScan() { if (scanning) { cancel.set(true); message = "Cancelling…"; notifyUi() } }
    private fun finish(text: String) { busy = false; scanning = false; message = text; total = 0; progress = 0; notifyUi() }

    fun select(index: Int) {
        if (busy || index !in groups.indices) return
        selected = index
        review.open(groups[index])
        selectedFile = null; preview = null; previewToken.incrementAndGet()
        notifyUi()
        previewFile(groups[index].files.first())
    }

    fun toggle(file: MediaFile, keep: Boolean) {
        if (busy || selected !in groups.indices) return
        if (!review.toggle(groups[selected], file.id, keep)) message = "At least one copy must remain checked."
        notifyUi()
    }

    fun keepAll() {
        if (busy || selected !in groups.indices) return
        review.keepAll(groups[selected])
        if (selected < groups.lastIndex) select(selected + 1) else { message = "Group marked reviewed."; notifyUi() }
    }

    fun previewFile(file: MediaFile) {
        if (busy) return
        selectedFile = file; preview = null; previewMessage = "Loading preview…"
        val token = previewToken.incrementAndGet()
        notifyUi()
        previews.execute {
            if (token != previewToken.get()) return@execute
            try {
                val bitmap = PreviewLoader(app).load(file)
                main.post {
                    if (token == previewToken.get()) { preview = bitmap; previewMessage = ""; notifyUi() }
                }
            } catch (e: Exception) {
                main.post { if (token == previewToken.get()) { previewMessage = e.message ?: "Preview unavailable"; notifyUi() } }
            } catch (_: OutOfMemoryError) {
                main.post { if (token == previewToken.get()) { previewMessage = "Not enough memory for preview. Exact matching still works."; notifyUi() } }
            }
        }
    }

    fun selections(all: Boolean): List<Pair<DuplicateGroup, Set<String>>> =
        (if (all) groups else listOfNotNull(groups.getOrNull(selected))).map { it to review.kept(it) }
            .filter { (group, kept) -> group.files.any { it.id !in kept } }

    fun cleanup(all: Boolean) {
        if (busy) return
        val selections = selections(all)
        if (selections.isEmpty()) return
        busy = true; errors = emptyList(); previewToken.incrementAndGet(); message = "Rechecking media before cleanup"; notifyUi()
        worker.execute {
            val removed = mutableSetOf<String>()
            val problems = mutableListOf<String>()
            val completed = mutableSetOf<String>()
            try {
                for ((group, kept) in selections) {
                    val result = engine.recycle(group, kept, bin::recycle, report)
                    removed.addAll(result.removed); problems.addAll(result.errors)
                    if (result.errors.isNotEmpty()) break
                    completed.add(group.digest)
                }
            } catch (e: Exception) { problems.add(e.message ?: "Cleanup failed") }
            main.post {
                removedCount += removed.size
                groups = groups.mapNotNull { group ->
                    val files = group.files.filter { it.id !in removed }
                    if (files.size < 2) null else group.copy(files = files)
                }
                review.choices.replaceAll { _, ids -> ids - removed }
                review.reviewed.addAll(completed)
                errors = problems
                selected = selected.coerceAtMost(groups.lastIndex)
                selectedFile = null; preview = null
                finish("${removed.size} copies recycled across ${completed.size} completed groups${if (problems.isEmpty()) "" else " • Stopped on error"}.")
                if (selected >= 0) select(selected)
            }
        }
    }

    fun openBin() {
        if (busy) return
        busy = true; message = "Reading Recycle Bin…"; notifyUi()
        worker.execute {
            try {
                val entries = bin.entries()
                main.post { trashEntries = entries; showTrash = true; finish("${entries.size} recoverable / interrupted entries") }
            } catch (e: Exception) { main.post { errors = listOf(e.message ?: "Cannot read bin"); finish("Recycle Bin could not be read. Backups have not been changed.") } }
        }
    }

    fun closeBin() { if (!busy) { showTrash = false; notifyUi() } }

    fun restore(entry: TrashEntry) {
        if (busy) return
        busy = true; message = "Restoring ${entry.original.name}…"; notifyUi()
        worker.execute {
            try {
                val text = bin.restore(entry)
                val remaining = bin.entries()
                main.post {
                    trashEntries = remaining
                    // Results are invalid after restoration; require a fresh scan.
                    resetResults(); finish("$text. Rescan to update duplicates.")
                }
            } catch (e: Exception) { main.post { errors = listOf(e.message ?: "Restore failed"); finish("Restore failed; backup retained. Re-select the original folder if access was revoked.") } }
        }
    }

    fun emptyBin() {
        if (busy) return
        busy = true; message = "Emptying Recycle Bin…"; notifyUi()
        worker.execute {
            try { bin.empty(); main.post { trashEntries = emptyList(); finish("Recycle Bin emptied.") } }
            catch (e: Exception) { main.post { errors = listOf(e.message ?: "Cannot empty bin"); finish("Stopped emptying Recycle Bin.") } }
        }
    }

    fun close() { observer = null; cancel.set(true); previewToken.incrementAndGet(); previews.shutdown(); worker.shutdown() }
}