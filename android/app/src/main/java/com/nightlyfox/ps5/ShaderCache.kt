package com.nightlyfox.ps5

import android.content.Context
import java.io.File

/** Finds and clears the emulator's on-disk caches (_ShaderCache = translated shaders, _PipelineCache = driver pipelines). */
object ShaderCache {
    private val NAMES = setOf("_PipelineCache", "_ShaderCache")

    fun dirs(context: Context): List<File> {
        val roots = listOfNotNull(context.filesDir, context.getExternalFilesDir(null), context.cacheDir, context.externalCacheDir)
        return roots.flatMap { find(it, 3) }.distinct()
    }

    private fun find(root: File, depth: Int): List<File> {
        if (depth < 0 || !root.isDirectory) return emptyList()
        val children = root.listFiles() ?: return emptyList()
        return children.filter { it.isDirectory }.flatMap { if (it.name in NAMES) listOf(it) else find(it, depth - 1) }
    }

    fun sizeBytes(context: Context): Long = dirs(context).sumOf { size(it) }

    private fun size(file: File): Long =
        if (file.isFile) file.length() else file.listFiles()?.sumOf { size(it) } ?: 0L

    /** Deletes the files inside the cache folders; returns how many were removed. */
    fun clear(context: Context): Int = dirs(context).sumOf { dir ->
        dir.walkBottomUp().filter { it.isFile }.count { it.delete() }
    }
}
