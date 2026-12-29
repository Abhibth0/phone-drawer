package com.abhishek.phonedrawer.data.transfer

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.archive.ArchiveEngine
import com.abhishek.phonedrawer.core.archive.ArchiveFormat
import com.abhishek.phonedrawer.core.archive.ArchiveMonitor
import com.abhishek.phonedrawer.core.archive.Placement
import com.abhishek.phonedrawer.core.common.AppDispatchers
import com.abhishek.phonedrawer.core.common.AppScope
import com.abhishek.phonedrawer.core.common.Diagnostics
import com.abhishek.phonedrawer.core.common.ErrorKind
import com.abhishek.phonedrawer.core.common.StorageException
import com.abhishek.phonedrawer.core.common.stopsJob
import com.abhishek.phonedrawer.core.common.toErrorKind
import com.abhishek.phonedrawer.core.database.TransferDao
import com.abhishek.phonedrawer.core.database.TransferItemEntity
import com.abhishek.phonedrawer.core.database.TransferJobEntity
import com.abhishek.phonedrawer.core.datastore.ConflictDefault
import com.abhishek.phonedrawer.core.datastore.SettingsRepository
import com.abhishek.phonedrawer.core.filesystem.FileNames
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.StorageGateway
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.filesystem.VolumeRepository
import com.abhishek.phonedrawer.core.filesystem.localPath
import com.abhishek.phonedrawer.core.transfer.Conflict
import com.abhishek.phonedrawer.core.transfer.ConflictAction
import com.abhishek.phonedrawer.core.transfer.ConflictDecision
import com.abhishek.phonedrawer.core.transfer.ConflictPolicy
import com.abhishek.phonedrawer.core.transfer.FileChange
import com.abhishek.phonedrawer.core.transfer.ItemState
import com.abhishek.phonedrawer.core.transfer.JobState
import com.abhishek.phonedrawer.core.transfer.TransferControl
import com.abhishek.phonedrawer.core.transfer.TransferEngine
import com.abhishek.phonedrawer.core.transfer.TransferItem
import com.abhishek.phonedrawer.core.transfer.TransferJournal
import com.abhishek.phonedrawer.core.transfer.TransferOptions
import com.abhishek.phonedrawer.core.transfer.TransferOutcome
import com.abhishek.phonedrawer.core.transfer.TransferProgress
import com.abhishek.phonedrawer.core.transfer.TransferRequest
import com.abhishek.phonedrawer.core.transfer.TransferService
import com.abhishek.phonedrawer.core.transfer.TransferType
import com.abhishek.phonedrawer.data.files.FileEvents
import com.abhishek.phonedrawer.data.trash.TrashRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

data class ActiveTransfer(
    val jobId: Long,
    val type: TransferType,
    val state: JobState,
    val sourceLabel: String,
    val targetLabel: String,
    val progress: TransferProgress = TransferProgress(),
    /** Bytes per second over the last few seconds; 0 until it is known. */
    val speed: Long = 0,
) {
    val remainingSeconds: Long?
        get() = if (speed > 0 && progress.totalBytes > 0) (progress.totalBytes - progress.doneBytes).coerceAtLeast(0) / speed else null
}

class ConflictPrompt(val conflict: Conflict, private val answer: CompletableDeferred<ConflictDecision>) {
    fun decide(decision: ConflictDecision) {
        answer.complete(decision)
    }
}

/** Runs queued jobs one after another and records every step, so work survives process death. */
@Singleton
class TransferManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: TransferDao,
    private val gateway: StorageGateway,
    private val archives: ArchiveEngine,
    private val trash: TrashRepository,
    private val volumes: VolumeRepository,
    private val events: FileEvents,
    private val settings: SettingsRepository,
    private val dispatchers: AppDispatchers,
    @AppScope private val scope: CoroutineScope,
) {
    private val journal = object : TransferJournal {
        override suspend fun load(jobId: Long) = dao.items(jobId).map { it.toModel() }
        override suspend fun record(jobId: Long, item: TransferItem) = dao.putItem(item.toEntity(jobId))
    }
    private val engine = TransferEngine(gateway, journal, ::sameVolume)

    private val _active = MutableStateFlow<ActiveTransfer?>(null)
    val active = _active.asStateFlow()

    private val _conflict = MutableStateFlow<ConflictPrompt?>(null)
    val conflict = _conflict.asStateFlow()

    /** Finished jobs, for a snackbar on whichever screen is open. */
    private val _finished = MutableSharedFlow<TransferJobEntity>(extraBufferCapacity = 16)
    val finished = _finished.asSharedFlow()

    val jobs: Flow<List<TransferJobEntity>> = dao.jobs()
    fun job(id: Long) = dao.job(id)
    fun failedItems(id: Long) = dao.failedItems(id)

    private val passwords = ConcurrentHashMap<Long, CharArray>()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val ready = CompletableDeferred<Unit>()

    @Volatile private var control: TransferControl? = null
    @Volatile private var running: Job? = null
    @Volatile private var interrupting = false

    init {
        scope.launch {
            // Whatever was active when the process ended is offered for retry instead of silently resumed.
            dao.inStates(JobState.entries.filter { it.isActive }.map { it.name }).forEach {
                dao.updateJob(it.copy(state = JobState.INTERRUPTED.name))
            }
            ready.complete(Unit)
            while (true) {
                val next = dao.nextQueued()
                if (next == null) wake.receive() else runCatching { execute(next) }.onFailure { if (it is CancellationException) currentCoroutineContext().ensureActive() }
            }
        }
    }

    fun sameVolume(a: StorageRef, b: StorageRef): Boolean {
        val rootA = a.localPath?.let(volumes::rootOf)
        return rootA != null && rootA == b.localPath?.let(volumes::rootOf)
    }

    suspend fun enqueue(
        type: TransferType,
        sources: List<FileNode>,
        target: StorageRef?,
        conflict: ConflictPolicy? = null,
        archive: com.abhishek.phonedrawer.core.transfer.ArchiveOptions? = null,
        password: CharArray? = null,
    ): Long {
        ready.await()
        val s = settings.current()
        val options = TransferOptions(
            verify = s.verifyCopies,
            conflict = conflict ?: when (s.conflictDefault) {
                ConflictDefault.ASK -> ConflictPolicy.ASK
                ConflictDefault.KEEP_BOTH -> ConflictPolicy.KEEP_BOTH
                ConflictDefault.SKIP -> ConflictPolicy.SKIP
                ConflictDefault.REPLACE -> ConflictPolicy.REPLACE
            },
            archive = archive?.copy(encrypted = password != null),
        )
        val id = dao.insertJob(
            TransferJobEntity(
                type = type.name,
                state = JobState.QUEUED.name,
                sourceLabel = if (sources.size == 1) {
                    sources.first().name
                } else {
                    context.resources.getQuantityString(R.plurals.items, sources.size, sources.size)
                },
                targetKey = target?.key,
                targetLabel = target?.let(volumes::displayPath).orEmpty(),
                sources = SettingsRepository.json.encodeToString(sources.map { it.key }),
                options = SettingsRepository.json.encodeToString(options),
                createdAt = System.currentTimeMillis(),
            ),
        )
        password?.let { passwords[id] = it }
        wake.trySend(Unit)
        return id
    }

    /** Suspends until the job has ended, for callers such as automation that need the result. */
    suspend fun await(id: Long): TransferJobEntity? = dao.job(id).first {
        it == null || JobState.valueOf(it.state).let { s -> s.isFinished || s == JobState.INTERRUPTED }
    }

    fun pause() {
        control?.pause()
        _active.update { it?.copy(state = JobState.PAUSED, speed = 0) }
        persistState(JobState.PAUSED)
    }

    fun resume() {
        control?.resume()
        _active.update { it?.copy(state = JobState.RUNNING) }
        persistState(JobState.RUNNING)
    }

    private fun persistState(state: JobState) {
        val id = _active.value?.jobId ?: return
        scope.launch { dao.setState(id, state.name) }
    }

    fun cancel(id: Long) {
        if (_active.value?.jobId == id) {
            running?.cancel(CancellationException("Cancelled by user"))
        } else {
            scope.launch { dao.setState(id, JobState.CANCELLED.name) }
        }
    }

    /** Android ended our background time; stop cleanly and let the user continue later. */
    fun interrupt() {
        interrupting = true
        running?.cancel(CancellationException("Interrupted by the system"))
    }

    fun retry(id: Long) {
        scope.launch {
            val job = dao.jobNow(id) ?: return@launch
            if (!JobState.valueOf(job.state).canRetry) return@launch
            dao.updateJob(job.copy(state = JobState.QUEUED.name, error = null, errorAmount = 0, finishedAt = null))
            wake.trySend(Unit)
        }
    }

    fun setPassword(id: Long, password: CharArray) {
        passwords[id] = password
    }

    fun remove(id: Long) {
        scope.launch {
            discard(id)
            dao.deleteJob(id)
        }
    }

    fun clearFinished() {
        scope.launch {
            val states = JobState.entries.filter { it.isFinished }.map { it.name }
            dao.inStates(states).forEach { discard(it.id) }
            dao.deleteInStates(states)
        }
    }

    private suspend fun discard(id: Long) = withContext(dispatchers.io) {
        engine.discardPartials(id, dao.items(id).map { it.toModel() })
    }

    private suspend fun execute(entity: TransferJobEntity) = supervisorScope {
        val type = TransferType.valueOf(entity.type)
        val meter = SpeedMeter()
        var lastPersist = 0L
        interrupting = false
        _active.value = ActiveTransfer(entity.id, type, JobState.SCANNING, entity.sourceLabel, entity.targetLabel)
        dao.setState(entity.id, JobState.SCANNING.name)

        val steering = TransferControl { ask(entity.id, it) }
        control = steering
        val notifier = launch {
            // Short jobs finish before a notification would be useful.
            delay(500)
            startService()
        }
        val persister = launch {
            while (true) {
                delay(1_000)
                _active.value?.takeIf { it.jobId == entity.id }?.let { persist(entity.id, it.progress) }
            }
        }
        val report: (TransferProgress) -> Unit = { p ->
            val now = System.nanoTime()
            meter.add(now, p.doneBytes)
            // The UI cannot show more than a few updates per second.
            if (now - lastPersist > 80_000_000 || p.fraction >= 1f) {
                lastPersist = now
                _active.update { current ->
                    current?.copy(
                        progress = p,
                        speed = meter.speed(),
                        state = when {
                            current.state == JobState.PAUSED || current.state == JobState.WAITING -> current.state
                            p.scanning -> JobState.SCANNING
                            else -> JobState.RUNNING
                        },
                    )
                }
            }
        }
        val request = TransferRequest(
            jobId = entity.id,
            type = type,
            sources = SettingsRepository.json.decodeFromString<List<String>>(entity.sources).map(StorageRef::parse),
            target = entity.targetKey?.let(StorageRef::parse),
            options = SettingsRepository.json.decodeFromString(entity.options),
        )
        val work = async(dispatchers.io) {
            when (type) {
                TransferType.COPY, TransferType.MOVE -> engine.run(request, steering, events::publish, report)
                TransferType.DELETE -> removeAll(request, steering, report) { node ->
                    gateway.deleteRecursively(node) { steeringCheck(steering) }
                    events.publish(FileChange.Removed(node.ref))
                }
                TransferType.TRASH -> removeAll(request, steering, report) { trash.trash(it) }
                TransferType.COMPRESS -> compress(request, steering, report)
                TransferType.EXTRACT -> extract(request, steering, report)
            }
        }
        running = work
        val outcome = try {
            work.await()
        } catch (e: CancellationException) {
            currentCoroutineContext().ensureActive()
            TransferOutcome(
                if (interrupting) JobState.INTERRUPTED else JobState.CANCELLED,
                progress = _active.value?.progress ?: TransferProgress(),
            )
        } catch (e: Throwable) {
            Diagnostics.record("transfer", e)
            TransferOutcome(
                JobState.FAILED, e.toErrorKind(), (e as? StorageException)?.amount ?: 0,
                _active.value?.progress ?: TransferProgress(),
            )
        }
        outcome.error?.let { Diagnostics.record("transfer ${type.name}", it) }
        notifier.cancel()
        persister.cancel()
        running = null
        control = null
        _conflict.value = null
        if (outcome.state != JobState.INTERRUPTED && outcome.error != ErrorKind.WRONG_PASSWORD) {
            passwords.remove(entity.id)?.fill('\u0000')
        }
        if (outcome.state == JobState.CANCELLED) discard(entity.id)
        val p = outcome.progress
        val finishedJob = (dao.jobNow(entity.id) ?: entity).copy(
            state = outcome.state.name,
            error = outcome.error?.name,
            errorAmount = outcome.errorAmount,
            finishedAt = System.currentTimeMillis(),
            totalBytes = p.totalBytes, doneBytes = p.doneBytes, totalFiles = p.totalFiles, doneFiles = p.doneFiles,
            failedFiles = p.failedFiles, skippedFiles = p.skippedFiles,
        )
        dao.updateJob(finishedJob)
        _active.value = null
        _finished.tryEmit(finishedJob)
        volumes.refresh()
    }

    private suspend fun persist(id: Long, p: TransferProgress) {
        dao.jobNow(id)?.let {
            dao.updateJob(
                it.copy(
                    totalBytes = p.totalBytes, doneBytes = p.doneBytes, totalFiles = p.totalFiles,
                    doneFiles = p.doneFiles, failedFiles = p.failedFiles, skippedFiles = p.skippedFiles,
                ),
            )
        }
    }

    private suspend fun ask(jobId: Long, conflict: Conflict): ConflictDecision {
        val answer = CompletableDeferred<ConflictDecision>()
        _active.update { it?.copy(state = JobState.WAITING, speed = 0) }
        dao.setState(jobId, JobState.WAITING.name)
        _conflict.value = ConflictPrompt(conflict, answer)
        try {
            return answer.await()
        } finally {
            _conflict.value = null
            _active.update { it?.copy(state = JobState.RUNNING) }
        }
    }

    private fun steeringCheck(control: TransferControl) {
        if (control.isPaused) runBlocking(running ?: Job()) { control.checkpoint() }
        running?.ensureActive()
    }

    private suspend fun removeAll(
        request: TransferRequest,
        control: TransferControl,
        report: (TransferProgress) -> Unit,
        action: suspend (FileNode) -> Unit,
    ): TransferOutcome {
        var progress = TransferProgress(totalFiles = request.sources.size)
        var error: ErrorKind? = null
        for (ref in request.sources) {
            control.checkpoint()
            val node = gateway.stat(ref)
            if (node == null) {
                // Already gone, for example on a retry: the goal is reached.
                progress = progress.copy(doneFiles = progress.doneFiles + 1)
                report(progress)
                continue
            }
            progress = progress.copy(currentName = node.name)
            report(progress)
            progress = try {
                action(node)
                progress.copy(doneFiles = progress.doneFiles + 1)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val kind = e.toErrorKind()
                if (error == null) error = kind
                journal.record(request.jobId, TransferItem(ref.key, node.name, ItemState.FAILED, error = kind))
                progress.copy(failedFiles = progress.failedFiles + 1)
            }
            report(progress)
            if (error?.stopsJob == true) break
        }
        val state = when {
            progress.failedFiles == 0 -> JobState.COMPLETED
            progress.doneFiles > 0 -> JobState.PARTIAL
            else -> JobState.FAILED
        }
        return TransferOutcome(state, error, progress = progress)
    }

    private inner class Monitor(
        private val control: TransferControl,
        private val job: Job,
        private var progress: TransferProgress,
        private val report: (TransferProgress) -> Unit,
    ) : ArchiveMonitor {
        val current get() = progress
        override fun check() {
            job.ensureActive()
            if (control.isPaused) runBlocking(job) { control.checkpoint() }
        }

        override fun entry(name: String, size: Long) {
            progress = progress.copy(
                currentName = name.substringAfterLast('/'), currentBytes = 0, currentTotal = size.coerceAtLeast(0),
                doneFiles = progress.doneFiles + 1,
                totalFiles = maxOf(progress.totalFiles, progress.doneFiles + 1),
            )
            report(progress)
        }

        override fun bytes(count: Long) {
            progress = progress.copy(currentBytes = progress.currentBytes + count, doneBytes = progress.doneBytes + count)
            report(progress)
        }
    }

    private suspend fun compress(request: TransferRequest, control: TransferControl, report: (TransferProgress) -> Unit): TransferOutcome {
        val options = request.options.archive ?: throw StorageException(ErrorKind.UNSUPPORTED)
        val target = request.target ?: throw StorageException(ErrorKind.INVALID_DESTINATION)
        val password = passwords[request.jobId]
        if (options.encrypted && password == null) throw StorageException(ErrorKind.PASSWORD_REQUIRED)
        val sources = request.sources.map(gateway::requireNode)
        var bytes = 0L
        var files = 0
        report(TransferProgress(scanning = true))
        sources.forEach { root ->
            gateway.walk(root) {
                if (!it.isDirectory) {
                    bytes += it.size
                    files++
                }
                true
            }
        }
        val monitor = Monitor(control, currentCoroutineContext().job, TransferProgress(totalBytes = bytes, totalFiles = files), report)
        val format = ArchiveFormat.byExtension(options.format)
        val result = archives.create(sources, target, options.name, format, options.level, password, monitor)
        events.publish(FileChange.Created(result))
        return TransferOutcome(JobState.COMPLETED, progress = monitor.current)
    }

    private suspend fun extract(request: TransferRequest, control: TransferControl, report: (TransferProgress) -> Unit): TransferOutcome {
        val options = request.options.archive ?: throw StorageException(ErrorKind.UNSUPPORTED)
        val target = request.target ?: throw StorageException(ErrorKind.INVALID_DESTINATION)
        val password = passwords[request.jobId]
        val job = currentCoroutineContext().job
        var policy = request.options.conflict
        var skipped = 0
        var progress = TransferProgress(scanning = true)
        report(progress)
        for (source in request.sources) {
            val node = gateway.requireNode(source)
            withLocalFile(node) { archive ->
                val listing = archives.list(archive, password)
                if (listing.encrypted && password == null) throw StorageException(ErrorKind.PASSWORD_REQUIRED)
                val chosen = listing.entries.filter { e ->
                    !e.isDirectory && (options.entries.isEmpty() || options.entries.any { e.path == it || e.path.startsWith("$it/") })
                }
                val needed = chosen.sumOf { it.size.coerceAtLeast(0) }
                val free = gateway.freeSpace(target)
                if (free != null && needed > free) throw StorageException(ErrorKind.STORAGE_FULL, amount = needed - free)
                val folder = if (options.intoNewFolder) {
                    val name = FileNames.nextAvailable(FileNames.split(node.name).first, true) { gateway.child(target, it) != null }
                    gateway.createDirectory(target, name).ref
                } else {
                    target
                }
                val monitor = Monitor(
                    control, job,
                    progress.copy(
                        scanning = false,
                        totalBytes = progress.totalBytes + needed,
                        totalFiles = progress.totalFiles + chosen.size,
                    ),
                    report,
                )
                try {
                    archives.extract(archive, folder, password, options.entries.toSet(), monitor) { existing, incoming, parent ->
                        val decision = when (policy) {
                            ConflictPolicy.REPLACE -> ConflictDecision(ConflictAction.REPLACE)
                            ConflictPolicy.SKIP -> ConflictDecision(ConflictAction.SKIP)
                            ConflictPolicy.KEEP_BOTH -> ConflictDecision(ConflictAction.KEEP_BOTH)
                            ConflictPolicy.ASK -> runBlocking(job) {
                                val file = FileNode(StorageRef.Local(incoming.path), incoming.name, false, incoming.size.coerceAtLeast(0), incoming.modified)
                                control.resolve(Conflict(file, existing, parent))
                            }
                        }
                        if (decision.applyToAll) {
                            when (decision.action) {
                                ConflictAction.REPLACE -> policy = ConflictPolicy.REPLACE
                                ConflictAction.SKIP -> policy = ConflictPolicy.SKIP
                                ConflictAction.KEEP_BOTH -> policy = ConflictPolicy.KEEP_BOTH
                                else -> Unit
                            }
                        }
                        when (decision.action) {
                            ConflictAction.REPLACE -> Placement(existing.name, replace = true)
                            ConflictAction.SKIP -> {
                                skipped++
                                null
                            }
                            ConflictAction.KEEP_BOTH, ConflictAction.RENAME -> Placement(
                                FileNames.nextAvailable(decision.newName ?: existing.name) { gateway.child(parent, it) != null },
                                replace = false,
                            )
                            ConflictAction.CANCEL -> throw CancellationException("Cancelled in conflict dialog")
                        }
                    }
                } finally {
                    // Also after a failure: files extracted so far exist and should be visible.
                    events.publish(FileChange.Created(folder))
                    if (!options.intoNewFolder) {
                        listing.entries.map { it.path.substringBefore('/') }.distinct().take(200)
                            .mapNotNull { gateway.child(folder, it) }.forEach { events.publish(FileChange.Created(it.ref)) }
                    }
                }
                progress = monitor.current
            }
        }
        return TransferOutcome(JobState.COMPLETED, progress = progress.copy(skippedFiles = skipped))
    }

    /** Archive libraries need random access, so documents without a path are copied to private storage first. */
    suspend fun <T> withLocalFile(node: FileNode, block: suspend (File) -> T): T {
        node.ref.localPath?.let { return block(File(it)) }
        val dir = File(context.cacheDir, "archives").apply { mkdirs() }
        if (node.size > dir.usableSpace) throw StorageException(ErrorKind.STORAGE_FULL, amount = node.size - dir.usableSpace)
        val copy = File(dir, "${System.nanoTime()}-${FileNames.sanitize(node.name)}")
        try {
            gateway.openInput(node.ref).use { input -> copy.outputStream().use { input.copyTo(it, 256 * 1024) } }
            return block(copy)
        } finally {
            copy.delete()
        }
    }

    private fun startService() {
        // Refused when the app is already in the background; the job then continues without the
        // extra protection and, if the process is stopped, is offered for retry.
        runCatching { ContextCompat.startForegroundService(context, Intent(context, TransferService::class.java)) }
    }

    private fun TransferItemEntity.toModel() = TransferItem(
        sourceKey, name, ItemState.valueOf(state), targetFolderKey, targetName, resultKey, size, sourceModified,
        error?.let { runCatching { ErrorKind.valueOf(it) }.getOrNull() },
    )

    private fun TransferItem.toEntity(jobId: Long) = TransferItemEntity(
        jobId, sourceKey, name, state.name, targetFolderKey, targetName, resultKey, size, sourceModified, error?.name,
    )
}

/** Average throughput over a sliding window, which is steadier than the last buffer's speed. */
class SpeedMeter(private val windowNanos: Long = 4_000_000_000) {
    private val samples = ArrayDeque<Pair<Long, Long>>()

    fun add(now: Long, bytes: Long) {
        if (samples.isNotEmpty() && bytes < samples.last().second) samples.clear()
        if (samples.isEmpty() || now - samples.last().first > 100_000_000) samples.addLast(now to bytes)
        while (samples.size > 2 && now - samples.first().first > windowNanos) samples.removeFirst()
    }

    fun speed(): Long {
        if (samples.size < 2) return 0
        val (t0, b0) = samples.first()
        val (t1, b1) = samples.last()
        return if (t1 <= t0) 0 else ((b1 - b0) * 1_000_000_000.0 / (t1 - t0)).toLong()
    }
}
