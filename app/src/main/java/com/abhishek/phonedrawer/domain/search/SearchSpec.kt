package com.abhishek.phonedrawer.domain.search

import com.abhishek.phonedrawer.core.filesystem.FileFilter
import com.abhishek.phonedrawer.core.filesystem.FileNode
import kotlinx.serialization.Serializable

@Serializable
data class SearchSpec(
    val query: String = "",
    val caseSensitive: Boolean = false,
    val regex: Boolean = false,
    /** Limits the search to a folder and everything below it. */
    val folder: String? = null,
    /** False restricts [folder] to its direct contents. */
    val recursive: Boolean = true,
    val inContent: Boolean = false,
    val filter: FileFilter = FileFilter(),
) {
    val isEmpty get() = query.isBlank() && !filter.isActive
}

/** Name matching, separated from the database so every option has the same meaning everywhere. */
class NameMatcher private constructor(private val test: (String) -> Boolean) {
    fun matches(name: String) = test(name)
    fun matches(node: FileNode, spec: SearchSpec): Boolean {
        if (!spec.recursive && spec.folder != null && node.parentPath != spec.folder) return false
        return test(node.name) && spec.filter.matches(node)
    }

    companion object {
        /** Null when the pattern is not a valid regular expression. */
        fun of(spec: SearchSpec): NameMatcher? {
            if (spec.query.isBlank()) return NameMatcher { true }
            if (spec.regex) {
                val options = if (spec.caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
                val pattern = runCatching { Regex(spec.query, options) }.getOrNull() ?: return null
                return NameMatcher { pattern.containsMatchIn(it) }
            }
            val words = spec.query.trim().split(Regex("\\s+"))
            return NameMatcher { name -> words.all { name.contains(it, ignoreCase = !spec.caseSensitive) } }
        }
    }
}
