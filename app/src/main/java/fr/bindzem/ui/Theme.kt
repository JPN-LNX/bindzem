package fr.bindzem.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Jaune de l'icône (F9), pour la barre de progression de la lecture. */
val BzYellow = Color(0xFFFFE600)

/** Rouge de l'icône (F9), pour les commandes du lecteur plein écran. */
val BzRed = Color(0xFFFF0033)

private val LightColors = lightColorScheme(
    primary = Color(0xFF2E7D32),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC8E6C9),
    onPrimaryContainer = Color(0xFF00210A),
    secondaryContainer = Color(0xFFD7EBD6),
    onSecondaryContainer = Color(0xFF102010),
    tertiaryContainer = Color(0xFFFFDAD6),
    onTertiaryContainer = Color(0xFF410002),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF81C784),
    onPrimary = Color(0xFF00390A),
    primaryContainer = Color(0xFF1B5E20),
    onPrimaryContainer = Color(0xFFC8E6C9),
    secondaryContainer = Color(0xFF2E4A30),
    onSecondaryContainer = Color(0xFFD0E8D0),
    tertiaryContainer = Color(0xFF93000A),
    onTertiaryContainer = Color(0xFFFFDAD6),
)

/** Thème calé sur le réglage clair/sombre du téléphone, accent vert. */
@Composable
fun BzTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors, content = content)
}
