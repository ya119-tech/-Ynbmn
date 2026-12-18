package com.example

import android.app.Application
import com.example.data.local.PlanDatabase
import com.example.data.preferences.SettingsDataStore
import com.example.domain.StudyRepository
import com.example.timer.TimerController
import com.example.timer.TimerNotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class PlanApplication : Application() {
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: PlanDatabase by lazy { PlanDatabase.getInstance(this) }
    val settingsStore: SettingsDataStore by lazy { SettingsDataStore(this) }
    val repository: StudyRepository by lazy { StudyRepository(database, settingsStore) }
    val timerController: TimerController by lazy {
        TimerController(this, database, settingsStore, repository)
    }

    override fun onCreate() {
        super.onCreate()
        TimerNotificationHelper.ensureChannels(this)
        applicationScope.launch {
            repository.ensureDefaultSubjects()
            repository.ensureLegacyTopicsBackfilled()
            timerController.restoreAfterBootOrLaunch()
        }
    }
}
