package com.picdedup.android

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean

class DedupEngineTest {
    private class FakeStore : MediaStore {
        val files = mutableListOf<MediaFile>()
        val contents = mutableMapOf<String, ByteArray>()
        var openCount = 0
        var onOpen: ((MediaFile) -> Unit)? = null
        var onSnapshot: ((MediaFile) -> Unit)? = null
        fun add(path: String, bytes: String, identity: String? = null): MediaFile {
            val id = "id-${files.size}"
            val file = MediaFile(id, path.substringBeforeLast('/'), path.substringAfterLast('/'), path,
                bytes.toByteArray().size.toLong(), 100, "image/jpeg", identity = identity)
            files.add(file); contents[id] = bytes.toByteArray()
            return file
        }
        override fun list(folder: Folder) = Listing(emptyList(), files.toList())
        override fun snapshot(file: MediaFile): MediaFile {
            onSnapshot?.invoke(file)
            return files.find { it.id == file.id } ?: throw IOException("Missing file")
        }
        override fun open(file: MediaFile): InputStream {
            openCount++; onOpen?.invoke(file)
            return ByteArrayInputStream(contents[file.id] ?: throw IOException("Missing contents"))
        }
    }
    private fun scan(store: FakeStore) = DedupEngine(store).scan(Folder("root", "root"), AtomicBoolean()) { _, _, _ -> }

    @Test fun findsExactMatchesNotSimilarLookingOrSameSize() {
        val s = FakeStore()
        s.add("Albums/a.JPG", "abcd"); s.add("DCIM/a.png", "abcd")
        s.add("other/b.jpg", "abce"); s.add("other/notes.txt", "abcd")
        val result = scan(s)
        assertEquals(3, result.mediaCount); assertEquals(1, result.groups.size)
        assertEquals(2, result.groups.single().files.size)
        assertEquals(64, result.groups.single().digest.length)
    }

    @Test fun onlyHashesSizeCandidates() {
        val s = FakeStore(); s.add("a.jpg", "a"); s.add("b.jpg", "bb")
        assertTrue(scan(s).groups.isEmpty()); assertEquals(0, s.openCount)
    }

    @Test fun groupsEmptyFiles() {
        val s = FakeStore(); s.add("a.jpg", ""); s.add("b.mp4", "")
        assertEquals(0L, scan(s).groups.single().size)
    }

    @Test fun hardLinksAreOnePhysicalFile() {
        val s = FakeStore(); s.add("a.jpg", "same", "device:inode"); s.add("b.jpg", "same", "device:inode")
        val result = scan(s); assertEquals(1, result.mediaCount); assertTrue(result.groups.isEmpty())
    }

    @Test fun sortsByDescendingSizeThenPath() {
        val s = FakeStore()
        s.add("z.jpg", "small"); s.add("y.jpg", "small"); s.add("b.mp4", "large-content"); s.add("A.mp4", "large-content")
        val groups = scan(s).groups
        assertEquals("A.mp4", groups.first().files.first().path)
        assertEquals("y.jpg", groups.last().files.first().path)
    }

    @Test(expected = ScanCancelled::class) fun cancellationLeavesFilesUntouched() {
        val s = FakeStore(); s.add("a.jpg", "same"); s.add("b.jpg", "same")
        DedupEngine(s).scan(Folder("root", "root"), AtomicBoolean(true)) { _, _, _ -> }
    }

    @Test fun detectsMetadataChangesWhileReading() {
        val s = FakeStore(); val f = s.add("a.jpg", "same")
        s.onOpen = { s.files[0] = f.copy(modified = 200) }
        try { DedupEngine(s).digest(f); fail("Must reject changed file") } catch (_: IOException) { }
    }

    @Test fun detectsTruncatedStreamEvenWithUnchangedMetadata() {
        val s = FakeStore(); val f = s.add("a.jpg", "same")
        s.contents[f.id] = byteArrayOf(1)
        try { DedupEngine(s).digest(f); fail("Must reject changed size") } catch (_: IOException) { }
    }

    @Test fun preflightDetectsSameSizeContentChangeWithRestoredTimestamp() {
        val s = FakeStore(); val a = s.add("a.jpg", "same"); val b = s.add("b.jpg", "same")
        val group = scan(s).groups.single(); s.contents[b.id] = "diff".toByteArray()
        val removed = mutableListOf<String>()
        val result = DedupEngine(s).recycle(group, setOf(a.id), { f, _, _ -> removed.add(f.id) }) { _, _, _ -> }
        assertTrue(removed.isEmpty()); assertTrue(result.errors.single().contains("Nothing recycled"))
    }

    @Test fun rechecksKeptCopyAfterBackupBeforeRemoval() {
        val s = FakeStore(); val a = s.add("a.jpg", "same"); s.add("b.jpg", "same")
        val group = scan(s).groups.single(); var removed = false
        val result = DedupEngine(s).recycle(group, setOf(a.id), { _, _, before ->
            s.contents[a.id] = "diff".toByteArray(); before(); removed = true
        }) { _, _, _ -> }
        assertFalse(removed); assertEquals(1, result.errors.size)
    }

    @Test fun partialCleanupStopsOnFirstErrorAndReportsRemovedCopies() {
        val s = FakeStore(); val a = s.add("a.jpg", "same"); val b = s.add("b.jpg", "same"); s.add("c.jpg", "same"); s.add("d.jpg", "same")
        val group = scan(s).groups.single(); var calls = 0
        val result = DedupEngine(s).recycle(group, setOf(a.id), { _, _, before ->
            before(); if (++calls == 2) throw IOException("Provider failed")
        }) { _, _, _ -> }
        assertEquals(listOf(b.id), result.removed); assertEquals(2, calls); assertEquals(1, result.errors.size)
    }

    @Test(expected = IllegalArgumentException::class) fun cannotRecycleEveryCopy() {
        val s = FakeStore(); s.add("a.jpg", "same"); s.add("b.jpg", "same")
        DedupEngine(s).recycle(scan(s).groups.single(), emptySet(), { _, _, _ -> }) { _, _, _ -> }
    }

    @Test fun readOnlyCopiesAbortGroupBeforeAnyAction() {
        val s = FakeStore(); val a = s.add("a.jpg", "same"); val b = s.add("b.jpg", "same")
        s.files[1] = b.copy(deletable = false)
        var called = false
        val result = DedupEngine(s).recycle(scan(s).groups.single(), setOf(a.id), { _, _, _ -> called = true }) { _, _, _ -> }
        assertFalse(called); assertEquals(1, result.errors.size)
    }

    @Test fun pictureFolderDefaultsKeepEveryOutsideCopy() {
        val s = FakeStore(); val album = s.add("Albums/a.jpg", "same"); val backup = s.add("Backup/a.jpg", "same")
        s.add("dCiM/Camera/a.jpg", "same"); s.add("Pictures/a.jpg", "same"); s.add("Camera Roll/a.jpg", "same")
        assertEquals(setOf(album.id, backup.id), defaultKept(scan(s).groups.single()))
    }

    @Test fun allPictureFolderGroupKeepsFirstSortedCopy() {
        val s = FakeStore(); s.add("Pictures/z.jpg", "same"); val first = s.add("Camera/a.jpg", "same")
        assertEquals(setOf(first.id), defaultKept(scan(s).groups.single()))
    }

    @Test fun unopenedGroupsKeepAllAndDefaultsApplyOnlyOnce() {
        val s = FakeStore(); val album = s.add("Albums/a.jpg", "same"); val camera = s.add("Camera/a.jpg", "same")
        val group = scan(s).groups.single(); val review = ReviewSession()
        assertEquals(setOf(album.id, camera.id), review.kept(group))
        review.open(group); assertEquals(setOf(album.id), review.kept(group))
        review.toggle(group, camera.id, true); review.open(group)
        assertEquals(setOf(album.id, camera.id), review.kept(group))
        assertTrue(review.toggle(group, album.id, false)); assertFalse(review.toggle(group, camera.id, false))
        assertEquals(setOf(camera.id), review.kept(group))
    }

    @Test fun keepAllMarksReviewedAndChangingChoiceUnmarksIt() {
        val s = FakeStore(); val a = s.add("a.jpg", "same"); s.add("b.jpg", "same")
        val group = scan(s).groups.single(); val r = ReviewSession()
        r.keepAll(group); assertTrue(group.digest in r.reviewed)
        r.toggle(group, a.id, false); assertFalse(group.digest in r.reviewed)
    }

    @Test fun recognizesAllOriginalFormatsCaseInsensitively() {
        (IMAGE_EXTENSIONS + VIDEO_EXTENSIONS).forEach { assertTrue(isMedia("file${it.uppercase()}")) }
        assertFalse(isMedia("text.txt")); assertFalse(isMedia("file"))
    }

    @Test fun discoveryErrorsAreReported() {
        val store = object : MediaStore {
            override fun list(folder: Folder): Listing = throw IOException("Access denied")
            override fun snapshot(file: MediaFile) = file
            override fun open(file: MediaFile): InputStream = error("Not called")
        }
        val result = DedupEngine(store).scan(Folder("root", "root"), AtomicBoolean()) { _, _, _ -> }
        assertTrue(result.errors.single().contains("Access denied")); assertEquals(0, result.mediaCount)
    }

    @Test fun cyclicFoldersAreVisitedOnce() {
        var visits = 0
        val store = object : MediaStore {
            override fun list(folder: Folder): Listing { visits++; return Listing(listOf(folder), emptyList()) }
            override fun snapshot(file: MediaFile) = file
            override fun open(file: MediaFile): InputStream = error("Not called")
        }
        DedupEngine(store).scan(Folder("root", "root"), AtomicBoolean()) { _, _, _ -> }
        assertEquals(1, visits)
    }
}