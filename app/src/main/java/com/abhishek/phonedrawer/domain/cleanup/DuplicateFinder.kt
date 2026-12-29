package com.abhishek.phonedrawer.domain.cleanup

import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.StorageProvider
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.security.MessageDigest

data class DuplicateGroup(val hash: String, val files: List<FileNode>) {
    val size get() = files.first().size

    /** Space that is freed when all copies but one are removed. */
    val wasted get() = size * (files.size - 1)
}

enum class DuplicateStage { GROUPING, SAMPLING, HASHING }

/**
 * Finds files with identical content: same size, then same samples, then same SHA-256.
 * Names never play a role.
 */
class DuplicateFinder(
    private val provider: StorageProvider,
    /** Remembers full hashes between runs; keyed by path, size and modification time. */
    private val cachedHash: suspend (FileNode) -> String? = { null },
    private val storeHash: suspend (FileNode, String) -> Unit = { _, _ -> },
) {
    suspend fun find(
        files: List<FileNode>,
        minSize: Long = 1,
        onProgress: (DuplicateStage, done: Int, total: Int) -> Unit = { _, _, _ -> },
    ): List<DuplicateGroup> {
        onProgress(DuplicateStage.GROUPING, 0, files.size)
        val bySize = files.filter { !it.isDirectory && it.size >= minSize }.distinctBy { it.key }.groupBy { it.size }.values.filter { it.size > 1 }

        var done = 0
        var total = bySize.sumOf { it.size }
        val bySample = bySize.flatMap { group ->
            group.mapNotNull { file ->
                currentCoroutineContext().ensureActive()
                onProgress(DuplicateStage.SAMPLING, ++done, total)
                runCatching { file to sample(file) }.getOrNull()
            }.groupBy({ it.second }, { it.first }).values.filter { it.size > 1 }
        }

        done = 0
        total = bySample.sumOf { it.size }
        return bySample.flatMap { group ->
            group.mapNotNull { file ->
                onProgress(DuplicateStage.HASHING, ++done, total)
                val hash = cachedHash(file) ?: runCatching { hash(file) }.getOrElse {
                    currentCoroutineContext().ensureActive()
                    null
                }?.also { storeHash(file, it) }
                hash?.let { it to file }
            }.groupBy({ it.first }, { it.second }).filter { it.value.size > 1 }.map { (hash, same) -> DuplicateGroup(hash, same.sortedByDescending { it.lastModified }) }
        }.sortedByDescending { it.wasted }
    }

    /** First and last block; cheap and enough to tell most different files of equal size apart. */
    private fun sample(file: FileNode): String {
        val digest = MessageDigest.getInstance("SHA-256")
        provider.openInput(file.ref).use { input ->
            val block = ByteArray(SAMPLE)
            var read = 0
            while (read < SAMPLE) {
                val n = input.read(block, read, SAMPLE - read)
                if (n < 0) break
                read += n
            }
            digest.update(block, 0, read)
            var skip = file.size - read - SAMPLE
            while (skip > 0) {
                val n = input.skip(skip)
                if (n <= 0) break
                skip -= n
            }
            while (true) {
                val n = input.read(block)
                if (n < 0) break
                digest.update(block, 0, n)
            }
        }
        return digest.digest().toHex()
    }

    private suspend fun hash(file: FileNode): String {
        val digest = MessageDigest.getInstance("SHA-256")
        provider.openInput(file.ref).use { input ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().toHex()
    }

    companion object {
        private const val SAMPLE = 16 * 1024

        /** Files to remove for a "keep newest/oldest" choice; at least one copy always stays. */
        fun surplus(group: DuplicateGroup, keepNewest: Boolean): List<FileNode> {
            val keep = if (keepNewest) group.files.maxBy { it.lastModified } else group.files.minBy { it.lastModified }
            return group.files - keep
        }

        /** Groups in which [selected] would delete every copy. */
        fun wouldLoseAll(groups: List<DuplicateGroup>, selected: Set<String>) = groups.filter { g -> g.files.all { it.key in selected } }
    }
}

fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }

/** Difference hash: compares neighbouring brightness values, so resized or recompressed photos stay close. */
object ImageSimilarity {
    /** [luma] is a 9x8 greyscale thumbnail, row by row. */
    fun differenceHash(luma: IntArray): Long {
        require(luma.size == 72)
        var hash = 0L
        for (y in 0 until 8) for (x in 0 until 8) {
            hash = (hash shl 1) or if (luma[y * 9 + x] > luma[y * 9 + x + 1]) 1 else 0
        }
        return hash
    }

    fun distance(a: Long, b: Long) = java.lang.Long.bitCount(a xor b)

    /** Clusters by distance to the group's first image, which keeps chains of drifting images apart. */
    fun <T> group(items: List<Pair<T, Long>>, threshold: Int = 6): List<List<T>> {
        val groups = ArrayList<Pair<Long, ArrayList<T>>>()
        for ((item, hash) in items) {
            val match = groups.firstOrNull { distance(it.first, hash) <= threshold }
            if (match != null) match.second += item else groups += hash to arrayListOf(item)
        }
        return groups.map { it.second }.filter { it.size > 1 }
    }
}
