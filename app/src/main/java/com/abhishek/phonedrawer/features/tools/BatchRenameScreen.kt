package com.abhishek.phonedrawer.features.tools

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.common.AppDispatchers
import com.abhishek.phonedrawer.core.designsystem.Banner
import com.abhishek.phonedrawer.core.designsystem.EmptyState
import com.abhishek.phonedrawer.core.designsystem.PdIcons
import com.abhishek.phonedrawer.core.designsystem.PdScaffold
import com.abhishek.phonedrawer.core.designsystem.Space
import com.abhishek.phonedrawer.core.designsystem.SwitchRow
import com.abhishek.phonedrawer.core.filesystem.StorageGateway
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.filesystem.listAll
import com.abhishek.phonedrawer.core.transfer.FileChange
import com.abhishek.phonedrawer.data.files.FileEvents
import com.abhishek.phonedrawer.domain.rename.BatchRenamer
import com.abhishek.phonedrawer.domain.rename.LetterCase
import com.abhishek.phonedrawer.domain.rename.RenameIssue
import com.abhishek.phonedrawer.domain.rename.RenameProposal
import com.abhishek.phonedrawer.domain.rename.RenameRules
import com.abhishek.phonedrawer.features.common.HandoffStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class BatchRenameResult(val renamed: Int, val failed: Int, val rolledBack: Boolean)

@HiltViewModel
class BatchRenameViewModel @Inject constructor(
    handoff: HandoffStore,
    private val gateway: StorageGateway,
    private val events: FileEvents,
    private val dispatchers: AppDispatchers,
) : ViewModel() {
    private val nodes = handoff.selection
    private var occupied: Map<String?, Set<String>> = emptyMap()
    private val _rules = MutableStateFlow(RenameRules())
    val rules = _rules.asStateFlow()
    private val _proposals = MutableStateFlow(nodes.map { RenameProposal(it, it.name) })
    val proposals = _proposals.asStateFlow()
    private val _result = MutableStateFlow<BatchRenameResult?>(null)
    val result = _result.asStateFlow()
    private val _running = MutableStateFlow(false)
    val running = _running.asStateFlow()

    /** Files are grouped by folder, because names only have to be unique within one. */
    private val groups = nodes.groupBy { gateway.parent(it.ref)?.key }

    init {
        viewModelScope.launch {
            occupied = withContext(dispatchers.io) {
                groups.keys.associateWith { parent ->
                    parent?.let { runCatching { gateway.listAll(StorageRef.parse(it)).mapTo(HashSet()) { n -> n.name.lowercase() } }.getOrNull() }.orEmpty()
                }
            }
            set(_rules.value)
        }
    }

    fun set(rules: RenameRules) {
        _rules.value = rules
        val byKey = groups.flatMap { (parent, group) -> BatchRenamer.propose(group, rules, occupied[parent].orEmpty()) }.associateBy { it.node.key }
        _proposals.value = nodes.mapNotNull { byKey[it.key] }
    }

    fun apply() {
        val proposals = _proposals.value
        if (proposals.any { it.issue != null } || _running.value) return
        _running.value = true
        viewModelScope.launch {
            _result.value = withContext(dispatchers.io + NonCancellable) { execute(proposals) }
            _running.value = false
        }
    }

    /** Renames folder by folder; the first failure undoes that folder's completed steps. */
    private suspend fun execute(proposals: List<RenameProposal>): BatchRenameResult {
        var renamed = 0
        var failed = 0
        var rolledBack = false
        for ((_, group) in groups) {
            val mine = proposals.filter { p -> group.any { it.key == p.node.key } }
            val refs = mine.map { it.node.ref }.toMutableList()
            val done = ArrayList<Pair<Int, String>>()
            try {
                for (step in BatchRenamer.plan(mine)) {
                    val before = refs[step.index]
                    refs[step.index] = gateway.rename(before, step.to)
                    done += step.index to step.from
                }
                mine.forEachIndexed { i, p ->
                    if (p.changed) {
                        events.publish(FileChange.Relocated(p.node.ref, refs[i]))
                        renamed++
                    }
                }
            } catch (_: Exception) {
                var undone = true
                for ((index, name) in done.asReversed()) {
                    runCatching { refs[index] = gateway.rename(refs[index], name) }.onFailure { undone = false }
                }
                rolledBack = undone
                failed += mine.count { it.changed }
                if (!undone) mine.forEachIndexed { i, p -> if (refs[i] != p.node.ref) events.publish(FileChange.Relocated(p.node.ref, refs[i])) }
            }
        }
        return BatchRenameResult(renamed, failed, rolledBack)
    }
}

@Composable
fun BatchRenameScreen(onBack: () -> Unit, onDone: (String) -> Unit, model: BatchRenameViewModel = hiltViewModel()) {
    val rules by model.rules.collectAsStateWithLifecycle()
    val proposals by model.proposals.collectAsStateWithLifecycle()
    val result by model.result.collectAsStateWithLifecycle()
    val running by model.running.collectAsStateWithLifecycle()
    val changed = proposals.count { it.changed }
    val problems = proposals.count { it.issue != null }
    result?.let { r ->
        val text = when {
            r.failed == 0 -> pluralStringResource(R.plurals.rename_done, r.renamed, r.renamed)
            r.rolledBack -> pluralStringResource(R.plurals.rename_rolled_back, r.failed, r.failed)
            else -> pluralStringResource(R.plurals.rename_partial, r.failed, r.failed)
        }
        LaunchedEffect(r) { onDone(text) }
    }
    PdScaffold(
        stringResource(R.string.action_batch_rename), onBack, subtitle = pluralStringResource(R.plurals.items, proposals.size, proposals.size),
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Row(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(Space.lg), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (problems > 0) pluralStringResource(R.plurals.rename_problems, problems, problems) else pluralStringResource(R.plurals.rename_changes, changed, changed),
                        Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = if (problems > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    )
                    Button(model::apply, enabled = problems == 0 && changed > 0 && !running, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.action_rename)) }
                }
            }
        },
    ) { padding ->
        if (proposals.isEmpty()) {
            EmptyState(PdIcons.Rename, stringResource(R.string.rename_nothing), Modifier.padding(padding))
            return@PdScaffold
        }
        LazyColumn(contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 16.dp)) {
            item { RuleForm(rules, model::set) }
            itemsIndexed(proposals, key = { _, p -> p.node.key }) { _, p -> ProposalRow(p) }
        }
    }
}

@Composable
private fun RuleForm(rules: RenameRules, set: (RenameRules) -> Unit) = Column(Modifier.padding(horizontal = Space.lg), Arrangement.spacedBy(Space.sm)) {
    @Composable
    fun field(label: Int, value: String, modifier: Modifier = Modifier, number: Boolean = false, hint: Int? = null, change: (String) -> Unit) = OutlinedTextField(
        value, change, modifier, label = { Text(stringResource(label)) }, singleLine = true, supportingText = hint?.let { { Text(stringResource(it)) } },
        keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Number else KeyboardType.Text),
    )
    field(R.string.rename_pattern, rules.pattern, Modifier.fillMaxWidth(), hint = R.string.rename_pattern_hint) { set(rules.copy(pattern = it)) }
    Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        field(R.string.rename_prefix, rules.prefix, Modifier.weight(1f)) { set(rules.copy(prefix = it)) }
        field(R.string.rename_suffix, rules.suffix, Modifier.weight(1f)) { set(rules.copy(suffix = it)) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        field(R.string.rename_find, rules.find, Modifier.weight(1f)) { set(rules.copy(find = it)) }
        field(R.string.rename_replace, rules.replacement, Modifier.weight(1f)) { set(rules.copy(replacement = it)) }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(Space.sm)) {
        FilterChip(rules.regex, { set(rules.copy(regex = !rules.regex)) }, { Text(stringResource(R.string.search_regex)) })
        FilterChip(rules.matchCase, { set(rules.copy(matchCase = !rules.matchCase)) }, { Text(stringResource(R.string.search_match_case)) })
        listOf(LetterCase.UPPER to R.string.case_upper, LetterCase.LOWER to R.string.case_lower, LetterCase.TITLE to R.string.case_title).forEach { (case, label) ->
            FilterChip(rules.letterCase == case, { set(rules.copy(letterCase = if (rules.letterCase == case) LetterCase.KEEP else case)) }, { Text(stringResource(label)) })
        }
    }
    SwitchRow(stringResource(R.string.rename_numbering), rules.numbering, { set(rules.copy(numbering = it)) })
    if (rules.numbering) Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        field(R.string.rename_start, rules.start.toString(), Modifier.weight(1f), number = true) { set(rules.copy(start = it.toIntOrNull() ?: 0)) }
        field(R.string.rename_digits, rules.padding.toString(), Modifier.weight(1f), number = true) { set(rules.copy(padding = (it.toIntOrNull() ?: 1).coerceIn(1, 8))) }
        field(R.string.rename_separator, rules.separator, Modifier.weight(1f)) { set(rules.copy(separator = it)) }
    }
    SwitchRow(stringResource(R.string.rename_extension), rules.extension != null, { set(rules.copy(extension = if (it) "" else null)) })
    if (rules.extension != null) {
        field(R.string.prop_extension, rules.extension, Modifier.fillMaxWidth()) { set(rules.copy(extension = it)) }
        Banner(stringResource(R.string.extension_warning), icon = PdIcons.Warning)
    }
}

@Composable
private fun ProposalRow(p: RenameProposal) = Row(Modifier.fillMaxWidth().padding(horizontal = Space.lg, vertical = Space.sm), verticalAlignment = Alignment.CenterVertically) {
    Text(p.node.name, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Icon(PdIcons.ChevronRight, null, Modifier.padding(horizontal = Space.sm).size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    Column(Modifier.weight(1f)) {
        Text(p.newName, style = MaterialTheme.typography.bodyMedium, color = if (p.issue != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        val issue = when (p.issue) {
            RenameIssue.INVALID -> R.string.error_invalid_name
            RenameIssue.DUPLICATE -> R.string.rename_duplicate
            RenameIssue.TAKEN -> R.string.rename_taken
            RenameIssue.PATTERN -> R.string.search_bad_pattern
            null -> null
        }
        if (issue != null) Text(stringResource(issue), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
    }
}
