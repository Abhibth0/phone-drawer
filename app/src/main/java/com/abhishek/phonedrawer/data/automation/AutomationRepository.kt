package com.abhishek.phonedrawer.data.automation

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.abhishek.phonedrawer.core.common.AppDispatchers
import com.abhishek.phonedrawer.core.common.toErrorKind
import com.abhishek.phonedrawer.core.database.AutomationRuleEntity
import com.abhishek.phonedrawer.core.database.AutomationRunEntity
import com.abhishek.phonedrawer.core.database.ToolsDao
import com.abhishek.phonedrawer.core.datastore.SettingsRepository
import com.abhishek.phonedrawer.core.filesystem.FileNames
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.StorageGateway
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.filesystem.listAll
import com.abhishek.phonedrawer.core.transfer.ConflictPolicy
import com.abhishek.phonedrawer.core.transfer.FileChange
import com.abhishek.phonedrawer.core.transfer.ItemState
import com.abhishek.phonedrawer.core.transfer.TransferControl
import com.abhishek.phonedrawer.core.transfer.TransferEngine
import com.abhishek.phonedrawer.core.transfer.TransferItem
import com.abhishek.phonedrawer.core.transfer.TransferJournal
import com.abhishek.phonedrawer.core.transfer.TransferOptions
import com.abhishek.phonedrawer.core.transfer.TransferRequest
import com.abhishek.phonedrawer.core.transfer.TransferType
import com.abhishek.phonedrawer.data.files.FileEvents
import com.abhishek.phonedrawer.data.transfer.TransferManager
import com.abhishek.phonedrawer.data.trash.TrashRepository
import com.abhishek.phonedrawer.domain.automation.PlannedAction
import com.abhishek.phonedrawer.domain.automation.RuleAction
import com.abhishek.phonedrawer.domain.automation.RulePlanner
import com.abhishek.phonedrawer.domain.automation.RuleSchedule
import com.abhishek.phonedrawer.domain.automation.RuleSpec
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

data class Rule(val id: Long, val name: String, val spec: RuleSpec, val enabled: Boolean, val lastRun: Long?)

@Serializable
data class RuleChange(val from: String, val to: String, val copied: Boolean)

@Singleton
class AutomationRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: ToolsDao,
    private val gateway: StorageGateway,
    private val transfers: TransferManager,
    private val trash: TrashRepository,
    private val events: FileEvents,
    private val settings: SettingsRepository,
    private val dispatchers: AppDispatchers,
) {
    /** One rule at a time, so two rules can never work on the same file. */
    private val running = Mutex()
    val runs = dao.runs()

    fun toRule(e: AutomationRuleEntity): Rule =
        Rule(e.id, e.name, runCatching { SettingsRepository.json.decodeFromString<RuleSpec>(e.spec) }.getOrDefault(RuleSpec()), e.enabled, e.lastRun)

    val rules = dao.rules()
    suspend fun rule(id: Long) = dao.rule(id)?.let(::toRule)
    suspend fun allRules() = dao.rulesNow().map(::toRule)

    suspend fun save(rule: Rule) {
        dao.saveRule(AutomationRuleEntity(rule.id, rule.name, SettingsRepository.json.encodeToString(rule.spec), rule.enabled, rule.lastRun))
        schedule()
    }

    suspend fun setEnabled(id: Long, on: Boolean) {
        dao.setRuleEnabled(id, on)
        schedule()
    }

    suspend fun delete(id: Long) {
        dao.deleteRule(id)
        schedule()
    }

    /** Dry run: exactly what [run] would do right now, without changing anything. */
    suspend fun preview(spec: RuleSpec): List<PlannedAction> = withContext(dispatchers.io) {
        val source = StorageRef.parse(spec.source)
        val root = gateway.requireNode(source)
        val files = ArrayList<FileNode>()
        if (spec.includeSubfolders) {
            gateway.walk(root) { node ->
                if (!node.isDirectory) files += node
                !node.isHidden && files.size < MAX_FILES
            }
        } else {
            files += gateway.listAll(source).filter { !it.isDirectory }
        }
        RulePlanner.plan(spec, files.map { it.copy(parentPath = it.parentPath ?: spec.source) }, System.currentTimeMillis())
    }

    suspend fun run(rule: Rule): AutomationRunEntity = running.withLock {
        withContext(dispatchers.io) {
            val started = System.currentTimeMillis()
            val done = ArrayList<RuleChange>()
            var failed = 0
            var error: String? = null
            try {
                val plan = preview(rule.spec)
                if (rule.spec.action == RuleAction.RENAME) {
                    for (p in plan) {
                        val parent = gateway.parent(p.node.ref) ?: continue
                        runCatching {
                            val name = FileNames.nextAvailable(p.newName) { gateway.child(parent, it) != null }
                            val renamed = gateway.rename(p.node.ref, name)
                            events.publish(FileChange.Relocated(p.node.ref, renamed))
                            done += RuleChange(p.node.key, renamed.key, false)
                        }.onFailure {
                            failed++
                            if (error == null) error = it.toErrorKind().name
                        }
                    }
                } else {
                    for ((sub, group) in plan.groupBy { it.subfolder }) {
                        val folder = ensure(StorageRef.parse(rule.spec.destination), sub)
                        val type = if (rule.spec.action == RuleAction.MOVE) TransferType.MOVE else TransferType.COPY
                        val copied = type == TransferType.COPY
                        val engine = TransferEngine(gateway, MemoryJournal { item -> if (item.resultKey != null && item.state == ItemState.DONE) done += RuleChange(item.sourceKey, item.resultKey, copied) }, transfers::sameVolume)
                        // Automatic runs cannot ask, so an open question is answered with "keep both".
                        val policy = rule.spec.conflict.takeIf { it != ConflictPolicy.ASK } ?: ConflictPolicy.KEEP_BOTH
                        val result = engine.run(TransferRequest(-started, type, group.map { it.node.ref }, folder, TransferOptions(verify = true, conflict = policy)), TransferControl(), events::publish)
                        failed += result.progress.failedFiles
                        if (error == null) error = result.error?.name
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.toErrorKind().name
                failed = maxOf(failed, 1)
            }
            dao.setLastRun(rule.id, started)
            val entity = AutomationRunEntity(ruleId = rule.id, startedAt = started, succeeded = done.size, failed = failed, changes = SettingsRepository.json.encodeToString(done.toList()), error = error)
            // Runs that found nothing to do would only bury the interesting ones.
            if (done.isEmpty() && failed == 0) entity else entity.copy(id = dao.addRun(entity)).also { dao.trimRuns() }
        }
    }

    private fun ensure(root: StorageRef, sub: String): StorageRef {
        var folder = root
        if (sub.isNotEmpty()) for (part in sub.split('/')) folder = gateway.child(folder, part)?.ref ?: gateway.createDirectory(folder, part).ref
        return folder
    }

    private class MemoryJournal(private val onRecord: (TransferItem) -> Unit) : TransferJournal {
        override suspend fun load(jobId: Long) = emptyList<TransferItem>()
        override suspend fun record(jobId: Long, item: TransferItem) = onRecord(item)
    }

    /** Puts files back whose old place is still free; copies go to the Recycle Bin. Returns done and skipped. */
    suspend fun undo(run: AutomationRunEntity): Pair<Int, Int> = running.withLock {
        withContext(dispatchers.io) {
            val changes = SettingsRepository.json.decodeFromString<List<RuleChange>>(run.changes)
            var undone = 0
            for (change in changes.asReversed()) {
                val current = gateway.stat(StorageRef.parse(change.to)) ?: continue
                val ok = runCatching {
                    if (change.copied) {
                        trash.trash(current)
                        true
                    } else {
                        val original = StorageRef.parse(change.from)
                        val folder = gateway.parent(original)
                        val name = change.from.substringAfterLast('/')
                        if (folder == null || gateway.stat(original) != null || gateway.stat(folder) == null) return@runCatching false
                        val back = gateway.moveNative(current.ref, folder, name) ?: return@runCatching false
                        events.publish(FileChange.Relocated(current.ref, back))
                        true
                    }
                }.getOrDefault(false)
                if (ok) undone++
            }
            dao.markUndone(run.id)
            undone to changes.size - undone
        }
    }

    /** Runs whatever is due; called by the periodic worker. */
    suspend fun runDue() {
        if (settings.current().automationPaused) return
        val now = System.currentTimeMillis()
        allRules().filter { it.enabled && RulePlanner.isDue(it.spec.schedule, it.lastRun, now) }.forEach { run(it) }
    }

    suspend fun schedule() {
        val wanted = allRules().any { it.enabled && it.spec.schedule != RuleSchedule.MANUAL } && !settings.current().automationPaused
        val manager = WorkManager.getInstance(context)
        if (!wanted) {
            manager.cancelUniqueWork(WORK)
            return
        }
        val request = PeriodicWorkRequestBuilder<AutomationWorker>(1, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).setRequiresStorageNotLow(true).build()).build()
        manager.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    private companion object {
        const val WORK = "automation"
        const val MAX_FILES = 50_000
    }
}

@HiltWorker
class AutomationWorker @AssistedInject constructor(@Assisted context: Context, @Assisted parameters: WorkerParameters, private val automation: AutomationRepository) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        automation.runDue()
        return Result.success()
    }
}
