package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Coffee
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.MoveDown
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.core.calendar.ClockHelper
import com.example.core.calendar.JalaliDate
import com.example.core.calendar.formatDurationMinutes
import com.example.core.calendar.formatMinuteOfDay
import com.example.core.calendar.toPersianDigits
import com.example.data.local.BlockStatus
import com.example.data.local.BlockType
import com.example.data.local.ReviewScheduleEntity
import com.example.data.local.StudyBlockEntity
import com.example.data.local.StudyTopicEntity
import com.example.data.local.SubjectEntity
import com.example.data.preferences.UserSettings
import com.example.domain.ScheduleEngine
import com.example.timer.BackgroundReliabilityHelper
import com.example.ui.components.BlockEditorSheet
import com.example.ui.components.JalaliDatePickerDialog
import com.example.ui.components.StudyBlockCard
import com.example.ui.components.TimerHeroCard
import com.example.ui.viewmodel.ActiveTimerUiState
import kotlin.math.roundToInt

@Composable
fun HomeScreen(
    selectedDateIso: String,
    blocks: List<StudyBlockEntity>,
    subjects: List<SubjectEntity>,
    existingTopics: List<StudyTopicEntity>,
    settings: UserSettings,
    currentClockLabel: String,
    activeTimer: ActiveTimerUiState?,
    dueReviewsToday: List<ReviewScheduleEntity>,
    isDayCompleted: Boolean,
    readyNextStudyBlock: StudyBlockEntity?,
    onSelectToday: () -> Unit,
    onSelectTomorrow: () -> Unit,
    onSelectDate: (String) -> Unit,
    onAddStudyBlock: (Int, Int, SubjectEntity, String, String, String?) -> Unit,
    onAddQuickBreak: (Int) -> Unit,
    onUpdateBlock: (String, Int, Int, SubjectEntity?, String, String, String?) -> Unit,
    onReorderBlocks: (List<StudyBlockEntity>) -> Unit,
    onDeleteBlock: (String) -> Unit,
    onCreateSubject: (String, Long) -> Unit,
    onStartTimer: (String) -> Unit,
    onPauseTimer: (String) -> Unit,
    onResumeTimer: (String) -> Unit,
    onCompleteTimer: (String) -> Unit,
    onCancelTimer: (String) -> Unit,
    onMoveIncompleteToTomorrow: () -> Unit,
    onAddReviewToToday: (ReviewScheduleEntity) -> Unit,
    onReopenDay: () -> Unit,
    onClearReadyNextBlock: () -> Unit,
    onOpenSettings: () -> Unit,
    onNavigateToTodayTopics: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val todayIso = remember(settings.clockSyncMode) { ClockHelper.currentIsoDate(settings.clockSyncMode) }
    val tomorrowIso = remember(todayIso) { JalaliDate.plusDaysIso(todayIso, 1) }

    var showEditorSheet by remember { mutableStateOf(false) }
    var editingBlock by remember { mutableStateOf<StudyBlockEntity?>(null) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showMoveConfirmDialog by remember { mutableStateOf(false) }

    var reliabilityStatus by remember {
        mutableStateOf(BackgroundReliabilityHelper.checkStatus(context))
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                reliabilityStatus = BackgroundReliabilityHelper.checkStatus(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        reliabilityStatus = BackgroundReliabilityHelper.checkStatus(context)
    }

    // Mutable local drag list synced with Room emissions
    val localBlocks = remember { mutableStateListOf<StudyBlockEntity>() }
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(blocks, draggingId) {
        if (draggingId == null) {
            localBlocks.clear()
            localBlocks.addAll(blocks)
        }
    }

    val studyMinutesTotal = blocks.filter { it.type == BlockType.STUDY && it.status != BlockStatus.CANCELLED }
        .sumOf { it.durationMinutes }
    val completedStudyMinutes = blocks.filter { it.type == BlockType.STUDY && it.status == BlockStatus.COMPLETED }
        .sumOf { it.durationMinutes }
    val breakMinutesTotal = blocks.filter { it.type == BlockType.BREAK && it.status != BlockStatus.CANCELLED }
        .sumOf { it.durationMinutes }
    val incompleteCount = blocks.count { it.status == BlockStatus.NOT_STARTED || it.status == BlockStatus.CANCELLED }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Plan",
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.testTag("synced_clock_badge")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Schedule,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = "$currentClockLabel • ${settings.clockSyncMode.label}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                        Text(
                            text = JalaliDate.fromIso(selectedDateIso).formatFull(),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { showDatePicker = true },
                            modifier = Modifier.testTag("home_date_picker_button")
                        ) {
                            Icon(Icons.Default.CalendarMonth, contentDescription = "انتخاب تاریخ شمسی")
                        }
                        IconButton(
                            onClick = onOpenSettings,
                            modifier = Modifier.testTag("open_settings_button")
                        ) {
                            Icon(Icons.Default.Settings, contentDescription = "تنظیمات")
                        }
                    }
                }
            }

            // Today / Tomorrow / Selected day switcher
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = selectedDateIso == todayIso,
                        onClick = onSelectToday,
                        label = { Text("امروز") }
                    )
                    FilterChip(
                        selected = selectedDateIso == tomorrowIso,
                        onClick = onSelectTomorrow,
                        label = { Text("برنامه فردا") }
                    )
                    if (selectedDateIso != todayIso && selectedDateIso != tomorrowIso) {
                        FilterChip(
                            selected = true,
                            onClick = { showDatePicker = true },
                            label = { Text(JalaliDate.fromIso(selectedDateIso).formatShort()) }
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onNavigateToTodayTopics) {
                        Text("مباحث امروز")
                    }
                }
            }

            // Permission & background-alarm reliability banner
            if (!reliabilityStatus.isFullyReliable) {
                item {
                    val promptText = when {
                        !reliabilityStatus.hasNotificationsPermission ->
                            "برای دریافت هشدار پایان مطالعه، مجوز اعلان را فعال کنید."
                        !reliabilityStatus.hasExactAlarmPermission ->
                            "برای اجرای دقیق آلارم در حالت قفل صفحه، مجوز آلارم دقیق را تأیید کنید."
                        !reliabilityStatus.hasFullScreenIntentPermission ->
                            "برای نمایش صفحه هشدار هنگام قفل بودن گوشی، دسترسی تمام‌صفحه اعلان را فعال کنید."
                        else ->
                            "برای زنگ زدن مطمئن در پس‌زمینه و خاموش بودن صفحه، بهینه‌سازی باتری را برای Plan روی «نامحدود» بگذارید."
                    }
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer
                        ),
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    Icons.Default.NotificationsActive,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                Text(
                                    text = promptText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                            TextButton(onClick = {
                                when {
                                    !reliabilityStatus.hasNotificationsPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
                                        notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    !reliabilityStatus.hasExactAlarmPermission ->
                                        BackgroundReliabilityHelper.openExactAlarmSettings(context)
                                    !reliabilityStatus.hasFullScreenIntentPermission ->
                                        BackgroundReliabilityHelper.openFullScreenIntentSettings(context)
                                    else ->
                                        BackgroundReliabilityHelper.openBatteryOptimizationSettings(context)
                                }
                                reliabilityStatus = BackgroundReliabilityHelper.checkStatus(context)
                            }) {
                                Text("تنظیم")
                            }
                        }
                    }
                }
            }

            // Completed day banner (only shown after user taps «اتمام برنامه روز»)
            if (isDayCompleted) {
                item {
                    Card(
                        shape = MaterialTheme.shapes.medium,
                        colors = CardDefaults.cardColors(
                            containerColor = Color(0xFF16A34A).copy(alpha = 0.14f)
                        ),
                        modifier = Modifier.testTag("day_completed_banner")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    Icons.Default.DoneAll,
                                    contentDescription = null,
                                    tint = Color(0xFF15803D)
                                )
                                Column {
                                    Text(
                                        text = "برنامه این روز به پایان رسیده است",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = Color(0xFF15803D),
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "آلارم‌های باقی‌مانده این روز متوقف شده‌اند.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            TextButton(onClick = onReopenDay) {
                                Text("بازگشایی")
                            }
                        }
                    }
                }
            }

            // Highlighted Next Study Block banner when chosen via «کار بعدی»
            if (readyNextStudyBlock != null &&
                readyNextStudyBlock.dateIso == selectedDateIso &&
                activeTimer == null
            ) {
                item {
                    Card(
                        shape = MaterialTheme.shapes.medium,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer
                        ),
                        modifier = Modifier.testTag("ready_next_study_banner")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "کار بعدی آماده شروع:",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${readyNextStudyBlock.subjectName} — ${readyNextStudyBlock.topicTitle}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = "ساعت ${formatMinuteOfDay(readyNextStudyBlock.startMinuteOfDay)} تا ${formatMinuteOfDay(readyNextStudyBlock.endMinuteOfDay)} (${formatDurationMinutes(readyNextStudyBlock.durationMinutes)})",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(onClick = onClearReadyNextBlock) {
                                    Text("بستن")
                                }
                                Spacer(Modifier.width(6.dp))
                                Button(onClick = { onStartTimer(readyNextStudyBlock.id) }) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("شروع مطالعه")
                                }
                            }
                        }
                    }
                }
            }

            // Active Timer Hero Card
            if (activeTimer != null) {
                item {
                    TimerHeroCard(
                        timerState = activeTimer,
                        onPause = { onPauseTimer(activeTimer.block.id) },
                        onResume = { onResumeTimer(activeTimer.block.id) },
                        onCompleteNow = { onCompleteTimer(activeTimer.block.id) },
                        onCancel = { onCancelTimer(activeTimer.block.id) }
                    )
                }
            }

            // Daily Summary Card
            item {
                Card(
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            SummaryMetric(
                                label = "مطالعه برنامه‌ریزی‌شده",
                                value = formatDurationMinutes(studyMinutesTotal)
                            )
                            SummaryMetric(
                                label = "مطالعه تکمیل‌شده",
                                value = formatDurationMinutes(completedStudyMinutes),
                                highlight = MaterialTheme.colorScheme.primary
                            )
                            SummaryMetric(
                                label = "استراحت",
                                value = formatDurationMinutes(breakMinutesTotal)
                            )
                        }
                        if (incompleteCount > 0) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(
                                    onClick = { showMoveConfirmDialog = true },
                                    modifier = Modifier.testTag("move_incomplete_tomorrow_button")
                                ) {
                                    Icon(Icons.Default.MoveDown, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("انتقال ${incompleteCount.toPersianDigits()} فعالیت انجام‌نشده به فردا")
                                }
                            }
                        }
                    }
                }
            }

            // Quick Add Controls: + Study Block, + 15m Break, + 20m Break
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            editingBlock = null
                            showEditorSheet = true
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.testTag("add_study_block_button")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("باکس مطالعه")
                    }
                    FilledTonalButton(
                        onClick = { onAddQuickBreak(15) },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.testTag("add_break_15_button")
                    ) {
                        Icon(Icons.Default.Coffee, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("استراحت ۱۵ دقیقه")
                    }
                    FilledTonalButton(
                        onClick = { onAddQuickBreak(20) },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.testTag("add_break_20_button")
                    ) {
                        Icon(Icons.Default.Coffee, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("استراحت ۲۰ دقیقه")
                    }
                }
            }

            // Suggested Reviews strip (1-click add to today!)
            if (selectedDateIso == todayIso && dueReviewsToday.isNotEmpty()) {
                item {
                    Card(
                        shape = MaterialTheme.shapes.medium,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    Icons.Default.Replay,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "مرورهای پیشنهادی امروز (${dueReviewsToday.size.toPersianDigits()})",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                            }
                            dueReviewsToday.take(3).forEach { review ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surface
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "${review.subjectName} • ${review.topicTitle}",
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = ScheduleEngine.stageShortLabel(review.currentStage),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        FilledTonalButton(
                                            onClick = { onAddReviewToToday(review) },
                                            shape = RoundedCornerShape(10.dp)
                                        ) {
                                            Text("افزودن به امروز")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Section header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "برنامه زمانی (${localBlocks.size.toPersianDigits()} فعالیت)",
                        style = MaterialTheme.typography.titleMedium
                    )
                    if (localBlocks.size > 1) {
                        Text(
                            text = "برای جابه‌جایی دستگیره را بکشید",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (localBlocks.isEmpty()) {
                item {
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Default.Schedule,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(42.dp)
                            )
                            Text(
                                text = "هنوز باکسی برای این روز ثبت نشده",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "با دکمه «+ باکس مطالعه» اولین جلسه خود را بسازید یا استراحت آماده اضافه کنید.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                itemsIndexed(
                    items = localBlocks,
                    key = { _, item -> item.id }
                ) { index, block ->
                    val isDragging = draggingId == block.id
                    val dragHandleModifier = Modifier.pointerInput(block.id, localBlocks.size) {
                        detectVerticalDragGestures(
                            onDragStart = {
                                draggingId = block.id
                                dragOffsetY = 0f
                            },
                            onDragEnd = {
                                val snapshot = localBlocks.toList()
                                draggingId = null
                                dragOffsetY = 0f
                                onReorderBlocks(snapshot)
                            },
                            onDragCancel = {
                                draggingId = null
                                dragOffsetY = 0f
                            },
                            onVerticalDrag = { change, dragAmount ->
                                change.consume()
                                dragOffsetY += dragAmount
                                val currentIdx = localBlocks.indexOfFirst { it.id == block.id }
                                val threshold = 135f
                                if (currentIdx != -1) {
                                    if (dragOffsetY > threshold && currentIdx < localBlocks.lastIndex) {
                                        val moved = localBlocks.removeAt(currentIdx)
                                        localBlocks.add(currentIdx + 1, moved)
                                        dragOffsetY -= threshold
                                    } else if (dragOffsetY < -threshold && currentIdx > 0) {
                                        val moved = localBlocks.removeAt(currentIdx)
                                        localBlocks.add(currentIdx - 1, moved)
                                        dragOffsetY += threshold
                                    }
                                }
                            }
                        )
                    }

                    StudyBlockCard(
                        block = block,
                        isDragging = isDragging,
                        isHighlightedNext = readyNextStudyBlock?.id == block.id,
                        canStartTimer = selectedDateIso == todayIso || block.status == BlockStatus.NOT_STARTED,
                        showReorderControls = localBlocks.size > 1,
                        dragHandleModifier = dragHandleModifier,
                        onStartTimer = {
                            if (!reliabilityStatus.hasNotificationsPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            onStartTimer(block.id)
                        },
                        onEdit = {
                            editingBlock = block
                            showEditorSheet = true
                        },
                        onDelete = { onDeleteBlock(block.id) },
                        onMoveUp = if (index > 0) {
                            {
                                val copy = localBlocks.toMutableList()
                                val item = copy.removeAt(index)
                                copy.add(index - 1, item)
                                onReorderBlocks(copy)
                            }
                        } else null,
                        onMoveDown = if (index < localBlocks.lastIndex) {
                            {
                                val copy = localBlocks.toMutableList()
                                val item = copy.removeAt(index)
                                copy.add(index + 1, item)
                                onReorderBlocks(copy)
                            }
                        } else null,
                        onMarkComplete = { onCompleteTimer(block.id) },
                        modifier = Modifier
                            .zIndex(if (isDragging) 1f else 0f)
                            .offset {
                                IntOffset(0, if (isDragging) dragOffsetY.roundToInt() else 0)
                            }
                    )
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    if (showEditorSheet) {
        BlockEditorSheet(
            dateIso = selectedDateIso,
            existingBlocks = blocks,
            subjects = subjects,
            existingTopics = existingTopics,
            defaultStartMinute = settings.studyDayStartMinute,
            editingBlock = editingBlock,
            onDismiss = {
                showEditorSheet = false
                editingBlock = null
            },
            onCreateSubject = onCreateSubject,
            onSaveNew = onAddStudyBlock,
            onSaveEdit = onUpdateBlock
        )
    }

    if (showDatePicker) {
        JalaliDatePickerDialog(
            initialIsoDate = selectedDateIso,
            title = "انتخاب روز برنامه",
            onDismiss = { showDatePicker = false },
            onDateSelected = { iso ->
                onSelectDate(iso)
                showDatePicker = false
            }
        )
    }

    if (showMoveConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showMoveConfirmDialog = false },
            title = { Text("انتقال به روز بعد") },
            text = {
                Text(
                    "آیا مطمئن هستید که می‌خواهید ${incompleteCount.toPersianDigits()} فعالیت انجام‌نشده را به برنامه فردا (${JalaliDate.fromIso(JalaliDate.plusDaysIso(selectedDateIso, 1)).formatMedium()}) منتقل کنید؟"
                )
            },
            confirmButton = {
                Button(onClick = {
                    showMoveConfirmDialog = false
                    onMoveIncompleteToTomorrow()
                }) {
                    Text("تأیید و انتقال")
                }
            },
            dismissButton = {
                TextButton(onClick = { showMoveConfirmDialog = false }) {
                    Text("انصراف")
                }
            }
        )
    }
}

@Composable
private fun SummaryMetric(
    label: String,
    value: String,
    highlight: Color = MaterialTheme.colorScheme.onSurface
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = highlight
        )
    }
}
