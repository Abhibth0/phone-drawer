package com.abhishek.phonedrawer.domain.rename

import com.abhishek.phonedrawer.core.filesystem.FileNames
import com.abhishek.phonedrawer.core.filesystem.FileNode
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class LetterCase { KEEP, UPPER, LOWER, TITLE }

data class RenameRules(
    val prefix: String = "",
    val suffix: String = "",
    val find: String = "",
    val replacement: String = "",
    val regex: Boolean = false,
    val matchCase: Boolean = false,
    val numbering: Boolean = false,
    val start: Int = 1,
    val padding: Int = 2,
    val separator: String = " ",
    /** Replaces the whole base name before the other rules; supports {name}, {date} and {time}. */
    val pattern: String = "",
    val letterCase: LetterCase = LetterCase.KEEP,
    /** Null keeps each file's extension. */
    val extension: String? = null,
)

enum class RenameIssue { INVALID, DUPLICATE, TAKEN, PATTERN }

data class RenameProposal(val node: FileNode, val newName: String, val issue: RenameIssue? = null) {
    val changed get() = node.name != newName
}

/** One rename on disk; [temporary] steps only exist to untangle names that swap places. */
data class RenameStep(val from: String, val to: String, val index: Int, val temporary: Boolean)

object BatchRenamer {
    /**
     * Names every file would get, with everything that would prevent it.
     * [occupied] holds the lower-case names already present in the files' folder.
     */
    fun propose(nodes: List<FileNode>, rules: RenameRules, occupied: Set<String>, zone: ZoneId = ZoneId.systemDefault()): List<RenameProposal> {
        val pattern = if (rules.regex && rules.find.isNotEmpty()) {
            val options = if (rules.matchCase) emptySet() else setOf(RegexOption.IGNORE_CASE)
            runCatching { Regex(rules.find, options) }.getOrNull() ?: return nodes.map { RenameProposal(it, it.name, RenameIssue.PATTERN) }
        } else {
            null
        }
        val names = nodes.mapIndexed { i, node ->
            runCatching { newName(node, rules, pattern, rules.start + i, zone) }.getOrNull()
        }
        val counts = names.filterNotNull().groupingBy { it.lowercase() }.eachCount()
        val own = nodes.mapTo(HashSet()) { it.name.lowercase() }
        return nodes.mapIndexed { i, node ->
            val name = names[i] ?: return@mapIndexed RenameProposal(node, node.name, RenameIssue.PATTERN)
            val key = name.lowercase()
            val issue = when {
                FileNames.validate(name) != null -> RenameIssue.INVALID
                (counts[key] ?: 0) > 1 -> RenameIssue.DUPLICATE
                // Names held by files of this batch become free, all others stay taken.
                key in occupied && key !in own -> RenameIssue.TAKEN
                else -> null
            }
            RenameProposal(node, name, issue)
        }
    }

    private fun newName(node: FileNode, rules: RenameRules, regex: Regex?, number: Int, zone: ZoneId): String {
        val (oldBase, oldExtension) = if (node.isDirectory) node.name to "" else FileNames.split(node.name)
        var base = oldBase
        if (rules.pattern.isNotEmpty()) {
            val time = Instant.ofEpochMilli(node.lastModified).atZone(zone)
            base = rules.pattern
                .replace("{date}", DateTimeFormatter.ofPattern("yyyy-MM-dd").format(time))
                .replace("{time}", DateTimeFormatter.ofPattern("HH-mm-ss").format(time))
                .replace("{name}", oldBase)
        }
        if (rules.find.isNotEmpty()) {
            base = if (regex != null) regex.replace(base, rules.replacement) else base.replace(rules.find, rules.replacement, !rules.matchCase)
        }
        base = when (rules.letterCase) {
            LetterCase.KEEP -> base
            LetterCase.UPPER -> base.uppercase(Locale.ROOT)
            LetterCase.LOWER -> base.lowercase(Locale.ROOT)
            LetterCase.TITLE -> base.lowercase(Locale.ROOT).split(' ').joinToString(" ") { it.replaceFirstChar { c -> c.titlecase(Locale.ROOT) } }
        }
        base = rules.prefix + base + rules.suffix
        if (rules.numbering) base += rules.separator + number.toString().padStart(rules.padding, '0')
        val extension = if (rules.extension == null || node.isDirectory) oldExtension else rules.extension.trim().trimStart('.').let { if (it.isEmpty()) "" else ".$it" }
        return base + extension
    }

    /**
     * Order in which the renames can be carried out without ever overwriting a file. Chains
     * (a→b, b→c) run back to front; cycles (a→b, b→a) go through a temporary name.
     */
    fun plan(proposals: List<RenameProposal>): List<RenameStep> {
        require(proposals.none { it.issue != null })
        val pending = proposals.withIndex().filter { it.value.changed }.associateTo(LinkedHashMap()) { it.value.node.name.lowercase() to it }
        val steps = ArrayList<RenameStep>()
        while (pending.isNotEmpty()) {
            val ready = pending.entries.filter { (current, p) ->
                val target = p.value.newName.lowercase()
                target == current || target !in pending
            }
            if (ready.isNotEmpty()) {
                for ((key, p) in ready) {
                    steps += RenameStep(p.value.node.name, p.value.newName, p.index, false)
                    pending.remove(key)
                }
            } else {
                // Only cycles are left: park one member, which frees the name its neighbour needs.
                val (key, p) = pending.entries.first()
                val parked = ".pdrename-${p.index}"
                steps += RenameStep(p.value.node.name, parked, p.index, true)
                pending.remove(key)
                val finals = RenameStep(parked, p.value.newName, p.index, false)
                val rest = ArrayList<RenameStep>()
                // Follow the cycle: whoever wanted the freed name can move now, and so on.
                var free = key
                while (true) {
                    val next = pending.entries.firstOrNull { it.value.value.newName.lowercase() == free } ?: break
                    rest += RenameStep(next.value.value.node.name, next.value.value.newName, next.value.index, false)
                    free = next.key
                    pending.remove(next.key)
                }
                steps += rest
                steps += finals
            }
        }
        return steps
    }
}
