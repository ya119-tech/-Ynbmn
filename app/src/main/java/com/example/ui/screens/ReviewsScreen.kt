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
import androidx.compose.material.icons.filled.AddTask
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.example.core.calendar.JalaliDate
import com.example.core.calendar.toPersianDigits
import com.example.data.local.ReviewScheduleEntity
import com.example.data.local.ReviewStageStatus
import com.example.domain.ScheduleEngine

private enum class ReviewFilter(val label: String) {
    ALL("همه"),
    DUE_AND_OVERDUE("موعد مرور و عقب‌افتاده"),
    UPCOMING("پیش‌رو"),
    COMPLETED("تکمیل‌شده")
}

@Composable
fun ReviewsScreen(
    reviews: List<ReviewScheduleEntity>,
    onAddToToday: (ReviewScheduleEntity) -> Unit,
    onMarkStage: (reviewId: String, stage: Int, completed: Boolean) -> Unit,
    onUpdateTopic: (reviewId: String, subjectName: String, topicTitle: String) -> Unit,
    onDeleteReview: (reviewId: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val todayIso = remember { JalaliDate.todayIso() }
    var searchQuery by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf(ReviewFilter.ALL) }
    var historyDialogReview by remember { mutableStateOf<ReviewScheduleEntity?>(null) }
    var editingReview by remember { mutableStateOf<ReviewScheduleEntity?>(null) }

    val overdueCount = reviews.count { it.currentStage <= 5 && it.nextDueDateIso != null && it.nextDueDateIso < todayIso }
    val dueTodayCount = reviews.count { it.currentStage <= 5 && it.nextDueDateIso == todayIso }
    val remainingReviewsCount = reviews.sumOf { r ->
        listOf(r.stage1Status, r.stage2Status, r.stage3Status, r.stage4Status, r.stage5Status)
            .count { it == ReviewStageStatus.PENDING.name }
    }

    val filtered = remember(reviews, searchQuery, activeFilter, todayIso) {
        reviews.filter { r ->
            val matchesQuery = searchQuery.isBlank() ||
                r.topicTitle.contains(searchQuery, ignoreCase = true) ||
                r.subjectName.contains(searchQuery, ignoreCase = true)
            val matchesFilter = when (activeFilter) {
                ReviewFilter.ALL -> true
                ReviewFilter.DUE_AND_OVERDUE -> r.currentStage <= 5 && r.nextDueDateIso != null && r.nextDueDateIso <= todayIso
                ReviewFilter.UPCOMING -> r.currentStage <= 5 && r.nextDueDateIso != null && r.nextDueDateIso > todayIso
                ReviewFilter.COMPLETED -> r.currentStage > 5
            }
            matchesQuery && matchesFilter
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
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "مرورهای هوشمند",
                        style = MaterialTheme.typography.headlineMedium
                    )
                    Text(
                        text = "زمان‌بندی ۱، ۳، ۷، ۴۰ و ۹۰ روز پس از اولین مطالعه",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Summary strip
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ReviewSummaryChip(
                        label = "موعد امروز",
                        count = dueTodayCount,
                        container = MaterialTheme.colorScheme.primaryContainer,
                        content = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.weight(1f)
                    )
                    ReviewSummaryChip(
                        label = "عقب‌افتاده",
                        count = overdueCount,
                        container = MaterialTheme.colorScheme.errorContainer,
                        content = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f)
                    )
                    ReviewSummaryChip(
                        label = "کل باقی‌مانده",
                        count = remainingReviewsCount,
                        container = MaterialTheme.colorScheme.secondaryContainer,
                        content = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    placeholder = { Text("جست‌وجو در مباحث یا نام درس...") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reviews_search_input")
                )
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ReviewFilter.entries.forEach { filter ->
                        FilterChip(
                            selected = activeFilter == filter,
                            onClick = { activeFilter = filter },
                            label = { Text(filter.label) }
                        )
                    }
                }
            }

            if (filtered.isEmpty()) {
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
                                Icons.Default.Replay,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(42.dp)
                            )
                            Text("موردی برای نمایش وجود ندارد", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "پس از تکمیل اولین باکس مطالعاتی هر مبحث، برنامه مرورهای ۱، ۳، ۷، ۴۰ و ۹۰ روزه به صورت خودکار اینجا ایجاد می‌شود.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(filtered, key = { it.id }) { review ->
                    ReviewScheduleCard(
                        review = review,
                        todayIso = todayIso,
                        onAddToToday = { onAddToToday(review) },
                        onMarkDone = {
                            if (review.currentStage <= 5) {
                                onMarkStage(review.id, review.currentStage, true)
                            }
                        },
                        onMarkMissed = {
                            if (review.currentStage <= 5) {
                                onMarkStage(review.id, review.currentStage, false)
                            }
                        },
                        onShowHistory = { historyDialogReview = review },
                        onEdit = { editingReview = review },
                        onDelete = { onDeleteReview(review.id) }
                    )
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    historyDialogReview?.let { rev ->
        val offsets = ScheduleEngine.REVIEW_STAGE_OFFSETS
        val statuses = listOf(rev.stage1Status, rev.stage2Status, rev.stage3Status, rev.stage4Status, rev.stage5Status)
        val dates = listOf(rev.stage1DateIso, rev.stage2DateIso, rev.stage3DateIso, rev.stage4DateIso, rev.stage5DateIso)
        AlertDialog(
            onDismissRequest = { historyDialogReview = null },
            title = { Text("تاریخچه مرور: ${rev.topicTitle}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "اولین مطالعه: ${JalaliDate.fromIso(rev.firstStudyDateIso).formatMedium()}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold
                    )
                    for (i in 0..4) {
                        val stage = i + 1
                        val expectedIso = ScheduleEngine.stageDueDateIso(rev.firstStudyDateIso, stage)
                        val st = enumValues<ReviewStageStatus>().firstOrNull { it.name == statuses[i] } ?: ReviewStageStatus.PENDING
                        val doneDate = dates[i]?.let { JalaliDate.fromIso(it).formatMedium() }
                        Text(
                            text = "• ${ScheduleEngine.stageShortLabel(stage)} (${offsets[i].toPersianDigits()} روز بعد - ${JalaliDate.fromIso(expectedIso).formatShort()}): ${st.labelFa}${if (doneDate != null) " در $doneDate" else ""}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (rev.historyLog.isNotBlank()) {
                        Text(
                            text = rev.historyLog,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { historyDialogReview = null }) {
                    Text("بستن")
                }
            }
        )
    }

    editingReview?.let { rev ->
        var subj by remember { mutableStateOf(rev.subjectName) }
        var topic by remember { mutableStateOf(rev.topicTitle) }
        AlertDialog(
            onDismissRequest = { editingReview = null },
            title = { Text("ویرایش مبحث مرور") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = subj,
                        onValueChange = { subj = it },
                        label = { Text("نام درس") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = topic,
                        onValueChange = { topic = it },
                        label = { Text("عنوان مبحث") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    onUpdateTopic(rev.id, subj, topic)
                    editingReview = null
                }) {
                    Text("ذخیره")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingReview = null }) {
                    Text("انصراف")
                }
            }
        )
    }
}

@Composable
private fun ReviewSummaryChip(
    label: String,
    count: Int,
    container: Color,
    content: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = container,
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = count.toPersianDigits(),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = content
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = content
            )
        }
    }
}

@Composable
private fun ReviewScheduleCard(
    review: ReviewScheduleEntity,
    todayIso: String,
    onAddToToday: () -> Unit,
    onMarkDone: () -> Unit,
    onMarkMissed: () -> Unit,
    onShowHistory: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val accent = Color(review.subjectColorHex)
    val dueIso = review.nextDueDateIso
    val isOverdue = dueIso != null && dueIso < todayIso
    val isDueToday = dueIso == todayIso
    val statuses = listOf(
        review.stage1Status,
        review.stage2Status,
        review.stage3Status,
        review.stage4Status,
        review.stage5Status
    )
    val offsets = ScheduleEngine.REVIEW_STAGE_OFFSETS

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
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(accent)
                    )
                    Column {
                        Text(
                            text = review.subjectName,
                            style = MaterialTheme.typography.labelMedium,
                            color = accent,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = review.topicTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                Row {
                    IconButton(onClick = onShowHistory, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Default.History, contentDescription = "تاریخچه", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onEdit, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Default.Edit, contentDescription = "ویرایش", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Default.Delete, contentDescription = "حذف", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                    }
                }
            }

            // Due status & first study date
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "اولین مطالعه: ${JalaliDate.fromIso(review.firstStudyDateIso).formatMedium()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (dueIso != null) {
                    val badgeColor = when {
                        isOverdue -> MaterialTheme.colorScheme.error
                        isDueToday -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    val statusText = when {
                        isOverdue -> "عقب‌افتاده (${JalaliDate.fromIso(dueIso).formatShort()})"
                        isDueToday -> "موعد امروز (${ScheduleEngine.stageShortLabel(review.currentStage)})"
                        else -> "${ScheduleEngine.stageShortLabel(review.currentStage)}: ${JalaliDate.fromIso(dueIso).formatShort()}"
                    }
                    Surface(
                        color = badgeColor.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelSmall,
                            color = badgeColor,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                } else {
                    Surface(
                        color = Color(0xFF16A34A).copy(alpha = 0.14f),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = "تمام ۵ مرور تکمیل شد",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF16A34A),
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            // 5-stage visual progress pills (1, 3, 7, 40, 90)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for (i in 0..4) {
                    val st = statuses[i]
                    val bg = when (st) {
                        ReviewStageStatus.COMPLETED.name -> Color(0xFF16A34A).copy(alpha = 0.18f)
                        ReviewStageStatus.MISSED.name -> MaterialTheme.colorScheme.errorContainer
                        else -> if (i + 1 == review.currentStage) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
                    }
                    val fg = when (st) {
                        ReviewStageStatus.COMPLETED.name -> Color(0xFF15803D)
                        ReviewStageStatus.MISSED.name -> MaterialTheme.colorScheme.error
                        else -> if (i + 1 == review.currentStage) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Surface(
                        modifier = Modifier.weight(1f),
                        color = bg,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = "${offsets[i].toPersianDigits()} روز",
                            style = MaterialTheme.typography.labelSmall,
                            color = fg,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(vertical = 5.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                }
            }

            // Action buttons when stage <= 5
            if (review.currentStage <= 5) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = onAddToToday,
                        modifier = Modifier.weight(1.3f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.AddTask, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("افزودن به امروز")
                    }
                    Button(
                        onClick = onMarkDone,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("انجام شد")
                    }
                    OutlinedButton(
                        onClick = onMarkMissed,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "انجام نشد", modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}
