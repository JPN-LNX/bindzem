package fr.bindzem.i18n

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import fr.bindzem.R
import java.util.Locale

/**
 * Langue de l'interface. Sans choix de l'utilisateur, c'est celle du téléphone (anglais si elle n'est pas traduite).
 * Depuis Android 13, le choix est confié au système : il apparaît aussi dans Réglages > Applis > BindZem > Langue.
 * Avant, il est gardé ici et appliqué par [overrideConfig] (écrans) et [localized] (messages, widget).
 */
object Lang {
    /** Langues traduites, avec leur nom dans leur propre langue. Même liste que res/xml/locales_config.xml. */
    val all = listOf(
        "ar" to "العربية",
        "zh" to "简体中文",
        "en" to "English",
        "es" to "Español",
        "fr" to "Français",
        "hi" to "हिन्दी",
        "ja" to "日本語",
        "ru" to "Русский",
    )

    private const val KEY_LANG = "lang"
    private const val KEY_ASKED = "lang_asked"

    private fun prefs(context: Context) = context.getSharedPreferences("bindzem", Context.MODE_PRIVATE)

    /** Choix fait au premier lancement ? */
    fun asked(context: Context) = prefs(context).getBoolean(KEY_ASKED, false)
    fun setAsked(context: Context) = prefs(context).edit().putBoolean(KEY_ASKED, true).apply()

    /** Langue choisie, ou null pour suivre le téléphone. */
    fun chosen(context: Context): String? =
        if (Build.VERSION.SDK_INT >= 33) {
            context.getSystemService(LocaleManager::class.java).applicationLocales
                .takeIf { !it.isEmpty }?.get(0)?.language
        } else prefs(context).getString(KEY_LANG, null)

    /** Enregistre le choix. Avant Android 13, l'écran doit ensuite être recréé ; après, le système s'en charge. */
    fun choose(context: Context, code: String?) {
        if (Build.VERSION.SDK_INT >= 33) {
            context.getSystemService(LocaleManager::class.java).applicationLocales =
                if (code == null) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(code)
        } else {
            prefs(context).edit().putString(KEY_LANG, code).commit()
            applyDefault(context)
        }
    }

    /** Au démarrage de l'appli. */
    fun init(context: Context) {
        if (Build.VERSION.SDK_INT >= 33) {
            // Téléphone passé à Android 13 depuis le choix : on le transmet au système.
            prefs(context).getString(KEY_LANG, null)?.let {
                prefs(context).edit().remove(KEY_LANG).apply()
                choose(context, it)
            }
        } else applyDefault(context)
    }

    private val phoneLocales = LocaleList.getDefault()

    /** Dates relatives et nombres suivent la langue par défaut du processus. */
    private fun applyDefault(context: Context) {
        val code = chosen(context)
        LocaleList.setDefault(if (code == null) phoneLocales else LocaleList(Locale.forLanguageTag(code)))
    }

    /** Réglage à superposer à celui de l'écran, ou null s'il n'y a rien à changer. */
    fun overrideConfig(context: Context): Configuration? {
        if (Build.VERSION.SDK_INT >= 33) return null
        val code = chosen(context) ?: return null
        return Configuration().apply {
            fontScale = 0f // 0 = garder la taille de texte du téléphone.
            setLocale(Locale.forLanguageTag(code))
        }
    }

    fun localized(context: Context): Context = overrideConfig(context)?.let { context.createConfigurationContext(it) } ?: context

    /** Langue réellement affichée, parmi [all]. */
    fun current(context: Context): String = context.str(R.string.lang_code)
}

/** Texte dans la langue de l'appli, hors des écrans Compose. */
fun Context.str(@StringRes id: Int, vararg args: Any): String =
    Lang.localized(this).let { if (args.isEmpty()) it.getString(id) else it.getString(id, *args) }

/** Texte accordé avec [n], qui est aussi son premier paramètre. */
fun Context.plural(@PluralsRes id: Int, n: Int): String = Lang.localized(this).resources.getQuantityString(id, n, n)
