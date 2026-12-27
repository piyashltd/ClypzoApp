package com.clypzo.app.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.clypzo.app.ui.theme.ThemeMode
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(
    name = "clypzo_preferences",
)

/** Immutable snapshot of user preferences (no account/profile fields). */
data class UserPreferences(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val autoplayNextEpisode: Boolean = true,
    val preferredQuality: String = "Auto",
    val preferredSubtitleLanguage: String = "",
    val notificationsEnabled: Boolean = true,
    val recentSearches: List<String> = emptyList(),
)

/**
 * DataStore-backed preferences + recent searches. Recent searches are a
 * JSON string list, newest first, de-duplicated case-insensitively and
 * capped at [MAX_RECENT_SEARCHES].
 */
class PreferencesManager(context: Context) {
    private val dataStore: DataStore<Preferences> =
        context.applicationContext.dataStore
    private val gson = Gson()

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val AUTOPLAY_NEXT = booleanPreferencesKey("autoplay_next_episode")
        val PREFERRED_QUALITY = stringPreferencesKey("preferred_quality")
        val PREFERRED_SUBTITLE_LANGUAGE =
            stringPreferencesKey("preferred_subtitle_language")
        val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        val RECENT_SEARCHES = stringPreferencesKey("recent_searches_json")
    }

    val preferences: Flow<UserPreferences> = dataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { prefs ->
            UserPreferences(
                themeMode = prefs[Keys.THEME_MODE]
                    ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                    ?: ThemeMode.DARK,
                autoplayNextEpisode = prefs[Keys.AUTOPLAY_NEXT] ?: true,
                preferredQuality = prefs[Keys.PREFERRED_QUALITY] ?: "Auto",
                preferredSubtitleLanguage =
                    prefs[Keys.PREFERRED_SUBTITLE_LANGUAGE].orEmpty(),
                notificationsEnabled = prefs[Keys.NOTIFICATIONS_ENABLED] ?: true,
                recentSearches = decodeSearches(prefs[Keys.RECENT_SEARCHES]),
            )
        }

    val themeMode: Flow<ThemeMode> = preferences.map { it.themeMode }
    val autoplayNextEpisode: Flow<Boolean> =
        preferences.map { it.autoplayNextEpisode }
    val preferredQuality: Flow<String> = preferences.map { it.preferredQuality }
    val preferredSubtitleLanguage: Flow<String> =
        preferences.map { it.preferredSubtitleLanguage }
    val notificationsEnabled: Flow<Boolean> =
        preferences.map { it.notificationsEnabled }
    val recentSearches: Flow<List<String>> =
        preferences.map { it.recentSearches }

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setAutoplayNextEpisode(enabled: Boolean) {
        dataStore.edit { it[Keys.AUTOPLAY_NEXT] = enabled }
    }

    suspend fun setPreferredQuality(quality: String) {
        dataStore.edit {
            it[Keys.PREFERRED_QUALITY] = quality.ifBlank { "Auto" }
        }
    }

    suspend fun setPreferredSubtitleLanguage(language: String) {
        dataStore.edit { it[Keys.PREFERRED_SUBTITLE_LANGUAGE] = language.trim() }
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.NOTIFICATIONS_ENABLED] = enabled }
    }

    suspend fun addRecentSearch(query: String) {
        val clean = query.trim()
        if (clean.isEmpty()) return
        dataStore.edit { prefs ->
            val current = decodeSearches(prefs[Keys.RECENT_SEARCHES])
            val updated = (listOf(clean) + current.filterNot {
                it.equals(clean, ignoreCase = true)
            }).take(MAX_RECENT_SEARCHES)
            prefs[Keys.RECENT_SEARCHES] = gson.toJson(updated)
        }
    }

    suspend fun removeRecentSearch(query: String) {
        dataStore.edit { prefs ->
            val updated = decodeSearches(prefs[Keys.RECENT_SEARCHES])
                .filterNot { it.equals(query.trim(), ignoreCase = true) }
            prefs[Keys.RECENT_SEARCHES] = gson.toJson(updated)
        }
    }

    suspend fun clearRecentSearches() {
        dataStore.edit { it.remove(Keys.RECENT_SEARCHES) }
    }

    suspend fun current(): UserPreferences = preferences.first()

    private fun decodeSearches(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        val type = object : TypeToken<List<String>>() {}.type
        return runCatching { gson.fromJson<List<String>>(raw, type) }
            .getOrNull().orEmpty()
            .filter { it.isNotBlank() }
            .take(MAX_RECENT_SEARCHES)
    }

    companion object {
        const val MAX_RECENT_SEARCHES = 10
    }
}
