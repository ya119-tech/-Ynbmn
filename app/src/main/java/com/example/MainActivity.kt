package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CalendarViewWeek
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.CalendarViewWeek
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.core.calendar.ClockHelper
import com.example.timer.TimerNotificationHelper
import com.example.ui.components.AlarmStartConfirmDialog
import com.example.ui.components.CompletionFeedbackDialog
import com.example.ui.screens.ArchiveScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.ReviewsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.StatsScreen
import com.example.ui.screens.WeeklyScreen
import com.example.ui.theme.PlanTheme
import com.example.ui.viewmodel.PlanViewModel

private enum class PlanTab(
    val title: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    HOME("خانه", Icons.Filled.Home, Icons.Outlined.Home, "nav_home"),
    WEEKLY("برنامه هفتگی", Icons.Filled.CalendarViewWeek, Icons.Outlined.CalendarViewWeek, "nav_weekly"),
    REVIEWS("مرورها", Icons.Filled.Replay, Icons.Outlined.Replay, "nav_reviews"),
    ARCHIVE("آرشیو", Icons.Filled.History, Icons.Outlined.History, "nav_archive"),
    STATS("آمار", Icons.Filled.BarChart, Icons.Outlined.BarChart, "nav_stats")
}

class MainActivity : ComponentActivity() {
    private var intentAlarmBlockIdState = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        intentAlarmBlockIdState.value = intent?.getStringExtra(TimerNotificationHelper.EXTRA_START_ALARM_BLOCK_ID)
        setContent {
            PlanAppRoot(
                pendingAlarmBlockIdFromIntent = intentAlarmBlockIdState.value,
                onIntentAlarmConsumed = { intentAlarmBlockIdState.value = null }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val blockId = intent.getStringExtra(TimerNotificationHelper.EXTRA_START_ALARM_BLOCK_ID)
        if (!blockId.isNullOrBlank()) {
            intentAlarmBlockIdState.value = blockId
        }
    }
}

@Composable
fun PlanAppRoot(
    pendingAlarmBlockIdFromIntent: String? = null,
    onIntentAlarmConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    val app = context.applicationContext as PlanApplication

    val viewModel: PlanViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                PlanViewModel(app.repository, app.timerController)
            }
        }
    )

    LaunchedEffect(pendingAlarmBlockIdFromIntent) {
        if (!pendingAlarmBlockIdFromIntent.isNullOrBlank()) {
            viewModel.openStartAlarmFromNotification(pendingAlarmBlockIdFromIntent)
            onIntentAlarmConsumed()
        }
    }

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val completedDayDates by viewModel.completedDayDates.collectAsStateWithLifecycle()
    val currentClockLabel by viewModel.currentClockLabel.collectAsStateWithLifecycle()
    val subjects by viewModel.subjects.collectAsStateWithLifecycle()
    val allTopics by viewModel.allTopics.collectAsStateWithLifecycle()
    val selectedHomeDate by viewModel.selectedHomeDateIso.collectAsStateWithLifecycle()
    val homeBlocks by viewModel.homeBlocks.collectAsStateWithLifecycle()
    val activeTimer by viewModel.activeTimerState.collectAsStateWithLifecycle()
    val readyNextStudyBlock by viewModel.readyNextStudyBlock.collectAsStateWithLifecycle()
    val weekAnchor by viewModel.selectedWeekAnchorIso.collectAsStateWithLifecycle()
    val selectedWeekDay by viewModel.selectedWeekDayIso.collectAsStateWithLifecycle()
    val allBlocks by viewModel.allBlocks.collectAsStateWithLifecycle()
    val allTopicLogs by viewModel.allTopicLogs.collectAsStateWithLifecycle()
    val todayTopicLogs by viewModel.todayTopicLogs.collectAsStateWithLifecycle()
    val allReviews by viewModel.allReviews.collectAsStateWithLifecycle()
    val completedEvent by viewModel.completedEvent.collectAsStateWithLifecycle()
    val pendingStartAlarmBlock by viewModel.pendingStartAlarmBlock.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        viewModel.snackbarMessages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    var currentTab by remember { mutableStateOf(PlanTab.HOME) }
    var showSettings by remember { mutableStateOf(false) }
    var archiveInitialTab by remember { mutableIntStateOf(0) }

    val todayIso = remember(settings.clockSyncMode) { ClockHelper.currentIsoDate(settings.clockSyncMode) }
    val dueReviewsToday = remember(allReviews, todayIso) {
        allReviews.filter { it.currentStage <= 5 && it.nextDueDateIso != null && it.nextDueDateIso <= todayIso }
    }

    PlanTheme(themeMode = settings.themeMode) {
        if (showSettings) {
            BackHandler { showSettings = false }
            SettingsScreen(
                settings = settings,
                currentClockLabel = currentClockLabel,
                subjects = subjects,
                onBack = { showSettings = false },
                onSetThemeMode = viewModel::setThemeMode,
                onSetDayStartMinute = viewModel::setStudyDayStartMinute,
                onSetSoundEnabled = viewModel::setSoundEnabled,
                onSetVibrationEnabled = viewModel::setVibrationEnabled,
                onSetClockSyncMode = viewModel::setClockSyncMode,
                onSetAlarmSound = viewModel::setAlarmSound,
                onUpsertSubject = viewModel::upsertSubject,
                onDeleteSubject = viewModel::deleteSubject,
                onExportBackup = viewModel::exportBackupJson,
                onImportBackup = viewModel::importBackupJson,
                onShowMessage = viewModel::showMessage
            )
        } else {
            if (currentTab != PlanTab.HOME) {
                BackHandler { currentTab = PlanTab.HOME }
            }

            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val useRail = maxWidth >= 640.dp

                Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                    bottomBar = {
                        if (!useRail) {
                            NavigationBar {
                                PlanTab.entries.forEach { tab ->
                                    val selected = currentTab == tab
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = { currentTab = tab },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = tab.title
                                            )
                                        },
                                        label = { Text(tab.title, maxLines = 1) },
                                        modifier = Modifier.testTag(tab.testTag)
                                    )
                                }
                            }
                        }
                    }
                ) { innerPadding ->
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        if (useRail) {
                            NavigationRail {
                                PlanTab.entries.forEach { tab ->
                                    val selected = currentTab == tab
                                    NavigationRailItem(
                                        selected = selected,
                                        onClick = { currentTab = tab },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = tab.title
                                            )
                                        },
                                        label = { Text(tab.title) },
                                        modifier = Modifier.testTag(tab.testTag)
                                    )
                                }
                            }
                        }

                        when (currentTab) {
                            PlanTab.HOME -> HomeScreen(
                                selectedDateIso = selectedHomeDate,
                                blocks = homeBlocks,
                                subjects = subjects,
                                existingTopics = allTopics,
                                settings = settings,
                                currentClockLabel = currentClockLabel,
                                activeTimer = activeTimer,
                                dueReviewsToday = dueReviewsToday,
                                isDayCompleted = selectedHomeDate in completedDayDates,
                                readyNextStudyBlock = readyNextStudyBlock,
                                onSelectToday = viewModel::selectTodayHome,
                                onSelectTomorrow = viewModel::selectTomorrowHome,
                                onSelectDate = viewModel::selectHomeDate,
                                onAddStudyBlock = { start, dur, subj, topic, notes, existingTopicId ->
                                    viewModel.addStudyBlock(
                                        selectedHomeDate,
                                        start,
                                        dur,
                                        subj,
                                        topic,
                                        notes,
                                        existingTopicId
                                    )
                                },
                                onAddQuickBreak = { dur ->
                                    viewModel.addQuickBreak(selectedHomeDate, dur)
                                },
                                onUpdateBlock = viewModel::updateBlock,
                                onReorderBlocks = { newOrder ->
                                    viewModel.reorderBlocks(selectedHomeDate, newOrder)
                                },
                                onDeleteBlock = viewModel::deleteBlock,
                                onCreateSubject = { name, hex ->
                                    viewModel.upsertSubject(null, name, hex)
                                },
                                onStartTimer = viewModel::startTimer,
                                onPauseTimer = viewModel::pauseTimer,
                                onResumeTimer = viewModel::resumeTimer,
                                onCompleteTimer = viewModel::completeBlockNow,
                                onCancelTimer = viewModel::cancelTimer,
                                onMoveIncompleteToTomorrow = {
                                    viewModel.moveIncompleteToTomorrow(selectedHomeDate)
                                },
                                onAddReviewToToday = viewModel::addSuggestedReviewToToday,
                                onReopenDay = { viewModel.reopenDay(selectedHomeDate) },
                                onClearReadyNextBlock = viewModel::clearReadyNextStudyBlock,
                                onOpenSettings = { showSettings = true },
                                onNavigateToTodayTopics = {
                                    archiveInitialTab = 0
                                    currentTab = PlanTab.ARCHIVE
                                },
                                modifier = Modifier.weight(1f)
                            )

                            PlanTab.WEEKLY -> WeeklyScreen(
                                weekAnchorIso = weekAnchor,
                                selectedDayIso = selectedWeekDay,
                                allBlocks = allBlocks,
                                subjects = subjects,
                                existingTopics = allTopics,
                                settings = settings,
                                onShiftWeek = viewModel::shiftWeek,
                                onSelectDay = viewModel::selectWeekDay,
                                onAddStudyBlock = viewModel::addStudyBlock,
                                onAddQuickBreak = viewModel::addQuickBreak,
                                onUpdateBlock = viewModel::updateBlock,
                                onDeleteBlock = viewModel::deleteBlock,
                                onCreateSubject = { name, hex ->
                                    viewModel.upsertSubject(null, name, hex)
                                },
                                onCopyDay = viewModel::copyDaySchedule,
                                modifier = Modifier.weight(1f)
                            )

                            PlanTab.REVIEWS -> ReviewsScreen(
                                reviews = allReviews,
                                allTopics = allTopics,
                                allTopicLogs = allTopicLogs,
                                settings = settings,
                                onAddToToday = viewModel::addSuggestedReviewToToday,
                                onMarkStage = viewModel::markReviewStage,
                                onUpdateTopic = viewModel::updateReviewTopic,
                                onUpdateReviewOffsets = viewModel::updateReviewOffsets,
                                onCompleteFirstRound = viewModel::completeFirstRoundForTopic,
                                onDeleteReview = viewModel::deleteReview,
                                modifier = Modifier.weight(1f)
                            )

                            PlanTab.ARCHIVE -> ArchiveScreen(
                                todayTopicLogs = todayTopicLogs,
                                allTopicLogs = allTopicLogs,
                                allBlocks = allBlocks,
                                allTopics = allTopics,
                                allReviews = allReviews,
                                settings = settings,
                                initialTab = archiveInitialTab,
                                onTabReset = { archiveInitialTab = 0 },
                                onCompleteFirstRound = viewModel::completeFirstRoundForTopic,
                                onUpdateTopicOffsets = viewModel::updateTopicReviewOffsets,
                                modifier = Modifier.weight(1f)
                            )

                            PlanTab.STATS -> StatsScreen(
                                allBlocks = allBlocks,
                                allTopicLogs = allTopicLogs,
                                allReviews = allReviews,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }

        // Global start-of-block wall-clock alarm dialog
        pendingStartAlarmBlock?.let { alarmBlock ->
            AlarmStartConfirmDialog(
                block = alarmBlock,
                currentClockLabel = currentClockLabel,
                onConfirmStart = { viewModel.confirmStartAlarm(alarmBlock.id) },
                onSnooze5Min = { viewModel.snoozeStartAlarm(alarmBlock.id) },
                onDismiss = { viewModel.dismissStartAlarm(alarmBlock.id) }
            )
        }

        // Global completion & sequential next-activity / finish-day dialog
        completedEvent?.let { event ->
            CompletionFeedbackDialog(
                block = event.block,
                nextBlock = event.nextBlock,
                onDismiss = viewModel::dismissCompletedPrompt,
                onSaveFeedback = viewModel::saveCompletionFeedback,
                onChooseNext = viewModel::chooseNextAfterCompletion,
                onFinishDay = viewModel::finishDayAfterCompletion
            )
        }
    }
}
