package fr.bindzem.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import fr.bindzem.R
import fr.bindzem.playback.PlaybackState
import fr.bindzem.playback.PlayerController

/** Lune du lecteur : règle la minuterie de sommeil, et affiche le temps restant. */
@Composable
fun SleepTimerButton(player: PlayerController, state: PlaybackState, tint: Color) {
    var open by remember { mutableStateOf(false) }
    val active = state.sleepLeftMs != null || state.sleepAtEnd
    Column(
        Modifier.size(56.dp).clip(RoundedCornerShape(28.dp)).clickable { open = true },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
    ) {
        val color = if (active) MaterialTheme.colorScheme.primary else tint
        Icon(if (active) Icons.Filled.Bedtime else Icons.Outlined.Bedtime, stringResource(R.string.sleep_timer), Modifier.size(if (state.sleepLeftMs != null) 24.dp else 30.dp), tint = color)
        state.sleepLeftMs?.let { Text(formatTime(it), style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1) }
    }
    if (open) SleepTimerDialog(player, state) { open = false }
}

@Composable
private fun SleepTimerDialog(player: PlayerController, state: PlaybackState, onClose: () -> Unit) {
    val active = state.sleepLeftMs != null || state.sleepAtEnd
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.sleep_timer)) },
        text = {
            Column {
                Text(
                    state.sleepLeftMs?.let { stringResource(R.string.sleep_left, formatTime(it)) }
                        ?: stringResource(if (state.sleepAtEnd) R.string.sleep_set_end else R.string.sleep_hint),
                    style = MaterialTheme.typography.bodySmall,
                )
                @Composable
                fun choice(label: String, action: () -> Unit) = Row(Modifier.fillMaxWidth().clickable { action(); onClose() }.padding(vertical = 14.dp)) { Text(label, style = MaterialTheme.typography.bodyLarge) }
                listOf(15, 30, 60).forEach { n -> choice(stringResource(R.string.sleep_minutes, n)) { player.sleepIn(n) } }
                choice(stringResource(if (state.isMusic) R.string.sleep_end_track else R.string.sleep_end_episode)) { player.sleepAtEnd() }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.action_close)) } },
        dismissButton = { if (active) TextButton(onClick = { player.cancelSleep(); onClose() }) { Text(stringResource(R.string.sleep_off)) } },
    )
}
