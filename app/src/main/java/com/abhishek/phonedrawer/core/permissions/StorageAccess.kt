package com.abhishek.phonedrawer.core.permissions

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

enum class AccessLevel {
    /** No storage permission; only folders granted through the picker work. */
    NONE,

    /** Media permission only: categories show media, files open read-only. */
    MEDIA_ONLY,

    /** Complete file management. */
    FULL,
}

@Singleton
class StorageAccess @Inject constructor(@ApplicationContext private val context: Context) {
    private val _level = MutableStateFlow(read())
    val level = _level.asStateFlow()

    /** Called whenever the app returns to the foreground, because access can change in Settings. */
    fun refresh() {
        _level.value = read()
    }

    val hasFullAccess get() = _level.value == AccessLevel.FULL

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    private fun read(): AccessLevel = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager() -> AccessLevel.FULL
        Build.VERSION.SDK_INT < Build.VERSION_CODES.R &&
            granted(Manifest.permission.WRITE_EXTERNAL_STORAGE) -> AccessLevel.FULL
        mediaPermissions.any(::granted) -> AccessLevel.MEDIA_ONLY
        else -> AccessLevel.NONE
    }

    /** Runtime permissions for limited access on this Android version. */
    val mediaPermissions: List<String>
        get() = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> listOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_AUDIO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
            )
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> listOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_AUDIO,
            )
            else -> listOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }

    /** Android 11+ grants all-files access from a Settings page; older versions use a dialog. */
    val fullAccessUsesSettings get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    val legacyPermissions = arrayOf(
        Manifest.permission.READ_EXTERNAL_STORAGE,
        Manifest.permission.WRITE_EXTERNAL_STORAGE,
    )

    /** Candidates in order of preference; some manufacturers lack the per-app page. */
    fun fullAccessIntents(): List<Intent> {
        val app = Uri.fromParts("package", context.packageName, null)
        return buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                add(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, app))
                add(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
            add(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app))
        }
    }
}
