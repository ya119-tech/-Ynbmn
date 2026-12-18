package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.calendar.ClockSyncMode
import com.example.data.local.StudyBlockEntity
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
    val lastCloudSyncMillis: Long? = null,
    val clockSyncMode: ClockSyncMode = ClockSyncMode.DEVICE,
    val alarmSoundUri: String? = null,
    val alarmSoundTitle: String = DEFAULT_ALARM_SOUND_TITLE
) {
    companion object {
        const val DEFAULT_ALARM_SOUND_TITLE = "زنگ پیش‌فرض آلارم گوشی"
    }
}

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
        val CLOCK_SYNC_MODE = stringPreferencesKey("clock_sync_mode")
        val ALARM_SOUND_URI = stringPreferencesKey("alarm_sound_uri")
        val ALARM_SOUND_TITLE = stringPreferencesKey("alarm_sound_title")

        val ACTIVE_TIMER_BLOCK_ID = stringPreferencesKey("active_timer_block_id")
        val ACTIVE_TIMER_END_EPOCH = longPreferencesKey("active_timer_end_epoch")
        val ACTIVE_TIMER_PAUSED_REMAINING = longPreferencesKey("active_timer_paused_remaining")
        val ACTIVE_TIMER_IS_PAUSED = booleanPreferencesKey("active_timer_is_paused")

        val PENDING_START_ALARM_BLOCK_ID = stringPreferencesKey("pending_start_alarm_block_id")
        val PENDING_START_ALARM_AT = longPreferencesKey("pending_start_alarm_at")
        val ACKNOWLEDGED_START_ALARM_KEYS = stringSetPreferencesKey("acknowledged_start_alarm_keys")

        val COMPLETED_DAY_DATES = stringSetPreferencesKey("completed_day_dates")
        val PENDING_FINISHED_BLOCK_ID = stringPreferencesKey("pending_finished_block_id")
    }

    val settingsFlow: Flow<UserSettings> = context.planPrefsDataStore.data.map { prefs ->
        val themeRaw = prefs[Keys.THEME_MODE] ?: ThemeMode.SYSTEM.name
        val theme = enumValues<ThemeMode>().firstOrNull { it.name == themeRaw } ?: ThemeMode.SYSTEM
        val clockRaw = prefs[Keys.CLOCK_SYNC_MODE] ?: ClockSyncMode.DEVICE.name
        val clockMode = enumValues<ClockSyncMode>().firstOrNull { it.name == clockRaw } ?: ClockSyncMode.DEVICE
        UserSettings(
            themeMode = theme,
            studyDayStartMinute = prefs[Keys.STUDY_DAY_START_MINUTE] ?: (8 * 60),
            soundEnabled = prefs[Keys.SOUND_ENABLED] ?: true,
            vibrationEnabled = prefs[Keys.VIBRATION_ENABLED] ?: true,
            lastCloudSyncMillis = prefs[Keys.LAST_CLOUD_SYNC],
            clockSyncMode = clockMode,
            alarmSoundUri = prefs[Keys.ALARM_SOUND_URI],
            alarmSoundTitle = prefs[Keys.ALARM_SOUND_TITLE] ?: UserSettings.DEFAULT_ALARM_SOUND_TITLE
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

    val completedDayDatesFlow: Flow<Set<String>> = context.planPrefsDataStore.data.map { prefs ->
        prefs[Keys.COMPLETED_DAY_DATES].orEmpty()
    }

    suspend fun getSettingsOnce(): UserSettings = settingsFlow.first()

    suspend fun getTimerStateOnce(): PersistedTimerState = timerStateFlow.first()

    suspend fun getCompletedDayDatesOnce(): Set<String> = completedDayDatesFlow.first()

    suspend fun isDayCompleted(dateIso: String): Boolean =
        dateIso in getCompletedDayDatesOnce()

    suspend fun markDayCompleted(dateIso: String) {
        context.planPrefsDataStore.edit { prefs ->
            val current = prefs[Keys.COMPLETED_DAY_DATES].orEmpty().toMutableSet()
            current.add(dateIso)
            prefs[Keys.COMPLETED_DAY_DATES] = current
        }
    }

    suspend fun reopenDay(dateIso: String) {
        context.planPrefsDataStore.edit { prefs ->
            val current = prefs[Keys.COMPLETED_DAY_DATES].orEmpty().toMutableSet()
            if (current.remove(dateIso)) {
                prefs[Keys.COMPLETED_DAY_DATES] = current
            }
        }
    }

    suspend fun setCompletedDayDates(dates: Set<String>) {
        context.planPrefsDataStore.edit { prefs ->
            prefs[Keys.COMPLETED_DAY_DATES] = dates
        }
    }

    suspend fun setPendingFinishedBlockId(blockId: String?) {
        context.planPrefsDataStore.edit { prefs ->
            if (blockId.isNullOrBlank()) {
                prefs.remove(Keys.PENDING_FINISHED_BLOCK_ID)
            } else {
                prefs[Keys.PENDING_FINISHED_BLOCK_ID] = blockId
            }
        }
    }

    suspend fun getPendingFinishedBlockId(): String? =
        context.planPrefsDataStore.data.first()[Keys.PENDING_FINISHED_BLOCK_ID]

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

    suspend fun setClockSyncMode(mode: ClockSyncMode) {
        context.planPrefsDataStore.edit { it[Keys.CLOCK_SYNC_MODE] = mode.name }
    }

    suspend fun setAlarmSound(uri: String?, title: String) {
        context.planPrefsDataStore.edit {
            if (uri.isNullOrBlank()) {
                it.remove(Keys.ALARM_SOUND_URI)
                it[Keys.ALARM_SOUND_TITLE] = UserSettings.DEFAULT_ALARM_SOUND_TITLE
            } else {
                it[Keys.ALARM_SOUND_URI] = uri
                it[Keys.ALARM_SOUND_TITLE] = title.ifBlank { "زنگ انتخابی دستگاه" }
            }
        }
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

    suspend fun setPendingStartAlarm(blockId: String?, triggeredAtMillis: Long = System.currentTimeMillis()) {
        context.planPrefsDataStore.edit {
            if (blockId.isNullOrBlank()) {
                it.remove(Keys.PENDING_START_ALARM_BLOCK_ID)
                it.remove(Keys.PENDING_START_ALARM_AT)
            } else {
                it[Keys.PENDING_START_ALARM_BLOCK_ID] = blockId
                it[Keys.PENDING_START_ALARM_AT] = triggeredAtMillis
            }
        }
    }

    suspend fun getPendingStartAlarmBlockId(): String? {
        val prefs = context.planPrefsDataStore.data.first()
        val id = prefs[Keys.PENDING_START_ALARM_BLOCK_ID] ?: return null
        val at = prefs[Keys.PENDING_START_ALARM_AT] ?: 0L
        // Expire stale pending prompts older than 2 hours
        if (System.currentTimeMillis() - at > 2 * 60 * 60_000L) {
            setPendingStartAlarm(null)
            return null
        }
        return id
    }

    suspend fun markStartAlarmAcknowledged(alarmKey: String) {
        context.planPrefsDataStore.edit { prefs ->
            val current = prefs[Keys.ACKNOWLEDGED_START_ALARM_KEYS].orEmpty().toMutableSet()
            current.add(alarmKey)
            val trimmed = if (current.size > 100) current.toList().takeLast(100).toSet() else current
            prefs[Keys.ACKNOWLEDGED_START_ALARM_KEYS] = trimmed
        }
    }

    suspend fun isStartAlarmAcknowledged(alarmKey: String): Boolean {
        val prefs = context.planPrefsDataStore.data.first()
        return alarmKey in prefs[Keys.ACKNOWLEDGED_START_ALARM_KEYS].orEmpty()
    }

    companion object {
        fun buildStartAlarmKey(block: StudyBlockEntity): String =
            "${block.id}|${block.dateIso}|${block.startMinuteOfDay}"
    }
}
