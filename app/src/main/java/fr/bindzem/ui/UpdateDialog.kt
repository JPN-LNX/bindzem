package fr.bindzem.ui

import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import fr.bindzem.R
import fr.bindzem.data.Update

/** Annonce d'une nouvelle version : « Télécharger » ouvre l'APK dans le navigateur. */
@Composable
fun UpdateDialog(update: Update, onClose: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onClose,
        icon = { Icon(Icons.Outlined.SystemUpdate, null) },
        title = { Text(stringResource(R.string.update_title, update.version)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                // Les nouveautés publiées sur GitHub sont en français.
                if (update.notes.isNotEmpty() && stringResource(R.string.lang_code) == "fr") {
                    Text(update.notes, Modifier.padding(bottom = 16.dp))
                }
                Text(stringResource(R.string.update_hint))
            }
        },
        confirmButton = {
            TextButton(onClick = { onClose(); openLink(context, Uri.parse(update.apkUrl)) }) { Text(stringResource(R.string.update_download)) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.update_later)) } },
    )
}
