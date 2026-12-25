package fr.bindzem.data

import java.text.Normalizer

/** Comparaison de textes sans tenir compte des majuscules ni des accents : recherche d'épisodes et mots masqués. */
object TextMatch {
    /** Lettre de base, en minuscule, des alphabets latin, grec et cyrillique (« É » donne « e »). 0 = accent seul, ignoré. */
    private val base = CharArray(0x530) { i ->
        val c = i.toChar()
        if (i in 0x300..0x36F) '\u0000' else Normalizer.normalize(c.toString(), Normalizer.Form.NFD).first().lowercaseChar()
    }

    private fun StringBuilder.addFolded(c: Char) {
        val f = if (c.code < base.size) base[c.code] else c.lowercaseChar()
        if (f != '\u0000') append(f)
    }

    fun fold(s: String): String = StringBuilder(s.length).apply { for (c in s) addFolded(c) }.toString()

    private val accentedEntity = Regex("([A-Za-z])(acute|grave|circ|uml|cedil|tilde|ring|caron|slash)")

    /** Comme [fold], pour un contenu HTML : sans les balises, et avec les lettres écrites en code (« &eacute; »). */
    fun foldHtml(html: String): String {
        val out = StringBuilder(html.length)
        var i = 0
        while (i < html.length) {
            val c = html[i]
            if (c == '<' && i + 1 < html.length && (html[i + 1].isLetter() || html[i + 1] == '/' || html[i + 1] == '!')) {
                val end = html.indexOf('>', i)
                if (end < 0) break
                // Un paragraphe ou un retour à la ligne sépare deux mots ; <b> ou <a> peuvent être au milieu d'un mot.
                val tag = html.substring(i + 1, minOf(end, i + 4)).trimStart('/').lowercase()
                if (!(tag.length == 1 && tag in "abiu") && !tag.startsWith("a ") && !tag.startsWith("em") && !tag.startsWith("st") && !tag.startsWith("sp")) out.append(' ')
                i = end + 1
                continue
            }
            if (c == '&') {
                val end = html.indexOf(';', i)
                if (end in i + 2..i + 10) {
                    val name = html.substring(i + 1, end)
                    val decoded = when {
                        name.startsWith("#x") || name.startsWith("#X") -> name.drop(2).toIntOrNull(16)?.takeIf { it in 1..0xFFFF }?.toChar()
                        name.startsWith("#") -> name.drop(1).toIntOrNull()?.takeIf { it in 1..0xFFFF }?.toChar()
                        name == "amp" -> '&'
                        name == "rsquo" -> '’'
                        name == "nbsp" -> ' '
                        else -> accentedEntity.matchEntire(name)?.let { it.groupValues[1][0] }
                    }
                    if (decoded != null) {
                        out.addFolded(decoded)
                        i = end + 1
                        continue
                    }
                }
            }
            out.addFolded(c)
            i++
        }
        return out.toString()
    }

    /** Mots d'une recherche, prêts à être comparés à un texte passé par [fold]. */
    fun terms(query: String): List<String> = fold(query).split(Regex("\\s+")).filter { it.isNotEmpty() }.distinct()

    /** Alphabets qui séparent les mots par des espaces, sans article collé au mot (contrairement à l'arabe). */
    private val spaced = setOf(
        Character.UnicodeScript.LATIN, Character.UnicodeScript.CYRILLIC, Character.UnicodeScript.GREEK, Character.UnicodeScript.DEVANAGARI,
    )

    private fun isWordChar(c: Char) = c.isLetterOrDigit() ||
        Character.getType(c).let { it == Character.NON_SPACING_MARK.toInt() || it == Character.COMBINING_SPACING_MARK.toInt() }

    /**
     * Vrai si [foldedText] contient [foldedWord] au début d'un mot : « pub » trouve « publicité », mais pas « république ».
     * En chinois, japonais et arabe, le mot est cherché partout.
     */
    fun hasWord(foldedText: String, foldedWord: String): Boolean {
        if (foldedWord.isEmpty()) return false
        val anywhere = foldedWord[0].let { it.isLetter() && Character.UnicodeScript.of(it.code) !in spaced }
        var at = foldedText.indexOf(foldedWord)
        while (at >= 0) {
            if (anywhere || at == 0 || !isWordChar(foldedWord[0]) || !isWordChar(foldedText[at - 1])) return true
            at = foldedText.indexOf(foldedWord, at + 1)
        }
        return false
    }
}
