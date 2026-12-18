package com.example.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.calendar.ClockHelper
import com.example.core.calendar.JalaliDate
import com.example.core.calendar.formatDurationMinutes
import com.example.core.calendar.formatMinuteOfDay
import com.example.core.calendar.toPersianDigits
import com.example.data.local.BlockStatus
import com.example.data.local.BlockType
import com.example.data.local.ReviewScheduleEntity
import com.example.data.local.StudiedTopicLogEntity
import com.example.data.local.StudyBlockEntity
import com.example.data.local.StudyTopicEntity
import com.example.data.local.TopicPhase
import com.example.data.preferences.UserSettings
import com.example.domain.ScheduleEngine
import com.example.ui.components.JalaliDatePickerDialog
import com.example.ui.components.ReviewOffsetsDialog

private enum class TopicPhaseFilter(val label: String) {
    ALL("همه مباحث"),
    FIRST_ROUND("در حال مطالعه دور اول"),
    COMPLETED_OR_REVIEW("اتمام دور اول / مرور")
}

@Composable
fun ArchiveScreen(
    todayTopicLogs: List<StudiedTopicLogEntity>,
    allTopicLogs: List<StudiedTopicLogEntity>,
    allBlocks: List<StudyBlockEntity>,
    allTopics: List<StudyTopicEntity>,
    allReviews: List<ReviewScheduleEntity>,
    settings: UserSettings,
    initialTab: Int = 0,
    onTabReset: () -> Unit = {},
    onCompleteFirstRound: (topicId: String, customOffsets: List<Int>?) -> Unit,
    onUpdateTopicOffsets: (topicId: String, newOffsets: List<Int>) -> Unit,
    modifier: Modifier = Modifier
) {
    val todayIso = remember(settings.clockSyncMode) { ClockHelper.currentIsoDate(settings.clockSyncMode) }
    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab) }
    var isRangeMode by remember { mutableStateOf(false) }
    var singleDateIso by remember { mutableStateOf(todayIso) }
    var rangeStartIso by remember { mutableStateOf(JalaliDate.plusDaysIso(todayIso, -14)) }
    var rangeEndIso by remember { mutableStateOf(todayIso) }
    var searchQuery by remember { mutableStateOf("") }
    var topicSearchQuery by remember { mutableStateOf("") }
    var topicPhaseFilter by remember { mutableStateOf(TopicPhaseFilter.ALL) }

    var completingRoundTopic by remember { mutableStateOf<StudyTopicEntity?>(null) }
    var editingOffsetsTopic by remember { mutableStateOf<StudyTopicEntity?>(null) }
    var pickingTarget by remember { mutableStateOf<String?>(null) } // "single", "start", "end"

    val effectiveStart = if (!isRangeMode) singleDateIso else minOf(rangeStartIso, rangeEndIso)
    val effectiveEnd = if (!isRangeMode) singleDateIso else maxOf(rangeStartIso, rangeEndIso)

    val matchingBlocks = remember(allBlocks, effectiveStart, effectiveEnd, searchQuery, isRangeMode) {
        allBlocks.filter { b ->
            val inRange = if (searchQuery.isNotBlank() && isRangeMode) {
                b.dateIso in effectiveStart..effectiveEnd
            } else if (searchQuery.isNotBlank()) {
                true
            } else {
                b.dateIso in effectiveStart..effectiveEnd
            }
            val matchesQuery = searchQuery.isBlank() ||
                b.subjectName.contains(searchQuery, ignoreCase = true) ||
                b.topicTitle.contains(searchQuery, ignoreCase = true) ||
                b.notes.contains(searchQuery, ignoreCase = true)
            inRange && matchesQuery
        }
    }

    val matchingLogs = remember(allTopicLogs, effectiveStart, effectiveEnd, searchQuery, isRangeMode) {
        allTopicLogs.filter { l ->
            val inRange = if (searchQuery.isNotBlank() && !isRangeMode) true else l.dateIso in effectiveStart..effectiveEnd
            val matchesQuery = searchQuery.isBlank() ||
                l.subjectName.contains(searchQuery, ignoreCase = true) ||
                l.topicTitle.contains(searchQuery, ignoreCase = true) ||
                l.notes.contains(searchQuery, ignoreCase = true)
            inRange && matchesQuery
        }
    }

    val filteredTopics = remember(allTopics, topicSearchQuery, topicPhaseFilter) {
        allTopics.filter { t ->
            val matchesQuery = topicSearchQuery.isBlank() ||
                t.title.contains(topicSearchQuery, ignoreCase = true) ||
                t.subjectName.contains(topicSearchQuery, ignoreCase = true)
            val matchesPhase = when (topicPhaseFilter) {
                TopicPhaseFilter.ALL -> true
                TopicPhaseFilter.FIRST_ROUND -> t.phase == TopicPhase.FIRST_ROUND_IN_PROGRESS.name
                TopicPhaseFilter.COMPLETED_OR_REVIEW -> t.phase != TopicPhase.FIRST_ROUND_IN_PROGRESS.name
            }
            matchesQuery && matchesPhase
        }
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text(
                    text = "آرشیو و مباحث مطالعه‌شده",
                    style = MaterialTheme.typography.headlineMedium
                )
            }

            item {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = selectedTab == 0,
                        onClick = {
                            selectedTab = 0
                            onTabReset()
                        },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 3)
                    ) {
                        Text("امروز", maxLines = 1)
                    }
                    SegmentedButton(
                        selected = selectedTab == 1,
                        onClick = {
                            selectedTab = 1
                            onTabReset()
                        },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 3),
                        modifier = Modifier.testTag("archive_topics_tab")
                    ) {
                        Text("مباحث و دور اول", maxLines = 1)
                    }
                    SegmentedButton(
                        selected = selectedTab == 2,
                        onClick = {
                            selectedTab = 2
                            onTabReset()
                        },
                        shape = SegmentedButtonDefaults.itemShape(index = 2, count = 3)
                    ) {
                        Text("آرشیو تاریخ‌ها", maxLines = 1)
                    }
                }
            }

            when (selectedTab) {
                0 -> {
                    val groupedToday = todayTopicLogs.groupBy { it.subjectName }
                    if (groupedToday.isEmpty()) {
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
                                        Icons.Default.MenuBook,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(42.dp)
                                    )
                                    Text("امروز هنوز مبحثی تکمیل نشده است", style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        text = "به محض پایان هر باکس مطالعاتی، درس و مبحث آن به صورت خودکار اینجا ثبت می‌شود.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else {
                        item {
                            val totalStudyToday = todayTopicLogs.sumOf { it.durationMinutes }
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "امروز (${JalaliDate.fromIso(todayIso).formatMedium()})",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                    Text(
                                        text = "${todayTopicLogs.size.toPersianDigits()} جلسه • ${formatDurationMinutes(totalStudyToday)}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                        }

                        groupedToday.forEach { (subjectName, logs) ->
                            item(key = "today_subj_$subjectName") {
                                val color = Color(logs.first().subjectColorHex)
                                val topicCounts = logs.groupingBy { it.topicTitle }.eachCount()
                                Card(
                                    shape = MaterialTheme.shapes.medium,
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(10.dp)
                                                    .clip(CircleShape)
                                                    .background(color)
                                            )
                                            Text(
                                                text = "$subjectName:",
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = color
                                            )
                                        }
                                        topicCounts.forEach { (topic, count) ->
                                            val topicLogs = logs.filter { it.topicTitle == topic }
                                            val mins = topicLogs.sumOf { it.durationMinutes }
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "• $topic",
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    if (count > 1) {
                                                        Surface(
                                                            color = color.copy(alpha = 0.12f),
                                                            shape = RoundedCornerShape(6.dp)
                                                        ) {
                                                            Text(
                                                                text = "${count.toPersianDigits()} نوبت",
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = color,
                                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                            )
                                                        }
                                                    }
                                                    Text(
                                                        text = formatDurationMinutes(mins),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                1 -> {
                    item {
                        OutlinedTextField(
                            value = topicSearchQuery,
                            onValueChange = { topicSearchQuery = it },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            placeholder = { Text("جست‌وجو در مباحث و درس‌ها...") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("topics_search_input")
                        )
                    }

                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TopicPhaseFilter.entries.forEach { filter ->
                                FilterChip(
                                    selected = topicPhaseFilter == filter,
                                    onClick = { topicPhaseFilter = filter },
                                    label = { Text(filter.label) }
                                )
                            }
                        }
                    }

                    if (filteredTopics.isEmpty()) {
                        item {
                            Card(
                                shape = MaterialTheme.shapes.large,
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        Icons.Default.MenuBook,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(38.dp)
                                    )
                                    Text("هنوز مبحثی در این بخش وجود ندارد", style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        text = "با افزودن باکس مطالعه و ادامه مبحث در روزهای مختلف، زمان‌های دور اول اینجا تجمیع می‌شوند و پس از پایان دور اول می‌توانید دکمه «اتمام دور اول مطالعه» را بزنید.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else {
                        items(filteredTopics, key = { "topic_${it.id}" }) { topic ->
                            val topicLogs = remember(allTopicLogs, topic) {
                                allTopicLogs.filter { log ->
                                    log.topicId == topic.id ||
                                        (log.topicId == null && log.topicTitle == topic.title && log.subjectName == topic.subjectName)
                                }
                            }
                            val topicBlocks = remember(allBlocks, topic) {
                                allBlocks.filter { b ->
                                    b.type == BlockType.STUDY && (
                                        b.topicId == topic.id ||
                                            (b.topicId == null && b.topicTitle == topic.title && b.subjectName == topic.subjectName)
                                        )
                                }.sortedWith(compareBy({ it.dateIso }, { it.startMinuteOfDay }))
                            }
                            val linkedReview = remember(allReviews, topic.id) {
                                allReviews.firstOrNull { it.topicId == topic.id }
                            }
                            TopicLifecycleCard(
                                topic = topic,
                                topicLogs = topicLogs,
                                topicBlocks = topicBlocks,
                                linkedReview = linkedReview,
                                settings = settings,
                                onCompleteFirstRound = { completingRoundTopic = topic },
                                onEditReviewOffsets = { editingOffsetsTopic = topic }
                            )
                        }
                    }
                }

                else -> {
                    item {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            placeholder = { Text("جست‌وجو در کل تاریخچه مباحث و درس‌ها...") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("archive_search_input")
                        )
                    }

                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = !isRangeMode,
                                onClick = { isRangeMode = false },
                                label = { Text("یک تاریخ مشخص") },
                                leadingIcon = { Icon(Icons.Default.CalendarMonth, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            )
                            FilterChip(
                                selected = isRangeMode,
                                onClick = { isRangeMode = true },
                                label = { Text("بازه تاریخی") },
                                leadingIcon = { Icon(Icons.Default.DateRange, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            )
                        }
                    }

                    item {
                        if (!isRangeMode) {
                            OutlinedButton(
                                onClick = { pickingTarget = "single" },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.CalendarMonth, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("تاریخ انتخابی: ${JalaliDate.fromIso(singleDateIso).formatFull()}")
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { pickingTarget = "start" },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("از: ${JalaliDate.fromIso(rangeStartIso).formatMedium()}")
                                }
                                OutlinedButton(
                                    onClick = { pickingTarget = "end" },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("تا: ${JalaliDate.fromIso(rangeEndIso).formatMedium()}")
                                }
                            }
                        }
                    }

                    item {
                        val completedStudyMin = matchingBlocks
                            .filter { it.type == BlockType.STUDY && it.status == BlockStatus.COMPLETED }
                            .sumOf { it.durationMinutes }
                        val breakMin = matchingBlocks
                            .filter { it.type == BlockType.BREAK && it.status == BlockStatus.COMPLETED }
                            .sumOf { it.durationMinutes }
                        val completedCount = matchingBlocks.count { it.status == BlockStatus.COMPLETED }
                        val incompleteCount = matchingBlocks.count { it.status == BlockStatus.NOT_STARTED || it.status == BlockStatus.CANCELLED }

                        Card(
                            shape = MaterialTheme.shapes.medium,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = if (searchQuery.isNotBlank() && !isRangeMode) "نتایج جست‌وجو در کل آرشیو" else "خلاصه گزارش آرشیو",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("مطالعه: ${formatDurationMinutes(completedStudyMin)}", style = MaterialTheme.typography.bodySmall)
                                    Text("استراحت: ${formatDurationMinutes(breakMin)}", style = MaterialTheme.typography.bodySmall)
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("انجام‌شده: ${completedCount.toPersianDigits()}", style = MaterialTheme.typography.bodySmall, color = Color(0xFF16A34A))
                                    Text("انجام‌نشده: ${incompleteCount.toPersianDigits()}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                    Text("مباحث ثبت‌شده: ${matchingLogs.size.toPersianDigits()}", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }

                    if (matchingBlocks.isEmpty() && matchingLogs.isEmpty()) {
                        item {
                            Card(
                                shape = MaterialTheme.shapes.large,
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("داده‌ای برای این تاریخ یا جست‌وجو یافت نشد", style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    } else {
                        val groupedByDate = matchingBlocks.groupBy { it.dateIso }.toSortedMap(compareByDescending { it })
                        groupedByDate.forEach { (dateIso, dayBlocks) ->
                            item(key = "archive_hdr_$dateIso") {
                                Text(
                                    text = JalaliDate.fromIso(dateIso).formatFull(),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(top = 6.dp)
                                )
                            }
                            items(dayBlocks, key = { "arch_${it.id}" }) { block ->
                                ArchiveBlockRow(block)
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    completingRoundTopic?.let { topic ->
        ReviewOffsetsDialog(
            title = "اتمام دور اول مطالعه",
            subtitle = "مبحث «${topic.title}» (${topic.subjectName}). زمان مرورها دقیقاً از تاریخ و ساعت اکنون محاسبه می‌شود. بازه‌های دلخواه خود را تأیید یا ویرایش کنید:",
            initialOffsetsCsv = topic.reviewOffsetsCsv,
            confirmLabel = "ثبت اتمام دور اول",
            onDismiss = { completingRoundTopic = null },
            onConfirm = { offsets ->
                onCompleteFirstRound(topic.id, offsets)
                completingRoundTopic = null
            }
        )
    }

    editingOffsetsTopic?.let { topic ->
        ReviewOffsetsDialog(
            title = "تنظیم بازه‌های مرور مبحث",
            subtitle = "بازه‌های مرور برای مبحث «${topic.title}» را تغییر دهید؛ موعد مرور بعدی بر اساس تاریخ اتمام دور اول به‌روزرسانی می‌شود.",
            initialOffsetsCsv = topic.reviewOffsetsCsv,
            confirmLabel = "ذخیره بازه‌ها",
            onDismiss = { editingOffsetsTopic = null },
            onConfirm = { offsets ->
                onUpdateTopicOffsets(topic.id, offsets)
                editingOffsetsTopic = null
            }
        )
    }

    pickingTarget?.let { target ->
        val initial = when (target) {
            "start" -> rangeStartIso
            "end" -> rangeEndIso
            else -> singleDateIso
        }
        JalaliDatePickerDialog(
            initialIsoDate = initial,
            title = when (target) {
                "start" -> "شروع بازه تاریخی"
                "end" -> "پایان بازه تاریخی"
                else -> "انتخاب تاریخ در آرشیو"
            },
            onDismiss = { pickingTarget = null },
            onDateSelected = { chosen ->
                when (target) {
                    "start" -> rangeStartIso = chosen
                    "end" -> rangeEndIso = chosen
                    else -> singleDateIso = chosen
                }
                pickingTarget = null
            }
        )
    }
}

@Composable
private fun TopicLifecycleCard(
    topic: StudyTopicEntity,
    topicLogs: List<StudiedTopicLogEntity>,
    topicBlocks: List<StudyBlockEntity>,
    linkedReview: ReviewScheduleEntity?,
    settings: UserSettings,
    onCompleteFirstRound: () -> Unit,
    onEditReviewOffsets: () -> Unit
) {
    val accent = Color(topic.subjectColorHex)
    val phase = enumValues<TopicPhase>().firstOrNull { it.name == topic.phase }
        ?: TopicPhase.FIRST_ROUND_IN_PROGRESS
    val firstRoundMinutes = topicLogs.filter { !it.isReview }.sumOf { it.durationMinutes }
    val reviewMinutes = topicLogs.filter { it.isReview }.sumOf { it.durationMinutes }
    val combinedMinutes = firstRoundMinutes + reviewMinutes
    var expandedHistory by remember { mutableStateOf(false) }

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
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(accent)
                    )
                    Column {
                        Text(
                            text = topic.subjectName,
                            style = MaterialTheme.typography.labelMedium,
                            color = accent,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = topic.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                val phaseBg = when (phase) {
                    TopicPhase.FIRST_ROUND_IN_PROGRESS -> MaterialTheme.colorScheme.secondaryContainer
                    TopicPhase.FIRST_ROUND_COMPLETED -> Color(0xFF16A34A).copy(alpha = 0.14f)
                    TopicPhase.IN_REVIEW -> MaterialTheme.colorScheme.primaryContainer
                }
                val phaseFg = when (phase) {
                    TopicPhase.FIRST_ROUND_IN_PROGRESS -> MaterialTheme.colorScheme.onSecondaryContainer
                    TopicPhase.FIRST_ROUND_COMPLETED -> Color(0xFF15803D)
                    TopicPhase.IN_REVIEW -> MaterialTheme.colorScheme.primary
                }
                Surface(color = phaseBg, shape = RoundedCornerShape(8.dp)) {
                    Text(
                        text = phase.labelFa,
                        style = MaterialTheme.typography.labelSmall,
                        color = phaseFg,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            // Separate Round-1, Review, and Combined total time metrics
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TopicTimePill(
                    label = "دور اول",
                    value = formatDurationMinutes(firstRoundMinutes),
                    modifier = Modifier.weight(1f)
                )
                TopicTimePill(
                    label = "زمان مرور",
                    value = formatDurationMinutes(reviewMinutes),
                    modifier = Modifier.weight(1f)
                )
                TopicTimePill(
                    label = "مجموع کل",
                    value = formatDurationMinutes(combinedMinutes),
                    highlight = true,
                    modifier = Modifier.weight(1f)
                )
            }

            if (topic.firstRoundCompletedDateIso != null) {
                val timePart = topic.firstRoundCompletedAtMillis?.let {
                    " ساعت ${ClockHelper.formatCurrentClock(settings.clockSyncMode, it)}"
                }.orEmpty()
                Text(
                    text = "زمان اتمام دور اول: ${JalaliDate.fromIso(topic.firstRoundCompletedDateIso).formatMedium()}$timePart",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF15803D)
                )
            }

            val offsetsText = ScheduleEngine.parseOffsetsCsv(topic.reviewOffsetsCsv)
                .joinToString("، ") { it.toPersianDigits() }
            Text(
                text = if (linkedReview?.nextDueDateIso != null) {
                    "بازه‌های مرور: $offsetsText روز • موعد بعدی: ${JalaliDate.fromIso(linkedReview.nextDueDateIso).formatMedium()}"
                } else {
                    "بازه‌های مرور: $offsetsText روز"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (phase == TopicPhase.FIRST_ROUND_IN_PROGRESS) {
                    Button(
                        onClick = onCompleteFirstRound,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("complete_first_round_btn_${topic.id}"),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("اتمام دور اول مطالعه")
                    }
                } else {
                    OutlinedButton(
                        onClick = onEditReviewOffsets,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("تنظیم بازه‌های مرور")
                    }
                }

                TextButton(onClick = { expandedHistory = !expandedHistory }) {
                    Text("جلسات (${topicBlocks.size.toPersianDigits()})")
                    Spacer(Modifier.width(2.dp))
                    Icon(
                        imageVector = if (expandedHistory) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (expandedHistory) {
                HorizontalDivider()
                if (topicBlocks.isEmpty()) {
                    Text(
                        text = "هنوز جلسه‌ای برای این مبحث ثبت نشده است.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        topicBlocks.forEach { session ->
                            val tag = when {
                                session.isReviewSession -> "مرور"
                                session.isContinuation -> "ادامه دور اول"
                                else -> "دور اول"
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "• ${JalaliDate.fromIso(session.dateIso).formatShort()} (${formatMinuteOfDay(session.startMinuteOfDay)}) • $tag",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "${formatDurationMinutes(session.durationMinutes)} (${session.status.labelFa})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (session.status == BlockStatus.COMPLETED) Color(0xFF15803D) else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TopicTimePill(
    label: String,
    value: String,
    highlight: Boolean = false,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = if (highlight) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        shape = RoundedCornerShape(10.dp)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (highlight) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun ArchiveBlockRow(block: StudyBlockEntity) {
    val accent = Color(block.subjectColorHex)
    Card(
        shape = MaterialTheme.shapes.small,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(accent)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = buildString {
                        append(block.subjectName)
                        if (block.isReviewSession && block.reviewStage != null) {
                            append(" (${ScheduleEngine.stageShortLabel(block.reviewStage)})")
                        } else if (block.isContinuation) {
                            append(" (ادامه)")
                        }
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold
                )
                if (block.type == BlockType.STUDY && block.topicTitle.isNotBlank()) {
                    Text(block.topicTitle, style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    text = "${formatMinuteOfDay(block.startMinuteOfDay)} تا ${formatMinuteOfDay(block.endMinuteOfDay)} • ${formatDurationMinutes(block.durationMinutes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Surface(
                color = when (block.status) {
                    BlockStatus.COMPLETED -> Color(0xFF16A34A).copy(alpha = 0.14f)
                    BlockStatus.CANCELLED -> MaterialTheme.colorScheme.errorContainer
                    else -> MaterialTheme.colorScheme.surfaceVariant
                },
                shape = RoundedCornerShape(8.dp)
            ) {
                Text(
                    text = block.status.labelFa,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}
