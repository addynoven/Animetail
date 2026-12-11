package eu.kanade.tachiyomi.extension.util

import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Parses the apk of a private extension at most once for as long as the file stays the same.
 *
 * [PackageManager.getPackageArchiveInfo] builds a whole package parser per call and, on recent
 * Android versions, leaves several KB of parsed package behind on the calling thread. The extension
 * list, every icon on it and every install used to call it again for every private extension, so with
 * hundreds of extensions each visit to the Extensions page added tens of MB until the heap ran out.
 */
object ArchivePackageInfoCache {

    private class Entry(val lastModified: Long, val length: Long, val info: PackageInfo?)

    private val entries = ConcurrentHashMap<String, Entry>()

    /**
     * The parsed [PackageInfo] of [file], or null when it can't be parsed. [prepare] runs once per
     * parse, before the result is cached.
     */
    fun get(
        packageManager: PackageManager,
        file: File,
        flags: Int,
        prepare: (PackageInfo) -> Unit = {},
    ): PackageInfo? {
        val path = file.absolutePath
        val lastModified = file.lastModified()
        val length = file.length()
        val cached = entries[path]
        if (cached != null && cached.lastModified == lastModified && cached.length == length) {
            return cached.info
        }
        val info = packageManager.getPackageArchiveInfo(path, flags)?.also(prepare)
        entries[path] = Entry(lastModified, length, info)
        return info
    }

    fun remove(file: File) {
        entries.remove(file.absolutePath)
    }
}
