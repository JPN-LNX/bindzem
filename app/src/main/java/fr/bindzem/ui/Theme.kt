package fr.bindzem.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Couleurs de l'icône (F9) : rouge vif et jaune. */
val BzRed = Color(0xFFFF0033)
val BzYellow = Color(0xFFFFE600)

// Le rouge sert aux barres et aux boutons, le jaune aux éléments actifs (étoile, onglet choisi, progression).
// Le fond reste neutre pour garder le texte lisible.
/** Jaune de l'icône (F9), pour la barre de progression de la lecture. */
val BzYellow = Color(0xFFFFE600)

private val LightColors = lightColorScheme(
    primary = Color(0xFFD7002B),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDADB),
    onPrimaryContainer = Color(0xFF40000A),
    secondaryContainer = Color(0xFFFFF29A),
    onSecondaryContainer = Color(0xFF201C00),
    tertiary = Color(0xFFE0B400),
    onTertiary = Color(0xFF201C00),
    tertiaryContainer = Color(0xFFFFDAD6),
    onTertiaryContainer = Color(0xFF410002),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFF4D6A),
    onPrimary = Color(0xFF4A000E),
    primaryContainer = Color(0xFF8C001C),
    onPrimaryContainer = Color(0xFFFFDADB),
    secondaryContainer = Color(0xFF575000),
    onSecondaryContainer = Color(0xFFFFF29A),
    tertiary = BzYellow,
    onTertiary = Color(0xFF201C00),
    tertiaryContainer = Color(0xFF93000A),
    onTertiaryContainer = Color(0xFFFFDAD6),
)

/** Thème calé sur le réglage clair/sombre du téléphone, aux couleurs de l'icône. */
@Composable
fun BzTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors, content = content)
}

/** Barre du haut rouge, texte et icônes blancs. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun bzTopBarColors() = TopAppBarDefaults.topAppBarColors(
    containerColor = BzRed,
    scrolledContainerColor = BzRed,
    titleContentColor = Color.White,
    actionIconContentColor = Color.White,
    navigationIconContentColor = Color.White,
)

/** Sélecteur Media | Social | Musique sur la barre rouge : choix actif en jaune. */
@Composable
fun bzSegmentedColors() = SegmentedButtonDefaults.colors(
    activeContainerColor = BzYellow,
    activeContentColor = Color.Black,
    activeBorderColor = Color.White,
    inactiveContainerColor = Color.Transparent,
    inactiveContentColor = Color.White,
    inactiveBorderColor = Color.White,
)
