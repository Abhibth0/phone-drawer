package com.abhishek.phonedrawer.features.home

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.datastore.QuickCategory
import com.abhishek.phonedrawer.core.designsystem.PdIcons
import com.abhishek.phonedrawer.features.common.TypeColors
import com.abhishek.phonedrawer.navigation.Route

val QuickCategory.label: Int
    get() = when (this) {
        QuickCategory.IMAGES -> R.string.cat_images
        QuickCategory.VIDEOS -> R.string.cat_videos
        QuickCategory.AUDIO -> R.string.cat_audio
        QuickCategory.DOWNLOADS -> R.string.cat_downloads
        QuickCategory.DOCUMENTS -> R.string.cat_documents
        QuickCategory.PDF -> R.string.cat_pdf
        QuickCategory.APKS -> R.string.cat_apks
        QuickCategory.ARCHIVES -> R.string.cat_archives
        QuickCategory.MUSIC -> R.string.cat_music
        QuickCategory.SCREENSHOTS -> R.string.cat_screenshots
        QuickCategory.FAVORITES -> R.string.cat_favorites
        QuickCategory.RECENT -> R.string.cat_recent
        QuickCategory.CAMERA -> R.string.cat_camera
        QuickCategory.LARGE_FILES -> R.string.cat_large
        QuickCategory.VAULT -> R.string.cat_vault
        QuickCategory.RECYCLE_BIN -> R.string.cat_bin
    }

val QuickCategory.icon: ImageVector
    get() = when (this) {
        QuickCategory.IMAGES -> PdIcons.Image
        QuickCategory.VIDEOS -> PdIcons.Video
        QuickCategory.AUDIO -> PdIcons.Audio
        QuickCategory.DOWNLOADS -> PdIcons.Download
        QuickCategory.DOCUMENTS -> PdIcons.Document
        QuickCategory.PDF -> PdIcons.Pdf
        QuickCategory.APKS -> PdIcons.Apk
        QuickCategory.ARCHIVES -> PdIcons.Archive
        QuickCategory.MUSIC -> PdIcons.Music
        QuickCategory.SCREENSHOTS -> PdIcons.Screenshot
        QuickCategory.FAVORITES -> PdIcons.Star
        QuickCategory.RECENT -> PdIcons.Clock
        QuickCategory.CAMERA -> PdIcons.Camera
        QuickCategory.LARGE_FILES -> PdIcons.Weight
        QuickCategory.VAULT -> PdIcons.Shield
        QuickCategory.RECYCLE_BIN -> PdIcons.Trash
    }

val QuickCategory.color: Color
    get() = when (this) {
        QuickCategory.IMAGES -> TypeColors.purple
        QuickCategory.VIDEOS -> TypeColors.coral
        QuickCategory.AUDIO -> TypeColors.orange
        QuickCategory.DOWNLOADS -> TypeColors.blue
        QuickCategory.DOCUMENTS -> TypeColors.indigo
        QuickCategory.PDF -> TypeColors.red
        QuickCategory.APKS -> TypeColors.green
        QuickCategory.ARCHIVES -> TypeColors.amber
        QuickCategory.MUSIC -> TypeColors.pink
        QuickCategory.SCREENSHOTS -> TypeColors.teal
        QuickCategory.FAVORITES -> TypeColors.gold
        QuickCategory.RECENT -> TypeColors.cyan
        QuickCategory.CAMERA -> TypeColors.slate
        QuickCategory.LARGE_FILES -> TypeColors.coral
        QuickCategory.VAULT -> TypeColors.indigo
        QuickCategory.RECYCLE_BIN -> TypeColors.slate
    }

val QuickCategory.route: Route
    get() = when (this) {
        QuickCategory.MUSIC -> Route.MusicLibrary
        QuickCategory.FAVORITES -> Route.Favorites
        QuickCategory.VAULT -> Route.Vault
        QuickCategory.RECYCLE_BIN -> Route.RecycleBin
        else -> Route.Category(this)
    }

/** Categories that Android only fills in when the app has full storage access. */
val QuickCategory.needsFullAccess: Boolean
    get() = this in setOf(QuickCategory.DOCUMENTS, QuickCategory.PDF, QuickCategory.APKS, QuickCategory.ARCHIVES, QuickCategory.DOWNLOADS)
