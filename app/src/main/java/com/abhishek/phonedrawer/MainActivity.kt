package com.abhishek.phonedrawer

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.abhishek.phonedrawer.core.common.AppLocale
import com.abhishek.phonedrawer.core.datastore.SettingsRepository
import com.abhishek.phonedrawer.core.designsystem.PhoneDrawerTheme
import com.abhishek.phonedrawer.core.designsystem.isDarkTheme
import com.abhishek.phonedrawer.core.permissions.StorageAccess
import com.abhishek.phonedrawer.navigation.AppRoot
import com.abhishek.phonedrawer.navigation.LaunchRequest
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Inject

/** FragmentActivity because the biometric prompt still requires it. */
@AndroidEntryPoint
class MainActivity : FragmentActivity() {
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var access: StorageAccess

    private val launch = MutableStateFlow<LaunchRequest?>(null)

    /** Lets the video player react when the system shrinks the window. */
    val inPictureInPicture = MutableStateFlow(false)
    var onLeaveHint: (() -> Unit)? = null

    override fun attachBaseContext(base: Context) = super.attachBaseContext(AppLocale.wrap(base))

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        // Leaves as soon as the settings are read, so the first frame already has the right theme.
        splash.setKeepOnScreenCondition { settings.loaded.value == null }
        enableEdgeToEdge()
        if (savedInstanceState == null) launch.value = parse(intent)
        setContent {
            val current by settings.loaded.collectAsStateWithLifecycle()
            val loaded = current ?: return@setContent
            val dark = isDarkTheme(loaded.theme)
            LaunchedEffect(dark) {
                val bars = WindowCompat.getInsetsController(window, window.decorView)
                bars.isAppearanceLightStatusBars = !dark
                bars.isAppearanceLightNavigationBars = !dark
            }
            PhoneDrawerTheme(loaded) {
                val request by launch.collectAsStateWithLifecycle()
                AppRoot(loaded, request, onRequestHandled = { launch.value = null })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        launch.value = parse(intent)
    }

    override fun onStart() {
        super.onStart()
        access.refresh()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        onLeaveHint?.invoke()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPictureInPicture.value = isInPictureInPictureMode
    }

    /** Other apps can start this activity, so only expected shapes are accepted. */
    private fun parse(intent: Intent?): LaunchRequest? = when (intent?.action) {
        Intent.ACTION_VIEW -> intent.data?.takeIf { it.scheme == "content" }?.let { LaunchRequest.External(it.toString(), intent.type) }
        ACTION_TRANSFERS -> LaunchRequest.Transfers
        ACTION_PLAYER -> LaunchRequest.Player
        ACTION_OPEN_PATH -> intent.getStringExtra(EXTRA_PATH)?.takeIf { it.startsWith("/storage/") && "/../" !in it }?.let(LaunchRequest::Path)
        else -> null
    }

    companion object {
        const val ACTION_TRANSFERS = "com.abhishek.phonedrawer.TRANSFERS"
        const val ACTION_PLAYER = "com.abhishek.phonedrawer.PLAYER"
        const val ACTION_OPEN_PATH = "com.abhishek.phonedrawer.OPEN_PATH"
        const val EXTRA_PATH = "path"
    }
}
