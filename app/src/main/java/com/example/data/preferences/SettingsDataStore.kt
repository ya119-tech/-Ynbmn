package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.planPrefsDataStore: DataStore<Preferences> by preferencesDataStore(name = "plan_settings")

data class UserSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val studyDayStartMinute: Int = 8 * 60, // 08:00
    val soundEnabled: Boolean = true,
    val vibrationEnabled: Boolean = true,
    val lastCloudSyncMillis: Long? = null
)

data class PersistedTimerState(
    val blockId: String? = null,
    val endEpochMillis: Long? = null,
    val pausedRemainingMillis: Long? = null,
    val isPaused: Boolean = false
)

class SettingsDataStore(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val STUDY_DAY_START_MINUTE = intPreferencesKey("study_day_start_minute")
        val SOUND_ENABLED = booleanPreferencesKey("sound_enabled")
        val VIBRATION_ENABLED = booleanPreferencesKey("vibration_enabled")
        val LAST_CLOUD_SYNC = longPreferencesKey("last_cloud_sync")

        val ACTIVE_TIMER_BLOCK_ID = stringPreferencesKey("active_timer_block_id")
        val ACTIVE_TIMER_END_EPOCH = longPreferencesKey("active_timer_end_epoch")
        val ACTIVE_TIMER_PAUSED_REMAINING = longPreferencesKey("active_timer_paused_remaining")
        val ACTIVE_TIMER_IS_PAUSED = booleanPreferencesKey("active_timer_is_paused")
    }

    val settingsFlow: Flow<UserSettings> = context.planPrefsDataStore.data.map { prefs ->
        val themeRaw = prefs[Keys.THEME_MODE] ?: ThemeMode.SYSTEM.name
        val theme = enumValues<ThemeMode>().firstOrNull { it.name == themeRaw } ?: ThemeMode.SYSTEM
        UserSettings(
            themeMode = theme,
            studyDayStartMinute = prefs[Keys.STUDY_DAY_START_MINUTE] ?: (8 * 60),
            soundEnabled = prefs[Keys.SOUND_ENABLED] ?: true,
            vibrationEnabled = prefs[Keys.VIBRATION_ENABLED] ?: true,
            lastCloudSyncMillis = prefs[Keys.LAST_CLOUD_SYNC]
        )
    }

    val timerStateFlow: Flow<PersistedTimerState> = context.planPrefsDataStore.data.map { prefs ->
        PersistedTimerState(
            blockId = prefs[Keys.ACTIVE_TIMER_BLOCK_ID],
            endEpochMillis = prefs[Keys.ACTIVE_TIMER_END_EPOCH],
            pausedRemainingMillis = prefs[Keys.ACTIVE_TIMER_PAUSED_REMAINING],
            isPaused = prefs[Keys.ACTIVE_TIMER_IS_PAUSED] ?: false
        )
    }

    suspend fun getSettingsOnce(): UserSettings = settingsFlow.first()

    suspend fun getTimerStateOnce(): PersistedTimerState = timerStateFlow.first()

    suspend fun setThemeMode(mode: ThemeMode) {
        context.planPrefsDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setStudyDayStartMinute(minuteOfDay: Int) {
        context.planPrefsDataStore.edit {
            it[Keys.STUDY_DAY_START_MINUTE] = minuteOfDay.coerceIn(0, 23 * 60 + 45)
        }
    }

    suspend fun setSoundEnabled(enabled: Boolean) {
        context.planPrefsDataStore.edit { it[Keys.SOUND_ENABLED] = enabled }
    }

    suspend fun setVibrationEnabled(enabled: Boolean) {
        context.planPrefsDataStore.edit { it[Keys.VIBRATION_ENABLED] = enabled }
    }

    suspend fun setLastCloudSyncMillis(timestamp: Long) {
        context.planPrefsDataStore.edit { it[Keys.LAST_CLOUD_SYNC] = timestamp }
    }

    suspend fun saveRunningTimer(blockId: String, endEpochMillis: Long) {
        context.planPrefsDataStore.edit {
            it[Keys.ACTIVE_TIMER_BLOCK_ID] = blockId
            it[Keys.ACTIVE_TIMER_END_EPOCH] = endEpochMillis
            it.remove(Keys.ACTIVE_TIMER_PAUSED_REMAINING)
            it[Keys.ACTIVE_TIMER_IS_PAUSED] = false
        }
    }

    suspend fun savePausedTimer(blockId: String, remainingMillis: Long) {
        context.planPrefsDataStore.edit {
            it[Keys.ACTIVE_TIMER_BLOCK_ID] = blockId
            it.remove(Keys.ACTIVE_TIMER_END_EPOCH)
            it[Keys.ACTIVE_TIMER_PAUSED_REMAINING] = remainingMillis.coerceAtLeast(0L)
            it[Keys.ACTIVE_TIMER_IS_PAUSED] = true
        }
    }

    suspend fun clearTimerState() {
        context.planPrefsDataStore.edit {
            it.remove(Keys.ACTIVE_TIMER_BLOCK_ID)
            it.remove(Keys.ACTIVE_TIMER_END_EPOCH)
            it.remove(Keys.ACTIVE_TIMER_PAUSED_REMAINING)
            it[Keys.ACTIVE_TIMER_IS_PAUSED] = false
        }
    }
}
