package com.abhishek.phonedrawer.features.automation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.common.ErrorKind
import com.abhishek.phonedrawer.core.common.ErrorText
import com.abhishek.phonedrawer.core.common.Formats
import com.abhishek.phonedrawer.core.common.toErrorKind
import com.abhishek.phonedrawer.core.database.AutomationRunEntity
import com.abhishek.phonedrawer.core.datastore.SettingsRepository
import com.abhishek.phonedrawer.core.designsystem.ActionRow
import com.abhishek.phonedrawer.core.designsystem.Banner
import com.abhishek.phonedrawer.core.designsystem.EmptyState
import com.abhishek.phonedrawer.core.designsystem.LoadingState
import com.abhishek.phonedrawer.core.designsystem.LocalAppSettings
import com.abhishek.phonedrawer.core.designsystem.PdIconButton
import com.abhishek.phonedrawer.core.designsystem.PdIcons
import com.abhishek.phonedrawer.core.designsystem.PdScaffold
import com.abhishek.phonedrawer.core.designsystem.PdSheet
import com.abhishek.phonedrawer.core.designsystem.SectionHeader
import com.abhishek.phonedrawer.core.designsystem.Space
import com.abhishek.phonedrawer.core.designsystem.SwitchRow
import com.abhishek.phonedrawer.core.filesystem.FileFilter
import com.abhishek.phonedrawer.core.filesystem.FileType
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.transfer.ConflictPolicy
import com.abhishek.phonedrawer.data.automation.AutomationRepository
import com.abhishek.phonedrawer.data.automation.Rule
import com.abhishek.phonedrawer.domain.automation.PlannedAction
import com.abhishek.phonedrawer.domain.automation.RuleAction
import com.abhishek.phonedrawer.domain.automation.RuleGrouping
import com.abhishek.phonedrawer.domain.automation.RulePlanner
import com.abhishek.phonedrawer.domain.automation.RuleProblem
import com.abhishek.phonedrawer.domain.automation.RuleSchedule
import com.abhishek.phonedrawer.domain.automation.RuleSpec
import com.abhishek.phonedrawer.features.common.FileActionsViewModel
import com.abhishek.phonedrawer.features.common.PickerDialog
import com.abhishek.phonedrawer.features.common.PickerField
import com.abhishek.phonedrawer.features.common.SheetTitle
import com.abhishek.phonedrawer.features.common.label
import com.abhishek.phonedrawer.navigation.Route
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class AutomationViewModel @Inject constructor(private val repository: AutomationRepository, private val settings: SettingsRepository) : ViewModel() {
    val rules = repository.rules.map { list -> list.map(repository::toRule) }
    val runs = repository.runs
    private val _busy = MutableStateFlow<Long?>(null)
    val busy = _busy.asStateFlow()

    fun setPaused(paused: Boolean) {
        viewModelScope.launch { settings.update { it.copy(automationPaused = paused) }; repository.schedule() }
    }

    /** Refuses to switch on a rule that would send files round in circles. */
    fun setEnabled(rule: Rule, on: Boolean, onLoop: () -> Unit) {
        viewModelScope.launch {
            val others = repository.allRules().filter { it.enabled && it.id != rule.id }.map { it.spec }
            if (on && RulePlanner.wouldLoop(rule.spec, others)) onLoop() else repository.setEnabled(rule.id, on)
        }
    }

    fun runNow(rule: Rule, onDone: (AutomationRunEntity) -> Unit) {
        if (_busy.value != null) return
        _busy.value = rule.id
        viewModelScope.launch {
            try {
                onDone(repository.run(rule))
            } finally {
                _busy.value = null
            }
        }
    }

    fun undo(run: AutomationRunEntity, onDone: (Int, Int) -> Unit) {
        viewModelScope.launch { repository.undo(run).let { (done, skipped) -> onDone(done, skipped) } }
    }

    fun delete(id: Long) {
        viewModelScope.launch { repository.delete(id) }
    }
}

private val RuleAction.label get() = when (this) {
    RuleAction.MOVE -> R.string.action_move_short
    RuleAction.COPY -> R.string.action_copy
    RuleAction.RENAME -> R.string.action_rename
}
private val RuleSchedule.label get() = when (this) {
    RuleSchedule.MANUAL -> R.string.schedule_manual
    RuleSchedule.HOURLY -> R.string.schedule_hourly
    RuleSchedule.DAILY -> R.string.schedule_daily
    RuleSchedule.WEEKLY -> R.string.schedule_weekly
}
private val RuleGrouping.label get() = when (this) {
    RuleGrouping.NONE -> R.string.symbol_none
    RuleGrouping.YEAR -> R.string.grouping_year
    RuleGrouping.YEAR_MONTH -> R.string.grouping_month
    RuleGrouping.TYPE -> R.string.sort_type
}

@Composable
fun AutomationScreen(actions: FileActionsViewModel, onBack: () -> Unit, onOpen: (Route) -> Unit, model: AutomationViewModel = hiltViewModel()) {
    val rules by model.rules.collectAsStateWithLifecycle(null)
    val runs by model.runs.collectAsStateWithLifecycle(emptyList())
    val busy by model.busy.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    val paused = LocalAppSettings.current.automationPaused
    val loop = stringResource(R.string.rule_loop)
    val nothing = stringResource(R.string.rule_nothing)
    PdScaffold(
        stringResource(R.string.automation_title), onBack,
        floatingActionButton = { FloatingActionButton({ onOpen(Route.RuleEditor()) }, containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) { Icon(PdIcons.Plus, stringResource(R.string.rule_new)) } },
    ) { padding ->
        val list = rules ?: return@PdScaffold LoadingState(Modifier.padding(padding))
        if (list.isEmpty()) {
            EmptyState(PdIcons.Bolt, stringResource(R.string.rules_empty), Modifier.padding(padding), stringResource(R.string.rules_empty_hint), stringResource(R.string.rule_new), { onOpen(Route.RuleEditor()) })
            return@PdScaffold
        }
        LazyColumn(contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 96.dp)) {
            item { SwitchRow(stringResource(R.string.automation_pause), paused, model::setPaused, summary = stringResource(R.string.automation_pause_hint), icon = PdIcons.Pause) }
            items(list, key = { it.id }) { rule ->
                ActionRow(
                    rule.name, { onOpen(Route.RuleEditor(rule.id)) }, icon = PdIcons.Bolt,
                    summary = stringResource(rule.spec.action.label) + " · " + stringResource(rule.spec.schedule.label) + (rule.lastRun?.let { " · " + stringResource(R.string.rule_last_run, Formats.shortDate(context, it)) } ?: ""),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PdIconButton(PdIcons.Play, stringResource(R.string.rule_run_now), {
                            model.runNow(rule) { run ->
                                actions.message(
                                    when {
                                        run.error != null -> ErrorText.of(context, ErrorKind.valueOf(run.error))
                                        run.succeeded == 0 -> nothing
                                        else -> resources.getQuantityString(R.plurals.rule_done, run.succeeded, run.succeeded)
                                    },
                                )
                            }
                        }, enabled = busy == null)
                        Switch(rule.enabled, { model.setEnabled(rule, it) { actions.message(loop) } })
                    }
                }
            }
            if (runs.isNotEmpty()) item { SectionHeader(stringResource(R.string.transfers_history)) }
            items(runs, key = { "r${it.id}" }) { run ->
                val name = list.firstOrNull { it.id == run.ruleId }?.name.orEmpty()
                val result = listOfNotNull(
                    pluralStringResource(R.plurals.files, run.succeeded, run.succeeded), run.failed.takeIf { it > 0 }?.let { stringResource(R.string.progress_failed, it) },
                    run.error?.let { ErrorText.of(context, ErrorKind.valueOf(it)) }, if (run.undone) stringResource(R.string.rule_undone) else null,
                ).joinToString(" · ")
                ActionRow(name, null, summary = Formats.dateTime(context, run.startedAt) + "\n" + result) {
                    if (!run.undone && run.succeeded > 0) TextButton({
                        model.undo(run) { done, skipped -> actions.message(if (skipped == 0) resources.getQuantityString(R.plurals.restored, done, done) else resources.getString(R.string.rule_undo_partial, done, skipped)) }
                    }) { Text(stringResource(R.string.action_undo)) }
                }
            }
        }
    }
}

@HiltViewModel
class RuleEditorViewModel @Inject constructor(handle: SavedStateHandle, private val repository: AutomationRepository) : ViewModel() {
    val id = handle.toRoute<Route.RuleEditor>().id
    private val _rule = MutableStateFlow(Rule(0, "", RuleSpec(), false, null))
    val rule = _rule.asStateFlow()
    private val _preview = MutableStateFlow<Result<List<PlannedAction>>?>(null)
    val preview = _preview.asStateFlow()

    init {
        if (id != 0L) viewModelScope.launch { repository.rule(id)?.let { _rule.value = it } }
    }

    fun set(rule: Rule) { _rule.value = rule }
    fun set(change: (RuleSpec) -> RuleSpec) { _rule.value = _rule.value.let { it.copy(spec = change(it.spec)) } }

    fun runPreview() {
        viewModelScope.launch { _preview.value = runCatching { repository.preview(_rule.value.spec) } }
    }

    fun closePreview() { _preview.value = null }

    fun save(enable: Boolean, onDone: () -> Unit, onLoop: () -> Unit) {
        viewModelScope.launch {
            val rule = _rule.value
            val others = repository.allRules().filter { it.enabled && it.id != rule.id }.map { it.spec }
            if (enable && RulePlanner.wouldLoop(rule.spec, others)) onLoop() else {
                repository.save(rule.copy(name = rule.name.trim(), enabled = enable))
                onDone()
            }
        }
    }

    fun delete(onDone: () -> Unit) {
        viewModelScope.launch { repository.delete(id); onDone() }
    }
}

private data class Template(val title: Int, val spec: RuleSpec)

private val templates = listOf(
    Template(R.string.template_pdfs, RuleSpec(filter = FileFilter(types = setOf(FileType.PDF)), action = RuleAction.MOVE, schedule = RuleSchedule.DAILY)),
    Template(R.string.template_screenshots, RuleSpec(filter = FileFilter(types = setOf(FileType.IMAGE)), grouping = RuleGrouping.YEAR_MONTH, schedule = RuleSchedule.WEEKLY)),
    Template(R.string.template_camera, RuleSpec(filter = FileFilter(types = setOf(FileType.IMAGE, FileType.VIDEO)), grouping = RuleGrouping.YEAR_MONTH, minAgeDays = 7, schedule = RuleSchedule.WEEKLY)),
    Template(R.string.template_backup, RuleSpec(action = RuleAction.COPY, includeSubfolders = true, conflict = ConflictPolicy.SKIP, schedule = RuleSchedule.WEEKLY)),
    Template(R.string.template_rename, RuleSpec(action = RuleAction.RENAME, schedule = RuleSchedule.MANUAL)),
)

@Composable
fun RuleEditorScreen(actions: FileActionsViewModel, onBack: () -> Unit, model: RuleEditorViewModel = hiltViewModel()) {
    val rule by model.rule.collectAsStateWithLifecycle()
    val preview by model.preview.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var picking by remember { mutableStateOf(0) }
    val spec = rule.spec
    val f = spec.filter
    val loop = stringResource(R.string.rule_loop)
    val problem = when (RulePlanner.validate(spec)) {
        RuleProblem.NO_SOURCE -> R.string.rule_no_source
        RuleProblem.NO_DESTINATION -> R.string.rule_no_destination
        RuleProblem.SAME_FOLDER -> R.string.rule_same_folder
        RuleProblem.NOTHING_TO_RENAME -> R.string.rule_rename_hint
        RuleProblem.WOULD_LOOP -> R.string.rule_loop
        null -> null
    }
    val ready = problem == null && rule.name.isNotBlank()
    var extensions by remember(rule.id) { mutableStateOf(f.extensions.joinToString(", ")) }
    LaunchedEffect(rule.id, f.extensions) { if (extensions.isEmpty()) extensions = f.extensions.joinToString(", ") }

    @Composable
    fun label(text: Int) = Text(stringResource(text), Modifier.padding(top = Space.sm), style = MaterialTheme.typography.titleSmall)

    @Composable
    fun <T> chips(options: List<T>, selected: (T) -> Boolean, name: @Composable (T) -> String, pick: (T) -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        options.forEach { FilterChip(selected(it), { pick(it) }, { Text(name(it)) }) }
    }

    PdScaffold(
        stringResource(if (model.id == 0L) R.string.rule_new else R.string.rule_edit), onBack,
        actions = { if (model.id != 0L) PdIconButton(PdIcons.Trash, stringResource(R.string.rule_delete), { model.delete(onBack) }) },
    ) { padding ->
        Column(Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(horizontal = Space.lg, vertical = Space.sm), Arrangement.spacedBy(Space.sm)) {
            if (model.id == 0L && spec == RuleSpec()) {
                Text(stringResource(R.string.rule_templates), style = MaterialTheme.typography.titleSmall)
                templates.forEach { t ->
                    val title = stringResource(t.title)
                    OutlinedButton({ model.set(rule.copy(name = title, spec = t.spec)) }, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small) { Text(title) }
                }
            }
            OutlinedTextField(rule.name, { model.set(rule.copy(name = it)) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.rule_name)) }, singleLine = true)
            label(R.string.rule_action)
            chips(RuleAction.entries, { it == spec.action }, { stringResource(it.label) }) { a -> model.set { it.copy(action = a) } }
            PickerField(stringResource(R.string.rule_source), spec.source.takeIf { it.isNotEmpty() }?.let { actions.displayPath(StorageRef.parse(it)) }, { picking = 1 })
            SwitchRow(stringResource(R.string.search_subfolders), spec.includeSubfolders, { on -> model.set { it.copy(includeSubfolders = on) } })
            if (spec.action != RuleAction.RENAME) {
                PickerField(stringResource(R.string.rule_destination), spec.destination.takeIf { it.isNotEmpty() }?.let { actions.displayPath(StorageRef.parse(it)) }, { picking = 2 })
                label(R.string.rule_grouping)
                chips(RuleGrouping.entries, { it == spec.grouping }, { stringResource(it.label) }) { g -> model.set { it.copy(grouping = g) } }
                label(R.string.rule_conflict)
                chips(listOf(ConflictPolicy.KEEP_BOTH, ConflictPolicy.SKIP, ConflictPolicy.REPLACE), { it == spec.conflict }, { stringResource(when (it) { ConflictPolicy.SKIP -> R.string.conflict_skip; ConflictPolicy.REPLACE -> R.string.conflict_replace; else -> R.string.conflict_keep_both }) }) { c -> model.set { it.copy(conflict = c) } }
                if (spec.conflict == ConflictPolicy.REPLACE) Banner(stringResource(R.string.rule_replace_warning), icon = PdIcons.Warning)
            } else {
                OutlinedTextField(spec.renamePattern, { p -> model.set { it.copy(renamePattern = p) } }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.rename_pattern)) }, supportingText = { Text(stringResource(R.string.rule_rename_hint)) }, singleLine = true)
            }
            label(R.string.filter_type)
            chips(FileType.entries.filter { it != FileType.FOLDER && it != FileType.OTHER }, { it in f.types }, { stringResource(it.label) }) { t -> model.set { it.copy(filter = f.copy(types = if (t in f.types) f.types - t else f.types + t)) } }
            OutlinedTextField(extensions, { text -> extensions = text; model.set { it.copy(filter = f.copy(extensions = text.split(',', ' ').map { e -> e.trim().trimStart('.').lowercase() }.filter { e -> e.isNotEmpty() }.toSet())) } }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.filter_extensions)) }, singleLine = true)
            OutlinedTextField(spec.namePattern, { p -> model.set { it.copy(namePattern = p) } }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.rule_name_pattern)) }, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                @Composable
                fun number(text: Int, value: Long?, modifier: Modifier, change: (Long?) -> Unit) = OutlinedTextField(value?.toString().orEmpty(), { change(it.filter(Char::isDigit).take(7).toLongOrNull()) }, modifier, label = { Text(stringResource(text)) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                number(R.string.rule_min_size, f.minSize?.div(1_000_000), Modifier.weight(1f)) { v -> model.set { it.copy(filter = f.copy(minSize = v?.times(1_000_000))) } }
                number(R.string.rule_max_size, f.maxSize?.div(1_000_000), Modifier.weight(1f)) { v -> model.set { it.copy(filter = f.copy(maxSize = v?.times(1_000_000))) } }
                number(R.string.rule_min_age, spec.minAgeDays.takeIf { it > 0 }?.toLong(), Modifier.weight(1f)) { v -> model.set { it.copy(minAgeDays = v?.toInt() ?: 0) } }
            }
            label(R.string.rule_schedule)
            chips(RuleSchedule.entries, { it == spec.schedule }, { stringResource(it.label) }) { s -> model.set { it.copy(schedule = s) } }
            if (spec.schedule != RuleSchedule.MANUAL) Text(stringResource(R.string.rule_schedule_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            problem?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            Button(model::runPreview, Modifier.fillMaxWidth(), enabled = ready, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.rule_preview)) }
            TextButton({ model.save(rule.enabled, onBack) { actions.message(loop) } }, Modifier.fillMaxWidth(), enabled = ready) { Text(stringResource(R.string.rule_save_only)) }
        }
    }
    if (picking != 0) PickerDialog(stringResource(R.string.picker_choose_folder), true, { ref, _ -> model.set { if (picking == 1) it.copy(source = ref.key) else it.copy(destination = ref.key) }; picking = 0 }, { picking = 0 }, localOnly = true)
    preview?.let { result ->
        PdSheet(model::closePreview) {
            val plan = result.getOrNull()
            SheetTitle(stringResource(R.string.rule_preview), plan?.let { pluralStringResource(R.plurals.rule_affected, it.size, it.size) })
            result.exceptionOrNull()?.let { Text(ErrorText.of(context, it.toErrorKind()), Modifier.padding(horizontal = Space.xl), color = MaterialTheme.colorScheme.error) }
            plan?.take(100)?.forEach { p ->
                ActionRow(p.node.name, null, summary = "→ " + if (spec.action == RuleAction.RENAME) p.newName else actions.displayPath(StorageRef.parse(RulePlanner.target(spec.destination, p.subfolder))))
            }
            if (plan != null) Button({ model.closePreview(); model.save(true, onBack) { actions.message(loop) } }, Modifier.fillMaxWidth().padding(Space.xl), shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.rule_activate)) }
        }
    }
}
