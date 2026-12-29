package com.abhishek.phonedrawer.features.vault

import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.designsystem.MonoFont
import com.abhishek.phonedrawer.core.common.Formats
import com.abhishek.phonedrawer.core.designsystem.ActionRow
import com.abhishek.phonedrawer.core.designsystem.Banner
import com.abhishek.phonedrawer.core.designsystem.ChoiceDialog
import com.abhishek.phonedrawer.core.designsystem.ConfirmDialog
import com.abhishek.phonedrawer.core.designsystem.EmptyState
import com.abhishek.phonedrawer.core.designsystem.InputDialog
import com.abhishek.phonedrawer.core.designsystem.LoadingState
import com.abhishek.phonedrawer.core.designsystem.LocalAppSettings
import com.abhishek.phonedrawer.core.designsystem.PdIconButton
import com.abhishek.phonedrawer.core.designsystem.PdIcons
import com.abhishek.phonedrawer.core.designsystem.PdScaffold
import com.abhishek.phonedrawer.core.designsystem.PdSheet
import com.abhishek.phonedrawer.core.designsystem.SelectionMark
import com.abhishek.phonedrawer.core.designsystem.Space
import com.abhishek.phonedrawer.core.designsystem.SwitchRow
import com.abhishek.phonedrawer.core.designsystem.TintedIcon
import com.abhishek.phonedrawer.core.filesystem.FileNode
import com.abhishek.phonedrawer.core.filesystem.FileType
import com.abhishek.phonedrawer.core.filesystem.StorageRef
import com.abhishek.phonedrawer.core.security.Biometrics
import com.abhishek.phonedrawer.data.vault.VaultItem
import com.abhishek.phonedrawer.data.vault.VaultState
import com.abhishek.phonedrawer.features.common.FileActionsViewModel
import com.abhishek.phonedrawer.features.common.PickerDialog
import com.abhishek.phonedrawer.features.common.SheetTitle
import com.abhishek.phonedrawer.features.common.TypeColors
import com.abhishek.phonedrawer.features.common.color
import com.abhishek.phonedrawer.features.common.icon
import com.abhishek.phonedrawer.navigation.Route
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Blocks screenshots, screen recording and the recent-apps preview while a vault screen is visible. */
@Composable
fun SecureScreen() {
    val activity = LocalActivity.current
    DisposableEffect(activity) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}

@Composable
fun VaultScreen(model: VaultViewModel, actions: FileActionsViewModel, onBack: () -> Unit, onOpen: (Route) -> Unit) {
    SecureScreen()
    val state by model.state.collectAsStateWithLifecycle()
    val code by model.recoveryCode.collectAsStateWithLifecycle()
    val message by model.message.collectAsStateWithLifecycle()
    LaunchedEffect(message) { message?.let { actions.message(it); model.messageShown() } }
    LaunchedEffect(state is VaultState.Open) { if (state !is VaultState.Open) model.view(null) }

    when (val s = state) {
        VaultState.Loading -> PdScaffold(stringResource(R.string.vault_title), onBack) { LoadingState(Modifier.padding(it)) }
        VaultState.NotCreated -> VaultSetup(model, onBack)
        is VaultState.Locked -> VaultUnlock(s, model, onBack)
        is VaultState.Open -> {
            val viewing by model.viewing.collectAsStateWithLifecycle()
            val item = viewing
            if (item != null) {
                BackHandler { model.view(null) }
                VaultPreview(item, remember(item.id) { model.vault.openStore() }) { model.view(null) }
            } else {
                Box(Modifier.pointerInput(Unit) { awaitPointerEventScope { while (true) { awaitPointerEvent(PointerEventPass.Initial); model.vault.touch() } } }) { VaultContent(s.items, model, actions, onBack, onOpen) }
            }
        }
    }
    code?.let { RecoveryCodeDialog(it, model::codeSaved) }
}

@Composable
private fun RecoveryCodeDialog(code: String, onSaved: () -> Unit) {
    var confirmed by remember { mutableStateOf(false) }
    AlertDialog(
        {}, title = { Text(stringResource(R.string.vault_code_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(Space.md)) {
                Text(stringResource(R.string.vault_code_text), style = MaterialTheme.typography.bodyMedium)
                Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = MaterialTheme.shapes.small) {
                    SelectionContainer { Text(code, Modifier.fillMaxWidth().padding(Space.lg), fontFamily = MonoFont.family, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center) }
                }
                Row(Modifier.fillMaxWidth().toggleable(confirmed, role = Role.Checkbox) { confirmed = it }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(confirmed, null, Modifier.padding(end = Space.md))
                    Text(stringResource(R.string.vault_code_confirm), style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = { TextButton(onSaved, enabled = confirmed) { Text(stringResource(R.string.action_continue)) } },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    )
}

/** Two matching entries of a new PIN or password. */
@Composable
private fun SecretForm(button: String, busy: Boolean, error: String?, onDone: (String, String) -> Unit, extra: @Composable () -> Unit = {}) {
    var kind by remember { mutableStateOf("pin") }
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    val pin = kind == "pin"
    val problem = when {
        first.isEmpty() -> null
        pin && first.length < 6 -> stringResource(R.string.vault_pin_short)
        pin && (first.toSet().size == 1 || first in "0123456789" || first in "9876543210") -> stringResource(R.string.vault_pin_weak)
        !pin && first.length < 8 -> stringResource(R.string.vault_password_short)
        second.isNotEmpty() && second != first -> stringResource(R.string.vault_mismatch)
        else -> null
    }
    Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        FilterChip(pin, { kind = "pin"; first = ""; second = "" }, { Text(stringResource(R.string.vault_pin)) })
        FilterChip(!pin, { kind = "password"; first = ""; second = "" }, { Text(stringResource(R.string.password_label)) })
    }
    extra()
    SecretField(first, { first = it }, stringResource(if (pin) R.string.vault_new_pin else R.string.vault_new_password), pin, ImeAction.Next)
    SecretField(second, { second = it }, stringResource(R.string.vault_repeat), pin)
    (problem ?: error)?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
    Button({ onDone(first, kind) }, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = first.isNotEmpty() && first == second && problem == null && !busy, shape = MaterialTheme.shapes.small) { Text(button) }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
}

@Composable
private fun SecretField(value: String, onChange: (String) -> Unit, label: String, pin: Boolean, action: ImeAction = ImeAction.Done, onDone: () -> Unit = {}) = OutlinedTextField(
    value, { text -> onChange(if (pin) text.filter(Char::isDigit).take(16) else text.take(128)) }, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = if (pin) KeyboardType.NumberPassword else KeyboardType.Password, imeAction = action, autoCorrectEnabled = false),
    keyboardActions = KeyboardActions(onDone = { onDone() }), shape = MaterialTheme.shapes.small,
)

@Composable
private fun VaultPage(onBack: () -> Unit, content: @Composable () -> Unit) = PdScaffold(stringResource(R.string.vault_title), onBack) { padding ->
    Box(Modifier.padding(padding).fillMaxSize().imePadding(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 480.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(Space.xl), Arrangement.spacedBy(Space.md)) { content() }
    }
}

@Composable
private fun VaultSetup(model: VaultViewModel, onBack: () -> Unit) {
    val busy by model.busy.collectAsStateWithLifecycle()
    val error by model.error.collectAsStateWithLifecycle()
    var accepted by remember { mutableStateOf(false) }
    VaultPage(onBack) {
        TintedIcon(PdIcons.Shield, TypeColors.indigo, container = 72.dp, glyph = 40.dp)
        Text(stringResource(R.string.vault_setup_title), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.vault_setup_text), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!accepted) {
            Banner(stringResource(R.string.vault_warning_loss), icon = PdIcons.Warning)
            Banner(stringResource(R.string.vault_warning_device), icon = PdIcons.Info)
            Button({ accepted = true }, Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.vault_understood)) }
        } else {
            SecretForm(stringResource(R.string.vault_create), busy, error, model::create)
        }
    }
}

@Composable
private fun VaultUnlock(state: VaultState.Locked, model: VaultViewModel, onBack: () -> Unit) {
    val busy by model.busy.collectAsStateWithLifecycle()
    val error by model.error.collectAsStateWithLifecycle()
    val pending by model.pending.collectAsStateWithLifecycle()
    val activity = LocalActivity.current as? FragmentActivity
    var secret by remember { mutableStateOf("") }
    var recovering by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    val biometric = state.biometric && Biometrics.canUnlockVault(LocalContext.current)
    LaunchedEffect(Unit) { if (biometric && activity != null) model.unlockWithBiometric(activity) }
    VaultPage(onBack) {
        TintedIcon(PdIcons.Lock, TypeColors.indigo, container = 72.dp, glyph = 38.dp)
        if (recovering) {
            BackHandler { recovering = false }
            Text(stringResource(R.string.vault_recover_title), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.vault_recover_text), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            SecretForm(stringResource(R.string.vault_recover_action), busy, error, { new, kind -> model.recover(code, new, kind) }) {
                OutlinedTextField(code, { code = it.uppercase().take(32) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.vault_code)) }, singleLine = true, keyboardOptions = KeyboardOptions(autoCorrectEnabled = false), shape = MaterialTheme.shapes.small)
            }
            return@VaultPage
        }
        Text(stringResource(R.string.vault_unlock_title), style = MaterialTheme.typography.headlineSmall)
        if (pending.isNotEmpty()) Text(pluralStringResource(R.plurals.vault_pending, pending.size, pending.size), style = MaterialTheme.typography.bodyMedium)
        val submit = { if (secret.isNotEmpty() && !busy) { model.unlock(secret); secret = "" } }
        SecretField(secret, { secret = it }, stringResource(if (state.kind == "pin") R.string.vault_pin else R.string.password_label), state.kind == "pin", onDone = submit)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        Button(submit, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = secret.isNotEmpty() && !busy, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.vault_unlock)) }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (biometric && activity != null) OutlinedButton({ model.unlockWithBiometric(activity) }, Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = MaterialTheme.shapes.small) {
            Icon(PdIcons.Fingerprint, null, Modifier.size(20.dp))
            Text(stringResource(R.string.vault_use_biometric), Modifier.padding(start = Space.sm))
        }
        TextButton({ recovering = true; model.clearError() }) { Text(stringResource(R.string.vault_forgot)) }
    }
}

@Composable
private fun VaultContent(items: List<VaultItem>, model: VaultViewModel, actions: FileActionsViewModel, onBack: () -> Unit, onOpen: (Route) -> Unit) {
    val context = LocalContext.current
    val pending by model.pending.collectAsStateWithLifecycle()
    val imported by model.imported.collectAsStateWithLifecycle()
    val progress by model.progress.collectAsStateWithLifecycle()
    val error by model.error.collectAsStateWithLifecycle()
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var picking by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf<Boolean?>(null) }
    var deleting by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<VaultItem?>(null) }
    var options by remember { mutableStateOf(false) }
    val chosen = items.filter { it.id in selected }
    val noPreview = stringResource(R.string.vault_no_preview)
    BackHandler(selected.isNotEmpty()) { selected = emptySet() }

    PdScaffold(
        if (selected.isEmpty()) stringResource(R.string.vault_title) else stringResource(R.string.selected_count, Formats.number(context, selected.size)),
        { if (selected.isEmpty()) onBack() else selected = emptySet() }, subtitle = Formats.size(context, (chosen.ifEmpty { items }).sumOf { it.size }),
        actions = {
            PdIconButton(PdIcons.Lock, stringResource(R.string.vault_lock_now), model::lock)
            PdIconButton(PdIcons.Settings, stringResource(R.string.vault_options), { options = true })
        },
        floatingActionButton = { if (selected.isEmpty() && progress == null) FloatingActionButton({ picking = true }, containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) { Icon(PdIcons.Plus, stringResource(R.string.vault_import)) } },
        bottomBar = {
            if (selected.isNotEmpty()) Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = Space.sm), Arrangement.SpaceEvenly) {
                    TextButton({ exporting = false }) { Text(stringResource(R.string.vault_export_copy)) }
                    TextButton({ exporting = true }) { Text(stringResource(R.string.vault_export_move)) }
                    if (chosen.size == 1) TextButton({ renaming = chosen.first() }) { Text(stringResource(R.string.action_rename)) }
                    TextButton({ deleting = true }) { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) }
                }
            }
        },
    ) { padding ->
        LazyColumn(contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 96.dp)) {
            progress?.let { p ->
                item {
                    Column(Modifier.padding(horizontal = Space.lg)) {
                        Text(p.name.ifEmpty { stringResource(R.string.vault_working) }, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            LinearProgressIndicator({ if (p.total > 0) (p.done.toFloat() / p.total).coerceIn(0f, 1f) else 0f }, Modifier.weight(1f))
                            TextButton(model::cancelWork) { Text(stringResource(R.string.action_cancel)) }
                        }
                    }
                }
            }
            error?.let { item { Text(it, Modifier.padding(horizontal = Space.lg), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) } }
            if (pending.isNotEmpty()) item {
                Banner(pluralStringResource(R.plurals.vault_import_pending, pending.size, pending.size), Modifier.padding(horizontal = Space.lg, vertical = Space.sm), PdIcons.Shield, stringResource(R.string.vault_import)) { model.import(pending) }
            }
            if (items.isEmpty() && pending.isEmpty()) item { EmptyState(PdIcons.Shield, stringResource(R.string.vault_empty), Modifier.fillParentMaxSize(), stringResource(R.string.vault_empty_hint)) }
            items(items.sortedByDescending { it.addedAt }, key = { it.id }) { item ->
                Row(
                    Modifier.fillMaxWidth().combinedClickable(
                        onLongClick = { selected = if (item.id in selected) selected - item.id else selected + item.id },
                        onClick = { if (selected.isNotEmpty()) selected = (if (item.id in selected) selected - item.id else selected + item.id) else if (canPreview(item)) model.view(item) else actions.message(noPreview) },
                    ).padding(horizontal = Space.lg, vertical = Space.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    VaultThumbnail(item, model)
                    Column(Modifier.weight(1f).padding(horizontal = Space.lg)) {
                        Text(item.name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(Formats.size(context, item.size) + "  ·  " + Formats.shortDate(context, item.addedAt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (selected.isNotEmpty()) SelectionMark(item.id in selected)
                }
            }
        }
    }
    if (picking) PickerDialog(stringResource(R.string.vault_import), false, { ref, name -> picking = false; model.import(listOf(FileNode(ref, name, false, parentPath = (ref as? StorageRef.Local)?.path?.substringBeforeLast('/'), size = (ref as? StorageRef.Local)?.let { File(it.path).length() } ?: 0))) }, { picking = false })
    exporting?.let { move -> PickerDialog(stringResource(R.string.vault_export_title), true, { ref, _ -> exporting = null; model.export(chosen, ref, move); selected = emptySet() }, { exporting = null }) }
    if (deleting) ConfirmDialog(stringResource(R.string.delete_title, pluralStringResource(R.plurals.items, chosen.size, chosen.size)), stringResource(R.string.vault_delete_text), stringResource(R.string.action_delete_forever), { model.delete(chosen); selected = emptySet(); deleting = false }, { deleting = false }, danger = true)
    renaming?.let { item -> InputDialog(stringResource(R.string.action_rename), item.name, stringResource(R.string.action_rename), { model.rename(item, it); renaming = null; selected = emptySet() }, { renaming = null }, validate = { if (it.isBlank()) stringResource(R.string.name_empty) else null }) }
    if (imported.isNotEmpty()) ConfirmDialog(
        stringResource(R.string.vault_remove_originals_title), pluralStringResource(R.plurals.vault_remove_originals, imported.size, imported.size), stringResource(R.string.vault_remove_originals_yes),
        { model.removeOriginals(true) }, { model.removeOriginals(false) }, danger = true,
    )
    if (options) VaultOptions(model, { options = false }, onOpen)
}

@Composable
private fun VaultThumbnail(item: VaultItem, model: VaultViewModel) {
    val type = FileType.of(item.name)
    val image by produceState<ImageBitmap?>(null, item.id) {
        if (type == FileType.IMAGE && item.size < 40_000_000) value = withContext(Dispatchers.IO) { runCatching { decode(item, model.vault.openStore(), 160)?.asImageBitmap() }.getOrNull() }
    }
    image?.let { Image(it, null, Modifier.size(44.dp).clip(MaterialTheme.shapes.extraSmall), contentScale = ContentScale.Crop) } ?: TintedIcon(type.icon, type.color, container = 44.dp)
}

@Composable
private fun VaultOptions(model: VaultViewModel, onDismiss: () -> Unit, onOpen: (Route) -> Unit) {
    val settings = LocalAppSettings.current
    val context = LocalContext.current
    val activity = LocalActivity.current as? FragmentActivity
    var changing by remember { mutableStateOf(false) }
    var timeouts by remember { mutableStateOf(false) }
    var destroying by remember { mutableStateOf(false) }
    val busy by model.busy.collectAsStateWithLifecycle()
    val error by model.error.collectAsStateWithLifecycle()
    val enrolled = remember(busy) { model.vault.biometricEnabled() }
    PdSheet(onDismiss) {
        SheetTitle(stringResource(R.string.vault_options))
        if (changing) {
            Column(Modifier.padding(horizontal = Space.xl), Arrangement.spacedBy(Space.md)) { SecretForm(stringResource(R.string.action_save), busy, error, { secret, kind -> model.changeSecret(secret, kind); onDismiss() }) }
            return@PdSheet
        }
        if (activity != null && Biometrics.canUnlockVault(context)) SwitchRow(stringResource(R.string.vault_use_biometric), enrolled, { model.setBiometric(activity, it) }, icon = PdIcons.Fingerprint, summary = stringResource(R.string.vault_biometric_hint))
        ActionRow(stringResource(R.string.vault_change_secret), { changing = true }, icon = PdIcons.Key)
        ActionRow(stringResource(R.string.vault_new_code), { model.renewCode(); onDismiss() }, icon = PdIcons.Refresh, summary = stringResource(R.string.vault_new_code_hint))
        SwitchRow(stringResource(R.string.vault_lock_leave), settings.vaultLockOnLeave, model::setLockOnLeave, icon = PdIcons.Lock)
        ActionRow(stringResource(R.string.vault_timeout), { timeouts = true }, icon = PdIcons.Timer, summary = pluralStringResource(R.plurals.minutes, settings.vaultTimeout, settings.vaultTimeout))
        ActionRow(stringResource(R.string.vault_backup), { onDismiss(); onOpen(Route.VaultBackup) }, icon = PdIcons.Backup, summary = stringResource(R.string.vault_backup_hint))
        ActionRow(stringResource(R.string.vault_destroy), { destroying = true }, icon = PdIcons.TrashForever, danger = true)
    }
    if (timeouts) ChoiceDialog(stringResource(R.string.vault_timeout), listOf(1, 2, 5, 10, 30).map { it to pluralStringResource(R.plurals.minutes, it, it) }, settings.vaultTimeout, model::setTimeout) { timeouts = false }
    if (destroying) InputDialog(
        stringResource(R.string.vault_destroy), "", stringResource(R.string.action_delete_forever), { model.destroy(); onDismiss() }, { destroying = false },
        label = stringResource(R.string.vault_destroy_word), message = stringResource(R.string.vault_destroy_text), validate = { if (it.trim() == "DELETE") null else stringResource(R.string.vault_destroy_word) },
    )
}

@Composable
fun VaultBackupScreen(model: VaultViewModel, onBack: () -> Unit, actions: FileActionsViewModel) {
    SecureScreen()
    val state by model.state.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val error by model.error.collectAsStateWithLifecycle()
    val progress by model.progress.collectAsStateWithLifecycle()
    val message by model.message.collectAsStateWithLifecycle()
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var target by remember { mutableStateOf(false) }
    var source by remember { mutableStateOf(false) }
    var restoring by remember { mutableStateOf<StorageRef?>(null) }
    LaunchedEffect(message) { message?.let { actions.message(it); model.messageShown() } }
    LaunchedEffect(state) { if (state is VaultState.Locked || state is VaultState.NotCreated) onBack() }
    PdScaffold(stringResource(R.string.vault_backup), onBack) { padding ->
        Column(Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(Space.lg), Arrangement.spacedBy(Space.md)) {
            Text(stringResource(R.string.vault_backup_text), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            SecretField(password, { password = it }, stringResource(R.string.vault_backup_password), pin = false, ImeAction.Next)
            SecretField(repeat, { repeat = it }, stringResource(R.string.vault_repeat), pin = false)
            val problem = if (password.isNotEmpty() && password.length < 10) stringResource(R.string.vault_backup_short) else if (repeat.isNotEmpty() && repeat != password) stringResource(R.string.vault_mismatch) else error
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            Button({ target = true }, Modifier.fillMaxWidth(), enabled = password.length >= 10 && password == repeat && !busy, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.vault_backup_create)) }
            OutlinedButton({ source = true }, Modifier.fillMaxWidth(), enabled = !busy, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.vault_backup_restore)) }
            if (busy) LinearProgressIndicator({ progress?.let { if (it.total > 0) (it.done.toFloat() / it.total).coerceIn(0f, 1f) else 0f } ?: 0f }, Modifier.fillMaxWidth())
        }
    }
    if (target) PickerDialog(stringResource(R.string.vault_backup_where), true, { ref, _ -> target = false; model.backup(ref, password); password = ""; repeat = "" }, { target = false })
    if (source) PickerDialog(stringResource(R.string.vault_backup_restore), false, { ref, _ -> source = false; restoring = ref }, { source = false }, accepts = { it.extension == "pdvault" })
    restoring?.let { ref -> InputDialog(stringResource(R.string.vault_backup_restore), "", stringResource(R.string.action_restore), { restoring = null; model.restore(ref, it) }, { restoring = null }, label = stringResource(R.string.vault_backup_password), password = true) }
}
