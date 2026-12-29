package com.abhishek.phonedrawer.core.filesystem

import kotlinx.serialization.Serializable

@Serializable
enum class SortKey { NAME, DATE, SIZE, TYPE }

@Serializable
data class SortOrder(
    val key: SortKey = SortKey.NAME,
    val descending: Boolean = false,
    val foldersFirst: Boolean = true,
)

object FileSorting {
    fun comparator(order: SortOrder): Comparator<FileNode> {
        val byName = Comparator<FileNode> { a, b -> naturalCompare(a.name, b.name) }
        val primary: Comparator<FileNode> = when (order.key) {
            SortKey.NAME -> byName
            SortKey.DATE -> compareBy { it.lastModified }
            SortKey.SIZE -> compareBy { it.size }
            SortKey.TYPE -> compareBy { it.extension }
        }
        val directed = if (order.descending) primary.reversed() else primary
        val withTie = directed.then(byName)
        return if (order.foldersFirst) compareByDescending<FileNode> { it.isDirectory }.then(withTie) else withTie
    }

    fun sort(nodes: List<FileNode>, order: SortOrder) = nodes.sortedWith(comparator(order))

    /** Compares digit runs by value so that "IMG 2" comes before "IMG 10". */
    fun naturalCompare(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            if (a[i].isAsciiDigit() && b[j].isAsciiDigit()) {
                val startA = i
                val startB = j
                while (i < a.length && a[i].isAsciiDigit()) i++
                while (j < b.length && b[j].isAsciiDigit()) j++
                val numA = a.substring(startA, i).trimStart('0')
                val numB = b.substring(startB, j).trimStart('0')
                if (numA.length != numB.length) return numA.length - numB.length
                val c = numA.compareTo(numB)
                if (c != 0) return c
            } else {
                val c = a[i].lowercaseChar().compareTo(b[j].lowercaseChar())
                if (c != 0) return c
                i++
                j++
            }
        }
        val rest = (a.length - i) - (b.length - j)
        return if (rest != 0) rest else a.compareTo(b)
    }

    private fun Char.isAsciiDigit() = this in '0'..'9'
}

/** Criteria shared by search, automation and the cleanup screens. Null means "any". */
@Serializable
data class FileFilter(
    val types: Set<FileType> = emptySet(),
    val extensions: Set<String> = emptySet(),
    val minSize: Long? = null,
    val maxSize: Long? = null,
    val modifiedAfter: Long? = null,
    val modifiedBefore: Long? = null,
    val foldersOnly: Boolean = false,
    val includeHidden: Boolean = false,
) {
    fun matches(node: FileNode): Boolean = matches(
        node.name, node.isDirectory, node.size, node.lastModified, node.isHidden, node.type,
    )

    fun matches(
        name: String,
        isDirectory: Boolean,
        size: Long,
        modified: Long,
        hidden: Boolean,
        type: FileType = if (isDirectory) FileType.FOLDER else FileType.of(name),
    ): Boolean {
        if (hidden && !includeHidden) return false
        if (foldersOnly && !isDirectory) return false
        if (types.isNotEmpty() && type !in types) return false
        if (extensions.isNotEmpty() && FileNames.extensionOf(name) !in extensions) return false
        if ((minSize != null || maxSize != null) && isDirectory) return false
        if (minSize != null && size < minSize) return false
        if (maxSize != null && size > maxSize) return false
        if (modifiedAfter != null && modified < modifiedAfter) return false
        if (modifiedBefore != null && modified > modifiedBefore) return false
        return true
    }

    val isActive get() = this != FileFilter(includeHidden = includeHidden)
}
