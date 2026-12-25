package fr.bindzem.data

/** Compte Bluesky ou Mastodon trouvé pour un abonnement. [handle] peut être passé à [Repository.addSocial]. */
data class SocialAccount(val handle: String, val name: String, val network: String)

/** Cherche, dans la page d'un site, les comptes Bluesky et Mastodon qu'il indique. */
object SocialLinks {
    const val BLUESKY = "Bluesky"
    const val MASTODON = "Mastodon"

    /** Sites dont les adresses ressemblent à celles de Mastodon (https://site/@nom). */
    private val notMastodon = listOf(
        "youtube.com", "twitter.com", "x.com", "tiktok.com", "threads.net", "threads.com", "medium.com", "instagram.com",
        "facebook.com", "linkedin.com", "pinterest.com", "telegram.me", "t.me", "flipboard.com", "substack.com", "gmail.com",
    )

    // Une adresse suivie de « /post/… » est une publication, souvent de quelqu'un d'autre.
    private val blueskyLink = Regex("bsky\\.app/profile/([a-z0-9][a-z0-9.-]*\\.[a-z]{2,})(?![a-z0-9.-]|/post)", RegexOption.IGNORE_CASE)
    private val blueskyName = Regex("(?<![\\w.@/-])@?([a-z0-9][a-z0-9-]*\\.bsky\\.social)(?![\\w-])", RegexOption.IGNORE_CASE)
    private val mastodonLink = Regex("https?://([a-z0-9.-]+\\.[a-z]{2,})/@([a-z0-9_]+)(?![\\w/@.-])", RegexOption.IGNORE_CASE)
    private val mastodonName = Regex("(?<![\\w.@/-])@([a-z0-9_]+)@([a-z0-9-]+(?:\\.[a-z0-9-]+)*\\.[a-z]{2,})(?![\\w-])", RegexOption.IGNORE_CASE)

    /** Comptes indiqués par la page, à vérifier : (réseau, adresse du compte), les plus cités d'abord. */
    fun find(html: String): List<Pair<String, String>> {
        // Adresses échappées dans du JSON ou dans un lien de redirection.
        val page = html.replace("\\/", "/").replace("%2F", "/", true).replace("%3A", ":", true).replace("%40", "@").replace("&#64;", "@")
        val bluesky = (blueskyLink.findAll(page) + blueskyName.findAll(page)).map { BLUESKY to it.groupValues[1].lowercase() }
        val mastodon = mastodonLink.findAll(page).map { it.groupValues[2] to it.groupValues[1] } +
            mastodonName.findAll(page).map { it.groupValues[1] to it.groupValues[2] }
        val all = bluesky + mastodon.map { (name, host) -> name to host.lowercase().removePrefix("www.") }
            .filter { (_, host) -> notMastodon.none { host == it || host.endsWith(".$it") } }
            .map { (name, host) -> MASTODON to "@$name@$host" }
        return all.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
    }

    /**
     * Nom de domaine du site, s'il peut servir de nom de compte Bluesky (seul le propriétaire du domaine peut le faire).
     * Null pour une page rangée dans un site plus grand, ou chez un hébergeur.
     */
    fun domainHandle(siteUrl: String): String? {
        val url = try { java.net.URL(siteUrl) } catch (_: java.net.MalformedURLException) { return null }
        if (url.path.orEmpty().trim('/').isNotEmpty() || !url.query.isNullOrEmpty()) return null
        return url.host.lowercase().removePrefix("www.").takeIf { h -> h.contains('.') && notMastodon.none { h == it || h.endsWith(".$it") } }
    }
}
