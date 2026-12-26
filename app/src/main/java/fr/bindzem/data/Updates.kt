package fr.bindzem.data

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Version plus récente que celle installée. [notes] : ses nouveautés, en français. */
data class Update(val version: String, val apkUrl: String, val notes: String)

/**
 * Nouvelle version de l'appli, cherchée une fois par jour dans les Releases GitHub.
 * Rien n'est téléchargé par l'appli : l'APK s'ouvre dans le navigateur, si l'utilisateur le demande.
 * Installée par un magasin (F-Droid…), l'appli ne cherche rien : c'est lui qui la met à jour.
 */
class Updates(private val context: Context) {
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val installed: String = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0"

    val managedByStore = installer() in STORES

    private val _enabled = MutableStateFlow(prefs.getBoolean("enabled", true))
    val enabled: StateFlow<Boolean> = _enabled

    private val _available = MutableStateFlow(saved())
    /** Version à installer, ou null si l'appli est à jour. */
    val available: StateFlow<Update?> = _available

    fun setEnabled(value: Boolean) {
        prefs.edit().putBoolean("enabled", value).apply()
        _enabled.value = value
        _available.value = saved()
    }

    /** Dernière version trouvée, si elle est plus récente que celle installée. */
    private fun saved(): Update? {
        if (managedByStore || !prefs.getBoolean("enabled", true)) return null
        val version = prefs.getString("version", null) ?: return null
        val url = prefs.getString("url", null) ?: return null
        return Update(version, url, prefs.getString("notes", null) ?: "").takeIf { isNewer(version, installed) }
    }

    /** Cherche au plus une fois par jour. Un échec est sans message : la recherche est refaite à la prochaine ouverture. */
    suspend fun check() {
        val now = System.currentTimeMillis()
        // L'horloge du téléphone a pu reculer : une date future ne bloque pas la recherche.
        if (managedByStore || !enabled.value || now - prefs.getLong("checked", 0) in 0 until DAY_MS) return
        val latest = try {
            withContext(Dispatchers.IO) { parse(fetch()) }
        } catch (_: Exception) {
            return
        }
        prefs.edit().apply {
            putLong("checked", now)
            if (latest != null) {
                putString("version", latest.version)
                putString("url", latest.apkUrl)
                putString("notes", latest.notes)
            }
        }.apply()
        _available.value = saved()
    }

    /** Version à annoncer : chacune ne l'est qu'une fois, le menu ⋮ la garde ensuite. */
    fun toAnnounce(): Update? = available.value?.takeIf { it.version != prefs.getString("announced", null) }
    fun setAnnounced(update: Update) = prefs.edit().putString("announced", update.version).apply()

    private fun fetch(): String {
        val conn = URL(LATEST).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 20_000
        conn.setRequestProperty("User-Agent", "BindZem")
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        try {
            if (conn.responseCode != 200) throw Exception("HTTP ${conn.responseCode}")
            return conn.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8)
        } finally {
            conn.disconnect()
        }
    }

    private fun installer(): String? = try {
        if (Build.VERSION.SDK_INT >= 30) context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName
        else @Suppress("DEPRECATION") context.packageManager.getInstallerPackageName(context.packageName)
    } catch (_: Exception) {
        null
    }

    companion object {
        private const val REPO = "JPN-LNX/bindzem"
        private const val LATEST = "https://api.github.com/repos/$REPO/releases/latest"
        private const val DAY_MS = 24 * 60 * 60 * 1000L

        /** Applis qui mettent BindZem à jour elles-mêmes. */
        private val STORES = setOf(
            "org.fdroid.fdroid", "org.fdroid.fdroid.privileged", "org.fdroid.basic", "com.looker.droidify",
            "com.machiav3lli.fdroid", "nya.kitsunyan.foxydroid", "com.aurora.adroid",
            "dev.imranr.obtainium", "dev.imranr.obtainium.fdroid", "com.android.vending",
        )

        /** Lit la réponse de GitHub ; null si l'APK n'est pas (encore) en ligne. */
        fun parse(json: String): Update? {
            val release = JSONObject(json)
            val assets = release.getJSONArray("assets")
            val apk = (0 until assets.length()).map { assets.getJSONObject(it).getString("browser_download_url") }
                .firstOrNull { it.startsWith("https://github.com/$REPO/releases/download/", ignoreCase = true) && it.endsWith(".apk") }
                ?: return null
            val notes = if (release.isNull("body")) "" else release.getString("body").trim()
            return Update(release.getString("tag_name").removePrefix("v"), apk, notes)
        }

        /** Compare les numéros un à un : 0.10.0 est plus récent que 0.9.2. */
        fun isNewer(version: String, than: String): Boolean {
            val a = version.split('.').map { it.toIntOrNull() ?: 0 }
            val b = than.split('.').map { it.toIntOrNull() ?: 0 }
            for (i in 0 until maxOf(a.size, b.size)) {
                val d = (a.getOrNull(i) ?: 0) - (b.getOrNull(i) ?: 0)
                if (d != 0) return d > 0
            }
            return false
        }
    }
}
