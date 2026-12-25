package fr.bindzem.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray

/**
 * Mots masqués : un élément dont le titre en contient un n'apparaît ni sur l'Accueil, ni dans la page de son abonnement.
 * Rien n'est effacé : retirer le mot fait revenir les éléments.
 */
class KeywordFilters(context: Context) {
    private val prefs = context.getSharedPreferences("bindzem", Context.MODE_PRIVATE)
    private val _words = MutableStateFlow(load())
    val words: StateFlow<List<String>> = _words

    private fun load(): List<String> = JSONArray(prefs.getString(KEY, null) ?: "[]").let { a -> (0 until a.length()).map(a::getString) }

    private fun save(words: List<String>) {
        prefs.edit().putString(KEY, JSONArray(words).toString()).apply()
        _words.value = words
    }

    /** Ajoute un mot ou une expression ; sans effet s'il y est déjà. */
    fun add(input: String) {
        val word = input.trim().replace(Regex("\\s+"), " ")
        if (word.isEmpty() || _words.value.any { TextMatch.fold(it) == TextMatch.fold(word) }) return
        save(_words.value + word)
    }

    fun remove(word: String) = save(_words.value - word)

    companion object {
        private const val KEY = "hidden_words"

        /** Test à appliquer aux titres pour [words]. */
        fun matcher(words: List<String>): (String) -> Boolean {
            val folded = words.map(TextMatch::fold)
            return { title -> folded.isNotEmpty() && TextMatch.fold(title).let { t -> folded.any { TextMatch.hasWord(t, it) } } }
        }
    }
}
