package fr.bindzem.music

/** Noms de genres lus dans les fichiers audio. */
object Genres {
    /** Genres numérotés de la norme ID3v1 : de vieux MP3 indiquent « 17 » ou « (17) » pour Rock. */
    private val id3 = (
        "Blues|Classic Rock|Country|Dance|Disco|Funk|Grunge|Hip-Hop|Jazz|Metal|New Age|Oldies|Other|Pop|R&B|Rap|Reggae|Rock|Techno|" +
            "Industrial|Alternative|Ska|Death Metal|Pranks|Soundtrack|Euro-Techno|Ambient|Trip-Hop|Vocal|Jazz+Funk|Fusion|Trance|" +
            "Classical|Instrumental|Acid|House|Game|Sound Clip|Gospel|Noise|Alternative Rock|Bass|Soul|Punk|Space|Meditative|" +
            "Instrumental Pop|Instrumental Rock|Ethnic|Gothic|Darkwave|Techno-Industrial|Electronic|Pop-Folk|Eurodance|Dream|" +
            "Southern Rock|Comedy|Cult|Gangsta|Top 40|Christian Rap|Pop/Funk|Jungle|Native American|Cabaret|New Wave|Psychedelic|" +
            "Rave|Showtunes|Trailer|Lo-Fi|Tribal|Acid Punk|Acid Jazz|Polka|Retro|Musical|Rock & Roll|Hard Rock"
        ).split('|')

    private val numbered = Regex("""\((\d{1,3})\)(.*)|(\d{1,3})""")

    /** Genres d'un morceau : « Rock; Pop » en donne deux. Vide si le fichier n'en indique pas. */
    fun parse(raw: String?): List<String> = raw.orEmpty().split(';', '\u0000').mapNotNull { part ->
        val s = part.trim()
        val m = numbered.matchEntire(s)
        val name = if (m == null) s else m.groupValues[2].trim().ifEmpty { id3.getOrNull((m.groupValues[1] + m.groupValues[3]).toInt()) ?: "" }
        name.takeIf { it.isNotEmpty() && it != "<unknown>" }
    }.distinctBy { it.lowercase() }

    /**
     * Morceaux par genre, par ordre alphabétique ; ceux sans genre à la fin, sous null.
     * « rock » et « Rock » sont réunis, sous l'écriture la plus fréquente.
     */
    fun group(tracks: List<Track>): List<Pair<String?, List<Track>>> {
        val groups = tracks.flatMap { t -> t.genres.map { it to t } }.groupBy { it.first.lowercase() }.toSortedMap().values.map { l ->
            l.groupingBy { it.first }.eachCount().maxBy { it.value }.key to l.map { it.second }
        }
        val none = tracks.filter { it.genres.isEmpty() }
        return if (none.isEmpty()) groups else groups + (null to none)
    }
}
