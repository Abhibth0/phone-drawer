package com.abhishek.phonedrawer.features.settings

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.common.AppDispatchers
import com.abhishek.phonedrawer.core.common.ErrorText
import com.abhishek.phonedrawer.core.database.ExcludedFolderEntity
import com.abhishek.phonedrawer.core.database.FileAssociationEntity
import com.abhishek.phonedrawer.core.database.LibraryDao
import com.abhishek.phonedrawer.core.database.MediaDao
import com.abhishek.phonedrawer.core.database.SearchDao
import com.abhishek.phonedrawer.core.database.ToolsDao
import com.abhishek.phonedrawer.core.datastore.AppSettings
import com.abhishek.phonedrawer.core.datastore.SettingsRepository
import com.abhishek.phonedrawer.core.media.ThumbnailCache
import com.abhishek.phonedrawer.data.files.BackupPart
import com.abhishek.phonedrawer.data.files.BackupRepository
import com.abhishek.phonedrawer.data.search.IndexRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: SettingsRepository,
    private val library: LibraryDao,
    private val search: SearchDao,
    private val media: MediaDao,
    private val tools: ToolsDao,
    private val index: IndexRepository,
    private val thumbnails: ThumbnailCache,
    private val backup: BackupRepository,
    private val dispatchers: AppDispatchers,
) : ViewModel() {
    val excluded = library.excludedFolders()
    val associations = tools.associations()
    val indexStatus = index.status
    val indexedFiles = index.fileCount
    private val _cacheSize = MutableStateFlow(0L)
    val cacheSize = _cacheSize.asStateFlow()
    private val _message = MutableStateFlow<String?>(null)
    val message = _message.asStateFlow()

    init {
        viewModelScope.launch { _cacheSize.value = withContext(dispatchers.io) { thumbnails.size() } }
    }

    fun update(change: (AppSettings) -> AppSettings) {
        viewModelScope.launch { repository.update(change) }
    }

    fun messageShown() { _message.value = null }
    private fun done(text: Int) { _message.value = context.getString(text) }

    fun clearSearchHistory() { viewModelScope.launch { search.clearHistory(); done(R.string.cleared) } }
    fun clearRecent() { viewModelScope.launch { library.clearOpened(); done(R.string.cleared) } }
    fun clearPlayback() { viewModelScope.launch { media.clearHistory(); done(R.string.cleared) } }
    fun clearThumbnails() { viewModelScope.launch { withContext(dispatchers.io) { thumbnails.clear() }; _cacheSize.value = 0; done(R.string.cleared) } }
    fun rebuildIndex() { viewModelScope.launch { index.rebuild() } }

    fun setIndexing(on: Boolean) = viewModelScope.launch {
        repository.update { it.copy(searchIndexing = on) }
        if (on) index.rebuild() else index.clear()
    }

    fun setContentIndexing(on: Boolean) = viewModelScope.launch {
        repository.update { it.copy(contentIndexing = on) }
        if (on) index.rebuild() else index.clearContent()
    }

    fun exclude(path: String) = viewModelScope.launch { library.addExcluded(ExcludedFolderEntity(path)); index.removeTree(path) }
    fun include(path: String) = viewModelScope.launch { library.removeExcluded(path); index.addTree(path) }
    fun associate(extension: String, target: String) = viewModelScope.launch { tools.saveAssociation(FileAssociationEntity(extension.trim().trimStart('.').lowercase(), target)) }
    fun removeAssociation(extension: String) = viewModelScope.launch { tools.removeAssociation(extension) }

    fun export(target: Uri, parts: Set<BackupPart>) = viewModelScope.launch {
        runCatching { backup.export(target, parts) }.onSuccess { done(R.string.backup_exported) }.onFailure { _message.value = ErrorText.of(context, it) }
    }

    fun import(source: Uri) = viewModelScope.launch {
        runCatching { backup.import(source) }.onSuccess { done(if (it.isEmpty()) R.string.backup_nothing else R.string.backup_imported) }.onFailure { _message.value = ErrorText.of(context, it) }
    }
}
