package com.abhishek.phonedrawer.features.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.database.FileTagEntity
import com.abhishek.phonedrawer.core.database.ToolsDao
import com.abhishek.phonedrawer.core.designsystem.PdIconButton
import com.abhishek.phonedrawer.core.designsystem.PdIcons
import com.abhishek.phonedrawer.core.designsystem.Space
import com.abhishek.phonedrawer.core.filesystem.FileNode
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class TagsViewModel @Inject constructor(private val dao: ToolsDao) : ViewModel() {
    val tags = dao.tags()
    val names = dao.tagNames()

    fun set(tag: String, nodes: List<FileNode>, on: Boolean) {
        val clean = tag.trim().take(40)
        if (clean.isEmpty()) return
        viewModelScope.launch {
            if (on) dao.addTags(nodes.map { FileTagEntity(it.key, clean) }) else dao.removeTag(clean, nodes.map { it.key })
        }
    }
}

/** Tags live only in Phone Drawer's database; the files themselves are never modified. */
@Composable
fun TagsDialog(nodes: List<FileNode>, onDismiss: () -> Unit, model: TagsViewModel = hiltViewModel()) {
    val all by model.names.collectAsStateWithLifecycle(emptyList())
    val assigned by model.tags.collectAsStateWithLifecycle(emptyList())
    var entry by remember { mutableStateOf("") }
    val keys = remember(nodes) { nodes.mapTo(HashSet()) { it.key } }
    AlertDialog(
        onDismiss,
        title = { Text(stringResource(R.string.action_tags), style = MaterialTheme.typography.titleLarge) },
        text = {
            Column {
                OutlinedTextField(
                    entry, { entry = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.tag_new)) }, singleLine = true,
                    trailingIcon = { PdIconButton(PdIcons.Plus, stringResource(R.string.action_add), { model.set(entry, nodes, true); entry = "" }, enabled = entry.isNotBlank()) },
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    all.forEach { tag ->
                        val on = assigned.count { it.tag == tag && it.key in keys } == keys.size
                        FilterChip(on, { model.set(tag, nodes, !on) }, { Text(tag) })
                    }
                }
                if (all.isEmpty()) Text(stringResource(R.string.tag_hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.action_done)) } },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    )
}
