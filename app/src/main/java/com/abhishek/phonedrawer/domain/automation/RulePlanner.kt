package com.abhishek.phonedrawer.domain.automation

import com.abhishek.phonedrawer.core.filesystem.FileFilter
import com.abhishek.phonedrawer.core.filesystem.FileNames
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.transfer.ConflictPolicy
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Serializable enum class RuleAction { MOVE, COPY, RENAME }
@Serializable enum class RuleSchedule { MANUAL, HOURLY, DAILY, WEEKLY }
@Serializable enum class RuleGrouping { NONE, YEAR, YEAR_MONTH, TYPE }

@Serializable
data class RuleSpec(
    val source: String = "",
    val destination: String = "",
    val includeSubfolders: Boolean = false,
    val filter: FileFilter = FileFilter(),
    /** Part of the file name, or a pattern with * and ?. */
    val namePattern: String = "",
    val minAgeDays: Int = 0,
    val action: RuleAction = RuleAction.MOVE,
    val grouping: RuleGrouping = RuleGrouping.NONE,
    /** For renaming; supports {name}, {date} and {time}. */
    val renamePattern: String = "{date} {name}",
    val conflict: ConflictPolicy = ConflictPolicy.KEEP_BOTH,
    val schedule: RuleSchedule = RuleSchedule.MANUAL,
)

enum class RuleProblem { NO_SOURCE, NO_DESTINATION, SAME_FOLDER, NOTHING_TO_RENAME, WOULD_LOOP }

/** What a rule will do with one file. [subfolder] is relative to the destination. */
data class PlannedAction(val node: FileNode, val subfolder: String, val newName: String)

/** Decides what rules do. Nothing here touches the disk, so previews and tests use the same code. */
object RulePlanner {
    fun validate(spec: RuleSpec): RuleProblem? = when {
        spec.source.isEmpty() -> RuleProblem.NO_SOURCE
        spec.action == RuleAction.RENAME -> if (!spec.renamePattern.contains('{') || !Regex("\\{(date|time)\\}").containsMatchIn(spec.renamePattern)) RuleProblem.NOTHING_TO_RENAME else null
        spec.destination.isEmpty() -> RuleProblem.NO_DESTINATION
        spec.source == spec.destination && spec.grouping == RuleGrouping.NONE -> RuleProblem.SAME_FOLDER
        else -> null
    }

    /**
     * True when enabling [candidate] would let files travel in a circle: following the move rules
     * from its destination leads back to its own source.
     */
    fun wouldLoop(candidate: RuleSpec, others: List<RuleSpec>): Boolean {
        if (candidate.action != RuleAction.MOVE) return false
        val moves = others.filter { it.action == RuleAction.MOVE && it.source != it.destination }
        val visited = HashSet<String>()
        val queue = ArrayDeque(listOf(candidate.destination))
        while (queue.isNotEmpty()) {
            val at = queue.removeFirst()
            if (!visited.add(at)) continue
            if (candidate.source != candidate.destination && covers(candidate, at)) return true
            moves.filter { covers(it, at) }.forEach { queue += it.destination }
        }
        return false
    }

    /** Whether the rule would pick up files lying in [folder]. */
    private fun covers(rule: RuleSpec, folder: String) = folder == rule.source || (rule.includeSubfolders && folder.startsWith(rule.source + "/"))

    fun plan(spec: RuleSpec, files: List<FileNode>, now: Long, zone: ZoneId = ZoneId.systemDefault()): List<PlannedAction> {
        if (validate(spec) != null) return emptyList()
        val glob = globOf(spec.namePattern)
        return files.mapNotNull { node ->
            if (node.isDirectory || node.name.startsWith(".phonedrawer-") || !spec.filter.matches(node)) return@mapNotNull null
            if (glob != null && !glob.matches(node.name)) return@mapNotNull null
            if (spec.minAgeDays > 0 && now - node.lastModified < spec.minAgeDays * 86_400_000L) return@mapNotNull null
            val time = Instant.ofEpochMilli(node.lastModified).atZone(zone)
            if (spec.action == RuleAction.RENAME) {
                val (base, extension) = FileNames.split(node.name)
                val date = DateTimeFormatter.ofPattern("yyyy-MM-dd").format(time)
                val clock = DateTimeFormatter.ofPattern("HH-mm-ss").format(time)
                // A file that already carries its date was handled by an earlier run.
                if (date in base) return@mapNotNull null
                val name = FileNames.sanitize(spec.renamePattern.replace("{date}", date).replace("{time}", clock).replace("{name}", base)) + extension
                return@mapNotNull PlannedAction(node, "", name)
            }
            // Files that are already in place must not be picked up again.
            val parent = node.parentPath.orEmpty()
            if (spec.source != spec.destination && (parent == spec.destination || parent.startsWith(spec.destination + "/"))) return@mapNotNull null
            val sub = when (spec.grouping) {
                RuleGrouping.NONE -> ""
                RuleGrouping.YEAR -> DateTimeFormatter.ofPattern("yyyy").format(time)
                RuleGrouping.YEAR_MONTH -> DateTimeFormatter.ofPattern("yyyy/yyyy-MM").format(time)
                RuleGrouping.TYPE -> node.extension.uppercase(Locale.ROOT).ifEmpty { "OTHER" }
            }
            if (parent == target(spec.destination, sub)) null else PlannedAction(node, sub, node.name)
        }
    }

    fun target(destination: String, sub: String) = if (sub.isEmpty()) destination else "$destination/$sub"

    private fun globOf(pattern: String): Regex? {
        if (pattern.isBlank()) return null
        val text = pattern.trim()
        val body = if (text.any { it == '*' || it == '?' }) {
            text.map { if (it == '*') ".*" else if (it == '?') "." else Regex.escape(it.toString()) }.joinToString("")
        } else {
            ".*" + Regex.escape(text) + ".*"
        }
        return Regex(body, RegexOption.IGNORE_CASE)
    }

    fun isDue(schedule: RuleSchedule, lastRun: Long?, now: Long): Boolean {
        val hour = 3_600_000L
        val interval = when (schedule) {
            RuleSchedule.MANUAL -> return false
            RuleSchedule.HOURLY -> hour
            RuleSchedule.DAILY -> 24 * hour
            RuleSchedule.WEEKLY -> 7 * 24 * hour
        }
        // Background work starts late rather than early; the margin keeps runs from drifting apart.
        return lastRun == null || now - lastRun >= interval - hour / 4
    }
}
