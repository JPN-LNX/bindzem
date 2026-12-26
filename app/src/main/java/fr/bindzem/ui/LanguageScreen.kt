package fr.bindzem.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import fr.bindzem.BindZemApp
import fr.bindzem.R
import fr.bindzem.i18n.Lang
import fr.bindzem.playback.OtherAppSound

private fun Context.activity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

/** Change la langue tout de suite : l'écran est recréé, la lecture en cours continue. */
private fun applyLanguage(context: Context, code: String?) {
    if (code == Lang.chosen(context)) return
    Lang.choose(context, code)
    fr.bindzem.playback.PlayerWidget.refresh(context, fr.bindzem.playback.PlaybackService.currentPlayer)
    if (Build.VERSION.SDK_INT < 33) context.activity()?.recreate()
}

/** Premier lancement : choix de la langue, avec celle du téléphone déjà cochée. */
@Composable
fun LanguageScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    val current = stringResource(R.string.lang_code)
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding().padding(horizontal = 24.dp, vertical = 16.dp)) {
            Icon(Icons.Outlined.Language, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.language_choose), style = MaterialTheme.typography.headlineSmall)
            Text(
                stringResource(R.string.language_later),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
            )
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).selectableGroup()) {
                Lang.all.forEach { (code, name) ->
                    LanguageRow(name, selected = code == current) { applyLanguage(context, code) }
                }
            }
            Button(onClick = onDone, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
                Text(stringResource(R.string.action_continue))
            }
        }
    }
}

/** Choix de la langue depuis les menus ⋮, avec le retour à celle du téléphone. */
@Composable
fun LanguageDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    val chosen = Lang.chosen(context)
    AlertDialog(
        onDismissRequest = onClose,
        icon = { Icon(Icons.Outlined.Language, null) },
        title = { Text(stringResource(R.string.language)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                LanguageRow(stringResource(R.string.language_phone), selected = chosen == null) { onClose(); applyLanguage(context, null) }
                Lang.all.forEach { (code, name) ->
                    LanguageRow(name, selected = code == chosen) { onClose(); applyLanguage(context, code) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.action_close)) } },
    )
}

@Composable
private fun LanguageRow(name: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = selected, role = Role.RadioButton, onClick = onClick).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(12.dp))
        Text(name, style = MaterialTheme.typography.bodyLarge)
    }
}

/** Fin commune aux menus ⋮ : pause pour le son des autres applis, nouvelle version, langue, et dons quand la page est prête. */
@Composable
fun CommonMenuItems(closeMenu: () -> Unit, onLanguage: () -> Unit) {
    val context = LocalContext.current
    val current = stringResource(R.string.lang_code)
    var pauseForOthers by remember { mutableStateOf(OtherAppSound.isEnabled(context)) }
    val togglePause = { pauseForOthers = !pauseForOthers; OtherAppSound.setEnabled(context, pauseForOthers) }
    DropdownMenuItem(
        text = { Text(stringResource(R.string.pause_for_others)) },
        trailingIcon = { Checkbox(checked = pauseForOthers, onCheckedChange = { togglePause() }) },
        onClick = togglePause,
    )
    val updates = (context.applicationContext as BindZemApp).updates
    if (!updates.managedByStore) {
        val alert by updates.enabled.collectAsState()
        DropdownMenuItem(
            text = { Text(stringResource(R.string.update_alert)) },
            trailingIcon = { Checkbox(checked = alert, onCheckedChange = { updates.setEnabled(it) }) },
            onClick = { updates.setEnabled(!alert) },
        )
        updates.available.collectAsState().value?.let {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.update_menu, it.version), color = MaterialTheme.colorScheme.primary) },
                onClick = { closeMenu(); openLink(context, android.net.Uri.parse(it.apkUrl)) },
            )
        }
    }
    DropdownMenuItem(
        text = {
            Column {
                Text(stringResource(R.string.language))
                Text(
                    Lang.all.first { it.first == current }.second,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        onClick = { closeMenu(); onLanguage() },
    )
    if (DONATE_READY) DropdownMenuItem(
        text = { Text(stringResource(R.string.donate)) },
        onClick = { closeMenu(); openLink(context, android.net.Uri.parse(DONATE_URL)) },
    )
}

/** Page de dons, ouverte dans le navigateur. */
private const val DONATE_URL = "https://github.com/sponsors/JPN-LNX"

/** À passer à true quand GitHub aura validé la page de dons : le bouton « Faire un don » apparaît alors dans les menus ⋮. */
private const val DONATE_READY = false
