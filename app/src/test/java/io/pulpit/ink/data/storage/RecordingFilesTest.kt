package io.pulpit.ink.data.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RecordingFilesTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun recordingsDir_isCreatedUnderFilesDir_notCache() {
        val filesDir = tmp.newFolder("files")
        val dir = RecordingFiles.recordingsDir(filesDir)
        assertTrue(dir.isDirectory)
        assertEquals(File(filesDir, "recordings").canonicalPath, dir.canonicalPath)
        // Idempotent: calling again on an existing directory must not throw.
        assertEquals(dir, RecordingFiles.recordingsDir(filesDir))
    }

    @Test
    fun isInsideAny_acceptsFilesInsideRoots() {
        val filesDir = tmp.newFolder("files")
        val cacheDir = tmp.newFolder("cache")
        val rec = File(RecordingFiles.recordingsDir(filesDir), "a.m4a")
        val legacy = File(cacheDir, "Sermon_Rec_1.m4a")
        assertTrue(RecordingFiles.isInsideAny(rec, listOf(filesDir, cacheDir)))
        assertTrue(RecordingFiles.isInsideAny(legacy, listOf(filesDir, cacheDir)))
    }

    @Test
    fun isInsideAny_rejectsOutsideRootsTraversalAndRootItself() {
        val filesDir = tmp.newFolder("files")
        val outside = tmp.newFile("outside.m4a")
        val sibling = File(tmp.root, "files-other/x.m4a")
        val traversal = File(filesDir, "../outside.m4a")
        assertFalse(RecordingFiles.isInsideAny(outside, listOf(filesDir)))
        assertFalse(RecordingFiles.isInsideAny(sibling, listOf(filesDir)))
        assertFalse(RecordingFiles.isInsideAny(traversal, listOf(filesDir)))
        assertFalse(RecordingFiles.isInsideAny(filesDir, listOf(filesDir)))
        assertFalse(RecordingFiles.isInsideAny(outside, emptyList()))
    }
}
