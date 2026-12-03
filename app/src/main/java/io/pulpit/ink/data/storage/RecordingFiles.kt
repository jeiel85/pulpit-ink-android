package io.pulpit.ink.data.storage

import java.io.File
import java.io.IOException

/**
 * Where sermon recordings live, and which audio files the app may delete.
 *
 * Recordings are the only copy of a sermon and are needed again for retry / playback, so
 * they must NOT live in `cacheDir` — Android may purge the cache directory at any time
 * under storage pressure, which would silently break every saved job pointing there.
 */
object RecordingFiles {
    const val DIR_NAME = "recordings"

    /** `<filesDir>/recordings`, created on demand. */
    fun recordingsDir(filesDir: File): File {
        val dir = File(filesDir, DIR_NAME)
        if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) {
            throw IOException("Could not create recordings directory: ${dir.absolutePath}")
        }
        return dir
    }

    /**
     * True only when [file] resolves to a path strictly inside one of [roots]. Used as a
     * guard before deleting a job's audio so a stored path can never make the app delete
     * a file outside its own private storage.
     */
    fun isInsideAny(file: File, roots: List<File>): Boolean {
        val target = try { file.canonicalFile } catch (_: IOException) { return false }
        return roots.any { root ->
            val base = try { root.canonicalFile } catch (_: IOException) { return@any false }
            target != base && target.path.startsWith(base.path + File.separator)
        }
    }
}
