package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.qrDataStore: DataStore<Preferences> by preferencesDataStore(name = "thambqr_prefs")

object ThemeModes {
    const val SYSTEM = "system"
    const val LIGHT = "light"
    const val DARK = "dark"
}

data class QrUserPreferences(
    val autoCopyOnScan: Boolean = true,
    val vibrateOnScan: Boolean = true,
    val webhookEnabled: Boolean = false,
    val webhookTemplate: String = "",
    val batchTitle: String = "",
    val themeMode: String = ThemeModes.SYSTEM
)

class QrPreferencesRepository(private val context: Context) {
    private object Keys {
        val AUTO_COPY = booleanPreferencesKey("auto_copy_on_scan")
        val VIBRATE = booleanPreferencesKey("vibrate_on_scan")
        val WEBHOOK_ENABLED = booleanPreferencesKey("webhook_enabled")
        val WEBHOOK_TEMPLATE = stringPreferencesKey("webhook_template")
        val BATCH_TITLE = stringPreferencesKey("batch_title")
        val THEME_MODE = stringPreferencesKey("theme_mode")
    }

    val preferencesFlow: Flow<QrUserPreferences> = context.qrDataStore.data.map { prefs ->
        QrUserPreferences(
            autoCopyOnScan = prefs[Keys.AUTO_COPY] ?: true,
            vibrateOnScan = prefs[Keys.VIBRATE] ?: true,
            webhookEnabled = prefs[Keys.WEBHOOK_ENABLED] ?: false,
            webhookTemplate = prefs[Keys.WEBHOOK_TEMPLATE].orEmpty(),
            batchTitle = prefs[Keys.BATCH_TITLE].orEmpty(),
            themeMode = prefs[Keys.THEME_MODE] ?: ThemeModes.SYSTEM
        )
    }

    suspend fun setAutoCopyOnScan(enabled: Boolean) {
        context.qrDataStore.edit { it[Keys.AUTO_COPY] = enabled }
    }

    suspend fun setVibrateOnScan(enabled: Boolean) {
        context.qrDataStore.edit { it[Keys.VIBRATE] = enabled }
    }

    suspend fun setWebhookConfig(enabled: Boolean, template: String) {
        context.qrDataStore.edit {
            it[Keys.WEBHOOK_ENABLED] = enabled
            it[Keys.WEBHOOK_TEMPLATE] = template.trim()
        }
    }

    suspend fun setBatchTitle(title: String) {
        context.qrDataStore.edit {
            it[Keys.BATCH_TITLE] = title.trim()
        }
    }

    suspend fun setThemeMode(mode: String) {
        val normalized = when (mode) {
            ThemeModes.LIGHT, ThemeModes.DARK -> mode
            else -> ThemeModes.SYSTEM
        }
        context.qrDataStore.edit {
            it[Keys.THEME_MODE] = normalized
        }
    }
}
