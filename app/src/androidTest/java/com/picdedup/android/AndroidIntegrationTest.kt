package com.picdedup.android

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(AndroidJUnit4::class)
class AndroidIntegrationTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val authority = "com.picdedup.android.test.documents"
    private val tree get() = DocumentsContract.buildTreeDocumentUri(authority, "root")
    private val root get() = Folder(DocumentsContract.buildDocumentUriUsingTree(tree, "root").toString(), "Fixtures")
    private val store get() = SafMediaStore(context.contentResolver)
    private val dir get() = File(context.cacheDir, "integration-recycle-bin")
    private fun call(method: String, arg: String? = null) { context.contentResolver.call(Uri.parse("content://$authority"), method, arg, null) }
    private fun scan() = DedupEngine(store).scan(root, AtomicBoolean()) { _, _, _ -> }
    @Before fun setup() { dir.deleteRecursively(); call("fixture_reset") }
    @After fun teardown() { dir.deleteRecursively() }

    @Test fun activityStarts() {
        val activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        assertNotNull(activity.findViewById<android.view.View>(android.R.id.content))
        instrumentation.runOnMainSync { activity.finish() }
    }

    @Test fun safScanRecycleAndRestoreRoundTrip() {
        val group = scan().groups.single(); assertEquals(3, group.files.size)
        val bin = RecycleBin(context, store, dir)
        val result = DedupEngine(store).recycle(group, setOf(group.files.first().id), bin::recycle) { _, _, _ -> }
        assertTrue(result.errors.toString(), result.errors.isEmpty()); assertEquals(2, result.removed.size)
        assertEquals(1, store.list(root).files.size); assertEquals(2, bin.entries().size)
        bin.entries().forEach { assertTrue(bin.restore(it).startsWith("Restored:")) }
        assertEquals(3, store.list(root).files.size); assertTrue(bin.entries().isEmpty())
    }

    @Test fun providerRefusalLeavesOriginalAndVerifiedRecoveryEntry() {
        val group = scan().groups.single(); val bin = RecycleBin(context, store, dir)
        call("fixture_refuse_delete")
        val result = DedupEngine(store).recycle(group, setOf(group.files.first().id), bin::recycle) { _, _, _ -> }
        assertEquals(1, result.errors.size); assertTrue(result.removed.isEmpty())
        assertEquals(3, store.list(root).files.size)
        val entry = RecycleBin(context, store, dir).entries().single()
        assertEquals("ready", entry.state)
        assertTrue(bin.restore(entry).startsWith("Original already exists:")); assertTrue(bin.entries().isEmpty())
    }

    @Test fun incompleteBackupNeverCallsDeleteAndRemainsVisible() {
        val file = store.list(root).files.first(); val digest = DedupEngine(store).digest(file)
        val bin = RecycleBin(context, store, dir); var deleteCallback = false
        call("fixture_refuse_read")
        try { bin.recycle(file, digest) { deleteCallback = true }; fail("Backup should fail") } catch (_: Exception) { }
        assertFalse(deleteCallback)
        call("fixture_allow_read")
        assertEquals(3, store.list(root).files.size)
        val entry = bin.entries().single(); assertEquals("staging", entry.state)
        try { bin.restore(entry); fail("Incomplete backup cannot restore") } catch (_: IOException) { }
    }

    @Test fun restorationNeverOverwritesChangedExistingFile() {
        val group = scan().groups.single(); val bin = RecycleBin(context, store, dir)
        call("fixture_refuse_delete")
        DedupEngine(store).recycle(group, setOf(group.files.first().id), bin::recycle) { _, _, _ -> }
        val entry = bin.entries().single(); call("fixture_change", entry.original.name)
        val changed = store.list(root).files.first { it.id == entry.original.id }
        val before = DedupEngine(store).digest(changed)
        assertTrue(bin.restore(entry).startsWith("Restored:"))
        val after = store.list(root).files.first { it.id == entry.original.id }
        assertEquals(before, DedupEngine(store).digest(after)); assertEquals(4, store.list(root).files.size)
    }
}