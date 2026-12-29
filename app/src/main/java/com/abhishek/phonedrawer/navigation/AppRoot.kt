package com.abhishek.phonedrawer.navigation

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.datastore.AppSettings
import com.abhishek.phonedrawer.core.datastore.LaunchTab
import com.abhishek.phonedrawer.core.datastore.SettingsRepository
import com.abhishek.phonedrawer.core.designsystem.LocalMotion
import com.abhishek.phonedrawer.core.designsystem.Motion
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.FileNames
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.filesystem.VolumeRepository
import com.abhishek.phonedrawer.core.permissions.StorageAccess
import com.abhishek.phonedrawer.features.audioplayer.MusicViewModel
import com.abhishek.phonedrawer.features.common.ActionHost
import com.abhishek.phonedrawer.features.common.FileActionsViewModel
import com.abhishek.phonedrawer.features.common.LocalFavoriteKeys
import com.abhishek.phonedrawer.features.common.LocalFolderStyles
import com.abhishek.phonedrawer.features.common.UiEvent
import com.abhishek.phonedrawer.features.folders.FoldersViewModel
import com.abhishek.phonedrawer.features.home.HomeViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Something outside the app's own navigation asked to be opened. */
sealed interface LaunchRequest {
    data class External(val uri: String, val mimeType: String?) : LaunchRequest
    data class Path(val path: String) : LaunchRequest
    data object Transfers : LaunchRequest
    data object Player : LaunchRequest
}

@HiltViewModel
class AppViewModel @Inject constructor(
    val access: StorageAccess,
    private val settings: SettingsRepository,
    volumes: VolumeRepository,
) : ViewModel() {
    val volumes = volumes.volumes

    fun notificationsAsked() {
        viewModelScope.launch { settings.update { it.copy(notificationsAsked = true) } }
    }

    fun finishOnboarding() {
        viewModelScope.launch { settings.update { it.copy(onboardingDone = true) } }
    }
}

/** State the root shares with every destination. */
class AppScreens(
    val nav: NavHostController,
    val app: AppViewModel,
    val actions: FileActionsViewModel,
    val home: HomeViewModel,
    val folders: FoldersViewModel,
    val music: MusicViewModel,
    val requestFullAccess: () -> Unit,
    val requestMediaAccess: () -> Unit,
) {
    fun go(route: Route) = nav.navigate(route) { launchSingleTop = true }
    fun back() {
        if (!nav.popBackStack()) go(Route.Main)
    }
}

@Composable
fun AppRoot(settings: AppSettings, request: LaunchRequest?, onRequestHandled: () -> Unit) {
    val context = LocalContext.current
    val resources by rememberUpdatedState(LocalResources.current)
    val nav = rememberNavController()
    val app: AppViewModel = hiltViewModel()
    val actions: FileActionsViewModel = hiltViewModel()
    val home: HomeViewModel = hiltViewModel()
    val folders: FoldersViewModel = hiltViewModel()
    val music: MusicViewModel = hiltViewModel()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableStateOf(settings.launchTab) }

    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { app.access.refresh() }
    val sender = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { actions.onSenderResult(it.resultCode) }
    val screens = remember(nav) {
        AppScreens(
            nav, app, actions, home, folders, music,
            requestFullAccess = {
                if (app.access.fullAccessUsesSettings) {
                    app.access.fullAccessIntents().firstOrNull { intent ->
                        try {
                            context.startActivity(intent)
                            true
                        } catch (_: ActivityNotFoundException) {
                            false
                        }
                    }
                } else {
                    permissions.launch(app.access.legacyPermissions)
                }
            },
            requestMediaAccess = { permissions.launch(app.access.mediaPermissions.toTypedArray()) },
        )
    }

    fun showFolders(open: () -> Unit) {
        tab = LaunchTab.FOLDERS
        nav.popBackStack(Route.Main, inclusive = false)
        open()
    }

    LaunchedEffect(actions) {
        actions.events.collect { event ->
            when (event) {
                is UiEvent.Navigate -> screens.go(event.route)
                is UiEvent.OpenFolder -> showFolders { folders.openFolder(event.folder, event.newTab, event.otherPane) }
                is UiEvent.ShowInFolder -> showFolders { folders.openFolder(event.folder, newTab = false, otherPane = false, highlight = event.highlight) }
                is UiEvent.Launch -> try {
                    context.startActivity(event.intent)
                } catch (_: ActivityNotFoundException) {
                    actions.message(resources.getString(R.string.no_app_found))
                }
                is UiEvent.LaunchSender -> sender.launch(IntentSenderRequest.Builder(event.sender).build())
                is UiEvent.Message -> scope.launch {
                    snackbar.currentSnackbarData?.dismiss()
                    val result = snackbar.showSnackbar(event.text, event.actionLabel, duration = if (event.actionLabel != null) SnackbarDuration.Long else SnackbarDuration.Short)
                    if (result == SnackbarResult.ActionPerformed) event.action?.invoke()
                }
            }
        }
    }
    LaunchedEffect(request, settings.onboardingDone) {
        if (request == null || !settings.onboardingDone) return@LaunchedEffect
        when (request) {
            is LaunchRequest.External -> actions.open(externalNode(context as Activity, request))
            is LaunchRequest.Path -> actions.openPath(request.path)
            LaunchRequest.Transfers -> screens.go(Route.Transfers)
            LaunchRequest.Player -> screens.go(Route.MusicPlayer)
        }
        onRequestHandled()
    }

    val active by actions.active.collectAsStateWithLifecycle()
    val asking = active != null && !settings.notificationsAsked && settings.onboardingDone
    LaunchedEffect(asking) {
        if (!asking || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return@LaunchedEffect
        // Short jobs show no notification, so they are no reason to ask.
        delay(1_200)
        app.notificationsAsked()
        permissions.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
    }

    val styles by actions.folderStyles.collectAsStateWithLifecycle()
    val favorites by actions.favorites.collectAsStateWithLifecycle()
    val motion = LocalMotion.current
    CompositionLocalProvider(LocalFolderStyles provides styles, LocalFavoriteKeys provides favorites) {
        AppLock(settings.appLock) {
        Box(Modifier.fillMaxSize()) {
            val start: Route = remember { if (settings.onboardingDone) Route.Main else Route.Onboarding }
            NavHost(
                nav, start, Modifier.fillMaxSize(),
                enterTransition = { if (motion) fadeIn(tween(Motion.STANDARD)) + slideInHorizontally(tween(Motion.LARGE)) { it / 10 } else fadeIn(tween(0)) },
                exitTransition = { fadeOut(tween(if (motion) Motion.STANDARD else 0)) },
                popEnterTransition = { fadeIn(tween(if (motion) Motion.STANDARD else 0)) },
                popExitTransition = { if (motion) fadeOut(tween(Motion.STANDARD)) + slideOutHorizontally(tween(Motion.LARGE)) { it / 10 } else fadeOut(tween(0)) },
            ) { appGraph(screens, tab = { tab }, onTab = { tab = it }) }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding().padding(bottom = 76.dp))
        }
        ActionHost(actions)
        }
    }
}

/** A file another app handed over; it is only ever read through the granted content URI. */
private fun externalNode(activity: Activity, request: LaunchRequest.External): FileNode {
    val uri = android.net.Uri.parse(request.uri)
    var name: String? = null
    var size = 0L
    runCatching {
        activity.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME, android.provider.OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                name = c.getString(0)
                size = if (c.isNull(1)) 0 else c.getLong(1)
            }
        }
    }
    val type = request.mimeType ?: runCatching { activity.contentResolver.getType(uri) }.getOrNull()
    return FileNode(StorageRef.Media(request.uri), FileNames.sanitize(name ?: uri.lastPathSegment ?: "file"), false, size, mimeType = type, canWrite = false)
}
