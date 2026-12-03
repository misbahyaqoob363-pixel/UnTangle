package com.untangle.app.data.local.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.untangle.app.domain.model.UserAccount
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "untangle_prefs")

@Singleton
class UserPreferencesRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        const val DEFAULT_API_URL = "https://tangle-misbah-yaqoob.vercel.app/"
        private val KEY_DARK_MODE = booleanPreferencesKey("is_dark_mode")
        private val KEY_API_URL = stringPreferencesKey("api_base_url")
        private val KEY_AUTHENTICATED = booleanPreferencesKey("is_authenticated")
        private val KEY_USER_NAME = stringPreferencesKey("user_name")
        private val KEY_USER_EMAIL = stringPreferencesKey("user_email")
        private val KEY_HAS_SEEN_WELCOME = booleanPreferencesKey("has_seen_welcome")
    }

    val isDarkMode: Flow<Boolean> = context.dataStore.data.map { it[KEY_DARK_MODE] ?: false }
    val apiBaseUrl: Flow<String> = context.dataStore.data.map { normalizeUrl(it[KEY_API_URL] ?: DEFAULT_API_URL) }
    val isAuthenticated: Flow<Boolean> = context.dataStore.data.map { it[KEY_AUTHENTICATED] ?: false }
    val hasSeenWelcome: Flow<Boolean> = context.dataStore.data.map { it[KEY_HAS_SEEN_WELCOME] ?: false }

    val userId: Flow<String> = context.dataStore.data.map { prefs ->
        val email = (prefs[KEY_USER_EMAIL] ?: "guest@untangle.app").trim().lowercase()
        "usr_" + email.hashCode().toUInt().toString(16)
    }

    val userAccount: Flow<UserAccount> = context.dataStore.data.map { prefs ->
        UserAccount(
            name = prefs[KEY_USER_NAME] ?: "Explorer",
            email = prefs[KEY_USER_EMAIL] ?: "guest@untangle.app"
        )
    }

    suspend fun setDarkMode(dark: Boolean) {
        context.dataStore.edit { it[KEY_DARK_MODE] = dark }
    }

    suspend fun setApiBaseUrl(url: String) {
        context.dataStore.edit { it[KEY_API_URL] = normalizeUrl(url) }
    }

    suspend fun setHasSeenWelcome(seen: Boolean) {
        context.dataStore.edit { it[KEY_HAS_SEEN_WELCOME] = seen }
    }

    suspend fun saveAuthSession(name: String, email: String) {
        context.dataStore.edit {
            it[KEY_AUTHENTICATED] = true
            it[KEY_HAS_SEEN_WELCOME] = true
            it[KEY_USER_NAME] = name.ifBlank { "Explorer" }
            it[KEY_USER_EMAIL] = email.ifBlank { "guest@untangle.app" }
        }
    }

    suspend fun signOut() {
        context.dataStore.edit {
            it[KEY_AUTHENTICATED] = false
        }
    }

    private fun normalizeUrl(raw: String): String {
        val trimmed = raw.trim().ifEmpty { DEFAULT_API_URL }
        val withScheme = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) trimmed else "http://$trimmed"
        return if (withScheme.endsWith("/")) withScheme else "$withScheme/"
    }
}
