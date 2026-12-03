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
        const val DEFAULT_API_URL = "https://un-tangle-silk.vercel.app/"
        private val KEY_DARK_MODE = booleanPreferencesKey("is_dark_mode")
        private val KEY_API_URL = stringPreferencesKey("api_base_url")
        private val KEY_AUTHENTICATED = booleanPreferencesKey("is_authenticated")
        private val KEY_USER_NAME = stringPreferencesKey("user_name")
        private val KEY_USER_EMAIL = stringPreferencesKey("user_email")
        private val KEY_USER_BIO = stringPreferencesKey("user_bio")
        private val KEY_USER_ROLE = stringPreferencesKey("user_role")
        private val KEY_USER_CHAR = stringPreferencesKey("user_char")
        private val KEY_THEM_CHAR = stringPreferencesKey("them_char")
        private val KEY_LOCAL_FIRST = booleanPreferencesKey("local_first_processing")
        private val KEY_AUTO_ANONYMIZE = booleanPreferencesKey("auto_anonymize_names")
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
            email = prefs[KEY_USER_EMAIL] ?: "guest@untangle.app",
            role = prefs[KEY_USER_ROLE] ?: "UnTangle Member",
            bio = prefs[KEY_USER_BIO] ?: "Decoding chat patterns & spotting mixed signals.",
            userChar = prefs[KEY_USER_CHAR] ?: "sparky",
            themChar = prefs[KEY_THEM_CHAR] ?: "boba",
            localFirstProcessing = prefs[KEY_LOCAL_FIRST] ?: true,
            autoAnonymizeNames = prefs[KEY_AUTO_ANONYMIZE] ?: false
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

    suspend fun saveAuthSession(
        name: String,
        email: String,
        bio: String = "Decoding chat patterns & spotting mixed signals.",
        role: String = "UnTangle Member",
        userChar: String = "sparky",
        themChar: String = "boba"
    ) {
        context.dataStore.edit {
            it[KEY_AUTHENTICATED] = true
            it[KEY_HAS_SEEN_WELCOME] = true
            it[KEY_USER_NAME] = name.ifBlank { "Explorer" }
            it[KEY_USER_EMAIL] = email.trim().lowercase().ifBlank { "guest@untangle.app" }
            it[KEY_USER_BIO] = bio.ifBlank { "Decoding chat patterns & spotting mixed signals." }
            it[KEY_USER_ROLE] = role.ifBlank { "UnTangle Member" }
            it[KEY_USER_CHAR] = userChar.ifBlank { "sparky" }
            it[KEY_THEM_CHAR] = themChar.ifBlank { "boba" }
        }
    }

    suspend fun updateProfileLocal(
        name: String,
        email: String,
        bio: String,
        userChar: String,
        themChar: String
    ) {
        context.dataStore.edit {
            it[KEY_USER_NAME] = name.ifBlank { "Explorer" }
            if (email.isNotBlank()) it[KEY_USER_EMAIL] = email.trim().lowercase()
            it[KEY_USER_BIO] = bio
            it[KEY_USER_CHAR] = userChar
            it[KEY_THEM_CHAR] = themChar
        }
    }

    suspend fun setPrivacyToggles(localFirst: Boolean? = null, autoAnonymize: Boolean? = null) {
        context.dataStore.edit {
            if (localFirst != null) it[KEY_LOCAL_FIRST] = localFirst
            if (autoAnonymize != null) it[KEY_AUTO_ANONYMIZE] = autoAnonymize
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
