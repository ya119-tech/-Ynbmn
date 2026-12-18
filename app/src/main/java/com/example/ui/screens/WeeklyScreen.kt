package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Coffee
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.core.calendar.JalaliDate
import com.example.core.calendar.formatDurationMinutes
import com.example.core.calendar.toPersianDigits
import com.example.data.local.BlockStatus
import com.example.data.local.BlockType
import com.example.data.local.StudyBlockEntity
import com.example.data.local.StudyTopicEntity
import com.example.data.local.SubjectEntity
import com.example.data.preferences.UserSettings
import com.example.ui.components.BlockEditorSheet
import com.example.ui.components.JalaliDatePickerDialog
import com.example.ui.components.StudyBlockCard

@Composable
fun WeeklyScreen(
    weekAnchorIso: String,
    selectedDayIso: String,
    allBlocks: List<StudyBlockEntity>,
    subjects: List<SubjectEntity>,
    existingTopics: List<StudyTopicEntity>,
    settings: UserSettings,
    onShiftWeek: (Int) -> Unit,
    onSelectDay: (String) -> Unit,
    onAddStudyBlock: (String, Int, Int, SubjectEntity, String, String, String?) -> Unit,
    onAddQuickBreak: (String, Int) -> Unit,
    onUpdateBlock: (String, Int, Int, SubjectEntity?, String, String, String?) -> Unit,
    onDeleteBlock: (String) -> Unit,
    onCreateSubject: (String, Long) -> Unit,
    onCopyDay: (sourceIso: String, targetIso: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val weekDates = remember(weekAnchorIso) { JalaliDate.weekDatesIso(weekAnchorIso) }
    val todayIso = remember { JalaliDate.todayIso() }
    val weekBlocksByDay = remember(allBlocks, weekDates) {
        val set = weekDates.toSet()
        allBlocks.filter { it.dateIso in set }.groupBy { it.dateIso }
    }
    val selectedDayBlocks = weekBlocksByDay[selectedDayIso].orEmpty()

    var showEditor by remember { mutableStateOf(false) }
    var editingBlock by remember { mutableStateOf<StudyBlockEntity?>(null) }
    var showCopyPicker by remember { mutableStateOf(false) }

    val dailyPlannedMinutes = weekDates.map { iso ->
        weekBlocksByDay[iso].orEmpty()
            .filter { it.type == BlockType.STUDY && it.status != BlockStatus.CANCELLED }
            .sumOf { it.durationMinutes }
    }
    val dailyCompletedMinutes = weekDates.map { iso ->
        weekBlocksByDay[iso].orEmpty()
            .filter { it.type == BlockType.STUDY && it.status == BlockStatus.COMPLETED }
            .sumOf { it.durationMinutes }
    }
    val totalWeekPlanned = dailyPlannedMinutes.sum()
    val totalWeekCompleted = dailyCompletedMinutes.sum()

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "برنامه هفتگی",
                            style = MaterialTheme.typography.headlineMedium
                        )
                        Text(
                            text = "${JalaliDate.fromIso(weekDates.first()).formatShort()} تا ${JalaliDate.fromIso(weekDates.last()).formatMedium()}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row {
                        IconButton(onClick = { onShiftWeek(-1) }) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "هفته قبل")
                        }
                        IconButton(onClick = { onShiftWeek(1) }) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "هفته بعد")
                        }
                    }
                }
            }

            // Weekly Summary + Bar Chart Comparison
            item {
                val primaryColor = MaterialTheme.colorScheme.primary
                val secondaryColor = MaterialTheme.colorScheme.primaryContainer
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text("مجموع برنامه هفته", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(formatDurationMinutes(totalWeekPlanned), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("مطالعه انجام‌شده", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    formatDurationMinutes(totalWeekCompleted),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = primaryColor
                                )
                            }
                        }

                        // 7-day comparison bar chart (شنبه تا جمعه)
                        val maxMin = (dailyPlannedMinutes.maxOrNull() ?: 60).coerceAtLeast(60)
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(100.dp)
                        ) {
                            val barGroupWidth = size.width / 7f
                            val barWidth = (barGroupWidth * 0.48f).coerceAtMost(32.dp.toPx())
                            for (i in 0 until 7) {
                                val x = i * barGroupWidth + (barGroupWidth - barWidth) / 2f
                                val plannedRatio = dailyPlannedMinutes[i].toFloat() / maxMin.toFloat()
                                val completedRatio = dailyCompletedMinutes[i].toFloat() / maxMin.toFloat()

                                val plannedH = (size.height - 8f) * plannedRatio
                                val completedH = (size.height - 8f) * completedRatio

                                // Background track
                                drawRoundRect(
                                    color = secondaryColor.copy(alpha = 0.35f),
                                    topLeft = Offset(x, 4f),
                                    size = Size(barWidth, size.height - 8f),
                                    cornerRadius = CornerRadius(10f, 10f)
                                )
                                if (plannedH > 0f) {
                                    drawRoundRect(
                                        color = primaryColor.copy(alpha = 0.35f),
                                        topLeft = Offset(x, size.height - 4f - plannedH),
                                        size = Size(barWidth, plannedH),
                                        cornerRadius = CornerRadius(10f, 10f)
                                    )
                                }
                                if (completedH > 0f) {
                                    drawRoundRect(
                                        color = primaryColor,
                                        topLeft = Offset(x, size.height - 4f - completedH),
                                        size = Size(barWidth, completedH),
                                        cornerRadius = CornerRadius(10f, 10f)
                                    )
                                }
                            }
                        }

                        // 7-Day Selector Strip (شنبه تا جمعه)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            weekDates.forEachIndexed { idx, iso ->
                                val jDate = JalaliDate.fromIso(iso)
                                val isSelected = iso == selectedDayIso
                                val isToday = iso == todayIso
                                val mins = dailyPlannedMinutes[idx]
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            when {
                                                isSelected -> MaterialTheme.colorScheme.primary
                                                isToday -> MaterialTheme.colorScheme.primaryContainer
                                                else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                                            }
                                        )
                                        .then(
                                            if (isToday && !isSelected) {
                                                Modifier.border(1.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp))
                                            } else Modifier
                                        )
                                        .clickable { onSelectDay(iso) }
                                        .padding(vertical = 8.dp, horizontal = 2.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = jDate.weekdayShortName(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = jDate.day.toPersianDigits(),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = if (mins > 0) "${(mins / 60.0).let { if (it >= 1.0) "%.1fس".format(it) else "${mins}د" }.toPersianDigits()}" else "-",
                                        style = MaterialTheme.typography.labelSmall,
                                        textAlign = TextAlign.Center,
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.9f) else MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Selected Day Controls
            item {
                val selJalali = JalaliDate.fromIso(selectedDayIso)
                val dayStudySum = selectedDayBlocks
                    .filter { it.type == BlockType.STUDY && it.status != BlockStatus.CANCELLED }
                    .sumOf { it.durationMinutes }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = selJalali.formatFull(),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "مجموع مطالعه: ${formatDurationMinutes(dayStudySum)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (selectedDayBlocks.isNotEmpty()) {
                            FilledTonalButton(
                                onClick = { showCopyPicker = true },
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("کپی به روز دیگر")
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                editingBlock = null
                                showEditor = true
                            },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("افزودن باکس")
                        }
                        FilledTonalButton(
                            onClick = { onAddQuickBreak(selectedDayIso, 15) },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.Coffee, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("استراحت ۱۵د")
                        }
                        FilledTonalButton(
                            onClick = { onAddQuickBreak(selectedDayIso, 20) },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("۲۰د")
                        }
                    }
                }
            }

            if (selectedDayBlocks.isEmpty()) {
                item {
                    Card(
                        shape = MaterialTheme.shapes.medium,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Text(
                            text = "برای این روز هنوز برنامه‌ای تنظیم نشده است.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(20.dp)
                        )
                    }
                }
            } else {
                items(selectedDayBlocks, key = { it.id }) { block ->
                    StudyBlockCard(
                        block = block,
                        canStartTimer = false,
                        onEdit = {
                            editingBlock = block
                            showEditor = true
                        },
                        onDelete = { onDeleteBlock(block.id) }
                    )
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    if (showEditor) {
        BlockEditorSheet(
            dateIso = selectedDayIso,
            existingBlocks = selectedDayBlocks,
            subjects = subjects,
            existingTopics = existingTopics,
            defaultStartMinute = settings.studyDayStartMinute,
            editingBlock = editingBlock,
            onDismiss = {
                showEditor = false
                editingBlock = null
            },
            onCreateSubject = onCreateSubject,
            onSaveNew = { start, dur, subj, topic, notes, topicId ->
                onAddStudyBlock(selectedDayIso, start, dur, subj, topic, notes, topicId)
            },
            onSaveEdit = onUpdateBlock
        )
    }

    if (showCopyPicker) {
        JalaliDatePickerDialog(
            initialIsoDate = JalaliDate.plusDaysIso(selectedDayIso, 1),
            title = "کپی برنامه به تاریخ دیگر",
            onDismiss = { showCopyPicker = false },
            onDateSelected = { targetIso ->
                showCopyPicker = false
                onCopyDay(selectedDayIso, targetIso)
            }
        )
    }
}
