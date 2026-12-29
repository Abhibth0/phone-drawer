package com.abhishek.phonedrawer.features.onboarding

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.designsystem.BrandMark
import com.abhishek.phonedrawer.core.designsystem.PdIcons
import com.abhishek.phonedrawer.core.designsystem.Space
import com.abhishek.phonedrawer.core.designsystem.TintedIcon
import com.abhishek.phonedrawer.core.permissions.AccessLevel
import com.abhishek.phonedrawer.features.common.TypeColors

/** Two steps: what the app is, then what access it needs and why. Neither blocks the user. */
@Composable
fun OnboardingScreen(access: AccessLevel, onAllowFull: () -> Unit, onAllowMedia: () -> Unit, onFinish: () -> Unit) {
    var step by rememberSaveable { mutableStateOf(0) }
    LaunchedEffect(access, step) { if (step == 1 && access == AccessLevel.FULL) onFinish() }
    Surface(color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.Center) {
            AnimatedContent(step, label = "onboarding") { current ->
                Column(Modifier.widthIn(max = 480.dp).fillMaxSize().padding(horizontal = Space.xxl)) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center) {
                        if (current == 0) Welcome() else AccessExplanation(access)
                    }
                    val button = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                    if (current == 0) {
                        Button({ step = 1 }, button, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.action_continue)) }
                    } else {
                        Button(onAllowFull, button, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.onboard_allow_full)) }
                        Spacer(Modifier.height(Space.sm))
                        if (access == AccessLevel.NONE) {
                            OutlinedButton(onAllowMedia, button, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.onboard_allow_media)) }
                        }
                        TextButton(onFinish, Modifier.fillMaxWidth()) { Text(stringResource(if (access == AccessLevel.NONE) R.string.onboard_skip else R.string.onboard_continue_limited)) }
                    }
                    Spacer(Modifier.height(Space.lg))
                }
            }
        }
    }
}

@Composable
private fun Welcome() = Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
    BrandMark(Modifier.size(148.dp))
    Spacer(Modifier.height(Space.xxl))
    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center)
    Text(stringResource(R.string.tagline), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    Spacer(Modifier.height(Space.huge))
    Point(PdIcons.Shield, TypeColors.green, R.string.onboard_offline_title, R.string.onboard_offline)
    Point(PdIcons.Folder, TypeColors.blue, R.string.onboard_files_title, R.string.onboard_files)
    Point(PdIcons.Check, TypeColors.purple, R.string.onboard_safe_title, R.string.onboard_safe)
}

@Composable
private fun AccessExplanation(access: AccessLevel) = Column {
    TintedIcon(PdIcons.Lock, TypeColors.blue, container = 72.dp, glyph = 38.dp)
    Spacer(Modifier.height(Space.xl))
    Text(stringResource(R.string.onboard_access_title), style = MaterialTheme.typography.headlineMedium)
    Spacer(Modifier.height(Space.sm))
    Text(stringResource(R.string.onboard_access_intro), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(Space.xl))
    Point(PdIcons.Storage, TypeColors.blue, R.string.onboard_full_title, R.string.onboard_full)
    Point(PdIcons.Image, TypeColors.purple, R.string.onboard_media_title, R.string.onboard_media)
    Point(PdIcons.Settings, TypeColors.slate, R.string.onboard_later_title, R.string.onboard_later)
    if (access == AccessLevel.MEDIA_ONLY) Text(stringResource(R.string.onboard_media_granted), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun Point(icon: ImageVector, color: Color, title: Int, text: Int) = Row(Modifier.fillMaxWidth().padding(vertical = Space.sm)) {
    TintedIcon(icon, color)
    Column(Modifier.padding(start = Space.lg)) {
        Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
        Text(stringResource(text), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
