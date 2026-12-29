package com.abhishek.phonedrawer.features.common

import com.abhishek.phonedrawer.core.filesystem.FileNode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

data class ClipContent(val nodes: List<FileNode>, val cut: Boolean, val sourceLabel: String)

/** Files picked up with Copy or Cut; survives navigation until pasted or cancelled. */
@Singleton
class ClipboardStore @Inject constructor() {
    private val _content = MutableStateFlow<ClipContent?>(null)
    val content = _content.asStateFlow()

    fun set(content: ClipContent) {
        _content.value = content
    }

    fun clear() {
        _content.value = null
    }
}

/** Lists handed from a file screen to a viewer or tool, too large for navigation arguments. */
@Singleton
class HandoffStore @Inject constructor() {
    /** Neighbours of the opened file, so viewers can swipe or play through them. */
    var siblings: List<FileNode> = emptyList()

    /** Selection passed to batch tools. */
    var selection: List<FileNode> = emptyList()
}
