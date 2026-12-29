package com.abhishek.phonedrawer.navigation

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.designsystem.BrandMark
import com.abhishek.phonedrawer.core.designsystem.Space
import com.abhishek.phonedrawer.core.security.Biometrics
import com.abhishek.phonedrawer.features.vault.SecureScreen

/** Covers the app until the user has authenticated; asks again after half a minute in the background. */
@Composable
fun AppLock(enabled: Boolean, content: @Composable () -> Unit) {
    // Not restored after process death: a new process always starts locked.
    var unlocked by remember { mutableStateOf(!enabled) }
    var leftAt by rememberSaveable { mutableLongStateOf(0L) }
    val activity = LocalActivity.current as? FragmentActivity
    LaunchedEffect(enabled) { if (!enabled) unlocked = true }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { if (enabled && unlocked) leftAt = System.currentTimeMillis() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { if (enabled && unlocked && leftAt > 0 && System.currentTimeMillis() - leftAt > 30_000) unlocked = false }
    if (unlocked) {
        content()
        return
    }
    fun ask() {
        if (activity != null) Biometrics.unlockApp(activity, onSuccess = { unlocked = true; leftAt = 0 }, onError = { })
    }
    SecureScreen()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { ask() }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            BrandMark(Modifier.size(120.dp))
            Spacer(Modifier.height(Space.lg))
            Text(stringResource(R.string.app_lock_title), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(Space.xl))
            Button(::ask, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.vault_unlock)) }
        }
    }
}
