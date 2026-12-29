package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "chatwave_prefs")

data class AppPreferences(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val languageTag: String = "en",
    val notificationsEnabled: Boolean = true,
    val showSenderInNotifications: Boolean = true,
    val onboardingCompletedUid: String = "",
)

class PreferencesManager(context: Context) {
    private val appContext = context.applicationContext

    val preferencesFlow: Flow<AppPreferences> = appContext.dataStore.data.map { prefs ->
        AppPreferences(
            themeMode = ThemeMode.fromStorage(prefs[KEY_THEME_MODE]),
            languageTag = prefs[KEY_LANGUAGE] ?: "en",
            notificationsEnabled = prefs[KEY_NOTIFS_ENABLED] ?: true,
            showSenderInNotifications = prefs[KEY_NOTIFS_SHOW_SENDER] ?: true,
            onboardingCompletedUid = prefs[KEY_ONBOARDED_UID] ?: "",
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        appContext.dataStore.edit { it[KEY_THEME_MODE] = mode.storageValue }
    }

    suspend fun setLanguageTag(tag: String) {
        appContext.dataStore.edit { it[KEY_LANGUAGE] = tag }
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        appContext.dataStore.edit { it[KEY_NOTIFS_ENABLED] = enabled }
    }

    suspend fun setShowSenderInNotifications(showSender: Boolean) {
        appContext.dataStore.edit { it[KEY_NOTIFS_SHOW_SENDER] = showSender }
    }

    suspend fun markOnboardingCompleted(uid: String) {
        appContext.dataStore.edit { it[KEY_ONBOARDED_UID] = uid }
    }

    private companion object {
        val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        val KEY_LANGUAGE = stringPreferencesKey("language_tag")
        val KEY_NOTIFS_ENABLED = booleanPreferencesKey("notifications_enabled")
        val KEY_NOTIFS_SHOW_SENDER = booleanPreferencesKey("notifications_show_sender")
        val KEY_ONBOARDED_UID = stringPreferencesKey("onboarding_completed_uid")
    }
}
