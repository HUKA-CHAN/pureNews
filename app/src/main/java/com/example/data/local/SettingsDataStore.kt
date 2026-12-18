package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.dns.AdGuardDnsProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "purenews_settings")

enum class ReaderThemeMode(val id: String, val label: String) {
    AUTO("auto", "システム連動"),
    PAPER("paper", "ライト (紙面)"),
    SEPIA("sepia", "セピア"),
    DARK("dark", "ダーク"),
    ;

    companion object {
        fun fromId(id: String?): ReaderThemeMode = entries.firstOrNull { it.id == id } ?: AUTO
    }
}

data class AppPreferences(
    val adguardEnabled: Boolean = true,
    val dohProfile: AdGuardDnsProfile = AdGuardDnsProfile.STANDARD,
    val defaultSmartView: Boolean = true,
    val filterNativePr: Boolean = true,
    val readerFontSizeSp: Int = 17,
    val readerTheme: ReaderThemeMode = ReaderThemeMode.AUTO,
)

class SettingsDataStore(private val context: Context) {
    private object Keys {
        val ADGUARD_ENABLED = booleanPreferencesKey("adguard_enabled")
        val DOH_PROFILE = stringPreferencesKey("doh_profile")
        val DEFAULT_SMART_VIEW = booleanPreferencesKey("default_smart_view")
        val FILTER_NATIVE_PR = booleanPreferencesKey("filter_native_pr")
        val READER_FONT_SIZE = intPreferencesKey("reader_font_size")
        val READER_THEME = stringPreferencesKey("reader_theme")
    }

    val preferencesFlow: Flow<AppPreferences> = context.dataStore.data.map { prefs ->
        AppPreferences(
            adguardEnabled = prefs[Keys.ADGUARD_ENABLED] ?: true,
            dohProfile = AdGuardDnsProfile.fromId(prefs[Keys.DOH_PROFILE]),
            defaultSmartView = prefs[Keys.DEFAULT_SMART_VIEW] ?: true,
            filterNativePr = prefs[Keys.FILTER_NATIVE_PR] ?: true,
            readerFontSizeSp = prefs[Keys.READER_FONT_SIZE] ?: 17,
            readerTheme = ReaderThemeMode.fromId(prefs[Keys.READER_THEME]),
        )
    }

    suspend fun setAdGuardEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.ADGUARD_ENABLED] = enabled }
    }

    suspend fun setDohProfile(profile: AdGuardDnsProfile) {
        context.dataStore.edit { it[Keys.DOH_PROFILE] = profile.id }
    }

    suspend fun setDefaultSmartView(smartView: Boolean) {
        context.dataStore.edit { it[Keys.DEFAULT_SMART_VIEW] = smartView }
    }

    suspend fun setFilterNativePr(filter: Boolean) {
        context.dataStore.edit { it[Keys.FILTER_NATIVE_PR] = filter }
    }

    suspend fun setReaderFontSizeSp(sizeSp: Int) {
        context.dataStore.edit { it[Keys.READER_FONT_SIZE] = sizeSp.coerceIn(14, 24) }
    }

    suspend fun setReaderTheme(theme: ReaderThemeMode) {
        context.dataStore.edit { it[Keys.READER_THEME] = theme.id }
    }
}
