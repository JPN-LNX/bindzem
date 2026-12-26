package fr.bindzem.music

import java.net.URLDecoder
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.text.Normalizer

/** Lecture et écriture de playlists au format M3U, commun à la plupart des lecteurs de musique. */
object M3u {
    /** Ligne d'un fichier M3U. [label] : « Artiste - Titre », s'il est indiqué. */
    data class Entry(val path: String, val label: String?)

    data class Parsed(val name: String?, val entries: List<Entry>)

    /** Morceau du téléphone à comparer aux lignes du fichier. [path] : chemin complet ou « Music/Jazz/a.mp3 ». */
    class Candidate(val key: String, val path: String, val artist: String, val title: String)

    /** UTF-8, ou à défaut l'encodage des anciens fichiers Windows. */
    fun decode(bytes: ByteArray): String = try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
    } catch (e: CharacterCodingException) {
        String(bytes, Charset.forName("windows-1252"))
    }.removePrefix("\uFEFF")

    fun parse(text: String): Parsed {
        var name: String? = null
        var label: String? = null
        val entries = mutableListOf<Entry>()
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            when {
                line.isEmpty() -> Unit
                line.startsWith("#PLAYLIST:", ignoreCase = true) -> name = line.substringAfter(':').trim().ifEmpty { null }
                // #EXTINF:durée,Artiste - Titre
                line.startsWith("#EXTINF:", ignoreCase = true) -> label = line.substringAfter(',', "").trim().ifEmpty { null }
                line.startsWith("#") -> Unit
                else -> {
                    entries.add(Entry(line, label))
                    label = null
                }
            }
        }
        return Parsed(name, entries)
    }

    private fun fold(s: String) = Normalizer.normalize(s, Normalizer.Form.NFC).lowercase()

    private fun parts(path: String) = fold(path.replace('\\', '/')).split('/').filter { it.isNotEmpty() && it != "." && it != ".." }

    /** Chemins possibles d'une ligne : tel quel, puis décodé s'il est écrit comme une adresse (« Mon%20titre.mp3 »). */
    private fun paths(raw: String): List<List<String>> {
        val plain = parts(raw.removePrefix("file://"))
        if ('%' !in raw) return listOf(plain)
        // « + » est un vrai « + » dans une adresse de fichier.
        val decoded = runCatching { URLDecoder.decode(raw.removePrefix("file://").replace("+", "%2B"), "UTF-8") }.getOrNull()
        return listOfNotNull(plain, decoded?.let(::parts))
    }

    /**
     * Retrouve sur le téléphone les morceaux du fichier, même s'il vient d'un autre appareil : on compare le nom du fichier,
     * puis ses dossiers, et à défaut l'artiste et le titre. Renvoie une clé, ou null, pour chaque ligne.
     */
    fun match(entries: List<Entry>, library: List<Candidate>): List<String?> {
        val byFile = library.map { it to parts(it.path) }.groupBy { it.second.lastOrNull() }
        val byLabel = library.associateBy { fold("${it.artist} - ${it.title}") }
        return entries.map { e ->
            val label = e.label?.let(::fold)
            val best = paths(e.path).firstNotNullOfOrNull { path ->
                byFile[path.lastOrNull()]
                    ?.map { (c, own) -> Triple(c, commonEnd(path, own), label != null && label.endsWith(fold(c.title))) }
                    // « 01.mp3 » existe dans bien des albums : sans dossier commun, le titre indiqué doit correspondre.
                    ?.filter { (_, common, sameTitle) -> common > 1 || path.size == 1 || label == null || sameTitle }
                    ?.maxWithOrNull(compareBy({ it.second }, { it.third }))?.first
            }
            (best ?: label?.let { byLabel[it] })?.key
        }
    }

    private fun commonEnd(a: List<String>, b: List<String>) = a.asReversed().zip(b.asReversed()).takeWhile { (x, y) -> x == y }.size

    fun write(name: String, tracks: List<Track>): String = buildString {
        fun oneLine(s: String) = s.replace(Regex("[\\r\\n]+"), " ")
        append("#EXTM3U\n#PLAYLIST:").append(oneLine(name)).append('\n')
        for (t in tracks) {
            append("#EXTINF:").append(t.durationMs / 1000).append(',').append(oneLine("${t.artist} - ${t.title}")).append('\n')
            append(t.path).append('\n')
        }
    }
}
