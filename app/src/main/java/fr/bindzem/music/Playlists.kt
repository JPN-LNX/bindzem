package fr.bindzem.music

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * Playlist créée par l'utilisateur. [keys] : les morceaux ([Track.key]), dans l'ordre et sans doublon.
 * Un morceau introuvable (carte SD retirée…) garde sa place, mais n'est pas affiché.
 */
data class Playlist(val id: Long, val name: String, val keys: List<String>)

/** Playlists de l'onglet Musique, gardées dans les préférences. */
class Playlists(context: Context) {
    private val prefs = context.getSharedPreferences("playlists", Context.MODE_PRIVATE)
    private val _all = MutableStateFlow(load())
    /** Par ordre alphabétique. */
    val all: StateFlow<List<Playlist>> = _all

    private fun load(): List<Playlist> = JSONArray(prefs.getString(KEY, null) ?: "[]").let { a ->
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            val keys = o.getJSONArray("tracks")
            Playlist(o.getLong("id"), o.getString("name"), (0 until keys.length()).map(keys::getString))
        }
    }

    private fun save(list: List<Playlist>) {
        val json = JSONArray()
        for (p in list) json.put(JSONObject().put("id", p.id).put("name", p.name).put("tracks", JSONArray(p.keys)))
        prefs.edit().putString(KEY, json.toString()).apply()
        _all.value = list.sortedBy { it.name.lowercase() }
    }

    private fun update(id: Long, change: (Playlist) -> Playlist) = save(_all.value.map { if (it.id == id) change(it) else it })

    fun get(id: Long): Playlist? = _all.value.firstOrNull { it.id == id }

    /** Nom libre : « Jazz (2) » s'il y a déjà une playlist « Jazz ». */
    private fun freeName(name: String, except: Long? = null): String {
        val used = _all.value.filter { it.id != except }.map { it.name.lowercase() }.toSet()
        return generateSequence(1) { it + 1 }.map { if (it == 1) name else "$name ($it)" }.first { it.lowercase() !in used }
    }

    fun create(name: String, keys: List<String>): Playlist {
        val p = Playlist((_all.value.maxOfOrNull { it.id } ?: 0) + 1, freeName(name.trim()), keys.distinct())
        save(_all.value + p)
        return p
    }

    fun rename(id: Long, name: String) = update(id) { it.copy(name = freeName(name.trim(), except = id)) }

    fun delete(id: Long) = save(_all.value.filter { it.id != id })

    /** Ajoute à la fin les morceaux qui n'y sont pas encore ; renvoie leur nombre. */
    fun add(id: Long, keys: List<String>): Int {
        val present = get(id)?.keys?.toSet() ?: return 0
        val new = keys.distinct().filter { it !in present }
        if (new.isNotEmpty()) update(id) { it.copy(keys = it.keys + new) }
        return new.size
    }

    fun remove(id: Long, key: String) = update(id) { it.copy(keys = it.keys - key) }

    /** Remet un morceau retiré à sa place. */
    fun restore(id: Long, key: String, index: Int) = update(id) { p ->
        if (key in p.keys) p else p.copy(keys = p.keys.toMutableList().apply { add(index.coerceIn(0, size), key) })
    }

    /** Nouvel ordre des morceaux affichés. */
    fun reorder(id: Long, shown: List<String>) = update(id) { it.copy(keys = merge(it.keys, shown)) }

    /** Morceau effacé du téléphone. */
    fun forget(key: String) {
        if (_all.value.any { key in it.keys }) save(_all.value.map { it.copy(keys = it.keys - key) })
    }

    companion object {
        private const val KEY = "playlists"

        /** Range [shown] dans son nouvel ordre, sans déplacer les morceaux de [keys] qui ne sont pas affichés. */
        fun merge(keys: List<String>, shown: List<String>): List<String> {
            val present = keys.toSet()
            val moved = shown.filter { it in present }
            val movedSet = moved.toSet()
            val next = moved.iterator()
            return keys.map { if (it in movedSet) next.next() else it }
        }
    }
}
