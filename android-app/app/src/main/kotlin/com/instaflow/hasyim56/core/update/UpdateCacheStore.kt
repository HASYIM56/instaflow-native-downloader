package com.instaflow.hasyim56.core.update

import android.content.Context
import android.content.SharedPreferences
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

interface UpdateCacheStore {
    fun loadSnapshot(repositoryFullName: String): CachedUpdateSnapshot?
    fun saveSnapshot(snapshot: CachedUpdateSnapshot)
    fun getDismissedTag(repositoryFullName: String): String?
    fun setDismissedTag(repositoryFullName: String, tag: String?)
    fun clear(repositoryFullName: String? = null)
}

/**
 * Lightweight persistent cache backed by dedicated SharedPreferences to avoid
 * polluting user preferences DataStore or blocking startup I/O.
 */
class SharedPrefsUpdateCacheStore(
    context: Context,
    private val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
) : UpdateCacheStore {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun loadSnapshot(repositoryFullName: String): CachedUpdateSnapshot? {
        val key = snapshotKey(repositoryFullName)
        val raw = prefs.getString(key, null) ?: return null
        return runCatching {
            val decoded = json.decodeFromString<CachedUpdateSnapshot>(raw)
            if (decoded.repositoryFullName.equals(repositoryFullName, ignoreCase = true)) {
                decoded
            } else {
                null
            }
        }.getOrNull()
    }

    override fun saveSnapshot(snapshot: CachedUpdateSnapshot) {
        val key = snapshotKey(snapshot.repositoryFullName)
        runCatching {
            val encoded = json.encodeToString(snapshot)
            prefs.edit().putString(key, encoded).apply()
        }
    }

    override fun getDismissedTag(repositoryFullName: String): String? {
        return prefs.getString(dismissedKey(repositoryFullName), null)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }

    override fun setDismissedTag(repositoryFullName: String, tag: String?) {
        val key = dismissedKey(repositoryFullName)
        val editor = prefs.edit()
        val clean = tag?.trim()
        if (clean.isNullOrEmpty()) {
            editor.remove(key)
        } else {
            editor.putString(key, clean)
        }
        editor.apply()
    }

    override fun clear(repositoryFullName: String?) {
        if (repositoryFullName.isNullOrBlank()) {
            prefs.edit().clear().apply()
        } else {
            prefs.edit()
                .remove(snapshotKey(repositoryFullName))
                .remove(dismissedKey(repositoryFullName))
                .apply()
        }
    }

    private fun normalizeKeySuffix(repo: String): String =
        repo.trim().lowercase().replace(Regex("[^a-z0-9_.-]+"), "_")

    private fun snapshotKey(repo: String): String = "snapshot_${normalizeKeySuffix(repo)}"
    private fun dismissedKey(repo: String): String = "dismissed_${normalizeKeySuffix(repo)}"

    companion object {
        private const val PREFS_NAME = "instaflow_update_cache"
    }
}

/** Pure in-memory implementation for unit tests and ephemeral preview contexts. */
class InMemoryUpdateCacheStore : UpdateCacheStore {
    private val snapshots = mutableMapOf<String, CachedUpdateSnapshot>()
    private val dismissed = mutableMapOf<String, String>()

    override fun loadSnapshot(repositoryFullName: String): CachedUpdateSnapshot? =
        snapshots[repositoryFullName.trim().lowercase()]

    override fun saveSnapshot(snapshot: CachedUpdateSnapshot) {
        snapshots[snapshot.repositoryFullName.trim().lowercase()] = snapshot
    }

    override fun getDismissedTag(repositoryFullName: String): String? =
        dismissed[repositoryFullName.trim().lowercase()]

    override fun setDismissedTag(repositoryFullName: String, tag: String?) {
        val key = repositoryFullName.trim().lowercase()
        val clean = tag?.trim()
        if (clean.isNullOrEmpty()) dismissed.remove(key) else dismissed[key] = clean
    }

    override fun clear(repositoryFullName: String?) {
        if (repositoryFullName.isNullOrBlank()) {
            snapshots.clear()
            dismissed.clear()
        } else {
            val key = repositoryFullName.trim().lowercase()
            snapshots.remove(key)
            dismissed.remove(key)
        }
    }
}
