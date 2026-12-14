package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.calendar.JalaliDate
import com.example.core.calendar.formatDurationMinutes
import com.example.core.calendar.toPersianDigits
import com.example.data.local.BlockStatus
import com.example.data.local.BlockType
import com.example.data.local.ReviewScheduleEntity
import com.example.data.local.ReviewStageStatus
import com.example.data.local.StudiedTopicLogEntity
import com.example.data.local.StudyBlockEntity

@Composable
fun StatsScreen(
    allBlocks: List<StudyBlockEntity>,
    allTopicLogs: List<StudiedTopicLogEntity>,
    allReviews: List<ReviewScheduleEntity>,
    modifier: Modifier = Modifier
) {
    val todayIso = remember { JalaliDate.todayIso() }
    val weekDates = remember(todayIso) { JalaliDate.weekDatesIso(todayIso) }

    val studyBlocks = remember(allBlocks) { allBlocks.filter { it.type == BlockType.STUDY } }
    val todayCompletedMin = remember(studyBlocks, todayIso) {
        studyBlocks.filter { it.dateIso == todayIso && it.status == BlockStatus.COMPLETED }
            .sumOf { it.durationMinutes }
    }
    val weekCompletedByDay = remember(studyBlocks, weekDates) {
        weekDates.map { iso ->
            studyBlocks.filter { it.dateIso == iso && it.status == BlockStatus.COMPLETED }
                .sumOf { it.durationMinutes }
        }
    }
    val weekTotalMin = weekCompletedByDay.sum()
    val activeDaysCount = remember(studyBlocks) {
        studyBlocks.filter { it.status == BlockStatus.COMPLETED }.map { it.dateIso }.distinct().size.coerceAtLeast(1)
    }
    val totalCompletedMin = remember(studyBlocks) {
        studyBlocks.filter { it.status == BlockStatus.COMPLETED }.sumOf { it.durationMinutes }
    }
    val dailyAverageMin = totalCompletedMin / activeDaysCount

    val completedBlocksCount = remember(studyBlocks) {
        studyBlocks.count { it.status == BlockStatus.COMPLETED }
    }
    val incompleteBlocksCount = remember(studyBlocks) {
        studyBlocks.count { it.status == BlockStatus.NOT_STARTED || it.status == BlockStatus.CANCELLED }
    }
    val totalActionable = completedBlocksCount + incompleteBlocksCount
    val adherencePercent = if (totalActionable == 0) 0 else (completedBlocksCount * 100) / totalActionable

    val newTopicsCount = remember(allTopicLogs) {
        allTopicLogs.count { !it.isReview }
    }
    val completedReviewsCount = remember(allReviews) {
        allReviews.sumOf { r ->
            listOf(r.stage1Status, r.stage2Status, r.stage3Status, r.stage4Status, r.stage5Status)
                .count { it == ReviewStageStatus.COMPLETED.name }
        }
    }
    val pendingReviewsCount = remember(allReviews) {
        allReviews.sumOf { r ->
            listOf(r.stage1Status, r.stage2Status, r.stage3Status, r.stage4Status, r.stage5Status)
                .count { it == ReviewStageStatus.PENDING.name }
        }
    }

    val subjectBreakdown = remember(studyBlocks) {
        studyBlocks.filter { it.status == BlockStatus.COMPLETED }
            .groupBy { it.subjectName }
            .map { (name, list) ->
                Triple(name, list.sumOf { it.durationMinutes }, list.first().subjectColorHex)
            }
            .sortedByDescending { it.second }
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
                    text = "آمار و گزارش عملکرد",
                    style = MaterialTheme.typography.headlineMedium
                )
            }

            // Key KPI Grid
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StatCard(
                            title = "مطالعه امروز",
                            value = formatDurationMinutes(todayCompletedMin),
                            accent = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        StatCard(
                            title = "مطالعه این هفته",
                            value = formatDurationMinutes(weekTotalMin),
                            accent = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StatCard(
                            title = "میانگین روزانه",
                            value = formatDurationMinutes(dailyAverageMin),
                            accent = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.weight(1f)
                        )
                        StatCard(
                            title = "پایبندی به برنامه",
                            value = "${adherencePercent.toPersianDigits()}٪",
                            accent = Color(0xFF16A34A),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StatCard(
                            title = "باکس‌های تکمیل‌شده",
                            value = completedBlocksCount.toPersianDigits(),
                            accent = Color(0xFF16A34A),
                            modifier = Modifier.weight(1f)
                        )
                        StatCard(
                            title = "باکس‌های تکمیل‌نشده",
                            value = incompleteBlocksCount.toPersianDigits(),
                            accent = MaterialTheme.colorScheme.error,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StatCard(
                            title = "مباحث جدید مطالعه‌شده",
                            value = newTopicsCount.toPersianDigits(),
                            accent = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        StatCard(
                            title = "مرور انجام‌شده / باقی‌مانده",
                            value = "${completedReviewsCount.toPersianDigits()} / ${pendingReviewsCount.toPersianDigits()}",
                            accent = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Weekly Bar Chart
            item {
                val primaryColor = MaterialTheme.colorScheme.primary
                val trackColor = MaterialTheme.colorScheme.surfaceVariant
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
                        Text(
                            text = "نمودار مطالعه روزانه در هفته (شنبه تا جمعه)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        val maxVal = (weekCompletedByDay.maxOrNull() ?: 60).coerceAtLeast(60)
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(140.dp)
                        ) {
                            val groupW = size.width / 7f
                            val barW = (groupW * 0.45f).coerceAtMost(32.dp.toPx())
                            for (i in 0 until 7) {
                                val x = i * groupW + (groupW - barW) / 2f
                                drawRoundRect(
                                    color = trackColor,
                                    topLeft = Offset(x, 6f),
                                    size = Size(barW, size.height - 12f),
                                    cornerRadius = CornerRadius(12f, 12f)
                                )
                                val h = (size.height - 12f) * (weekCompletedByDay[i].toFloat() / maxVal.toFloat())
                                if (h > 0f) {
                                    drawRoundRect(
                                        color = primaryColor,
                                        topLeft = Offset(x, size.height - 6f - h),
                                        size = Size(barW, h),
                                        cornerRadius = CornerRadius(12f, 12f)
                                    )
                                }
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth()) {
                            JalaliDate.WEEKDAY_SHORT_NAMES.forEachIndexed { idx, label ->
                                Column(
                                    modifier = Modifier.weight(1f),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(label, style = MaterialTheme.typography.labelSmall)
                                    Text(
                                        text = "${weekCompletedByDay[idx].toPersianDigits()}د",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Subject Breakdown Donut & List
            item {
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
                        Text(
                            text = "تفکیک ساعات مطالعه بر اساس درس",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )

                        if (subjectBreakdown.isEmpty()) {
                            Text(
                                text = "پس از تکمیل باکس‌های مطالعاتی، تفکیک دروس اینجا نمایش داده می‌شود.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            val totalMin = subjectBreakdown.sumOf { it.second }.coerceAtLeast(1)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                Canvas(modifier = Modifier.size(110.dp)) {
                                    var startAngle = -90f
                                    subjectBreakdown.forEach { (_, mins, hex) ->
                                        val sweep = (mins.toFloat() / totalMin.toFloat()) * 360f
                                        drawArc(
                                            color = Color(hex),
                                            startAngle = startAngle,
                                            sweepAngle = sweep,
                                            useCenter = false,
                                            style = Stroke(width = 18.dp.toPx(), cap = StrokeCap.Butt)
                                        )
                                        startAngle += sweep
                                    }
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    subjectBreakdown.forEach { (name, mins, hex) ->
                                        val pct = (mins * 100) / totalMin
                                        val color = Color(hex)
                                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(8.dp)
                                                            .clip(CircleShape)
                                                            .background(color)
                                                    )
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(name, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                                }
                                                Text(
                                                    text = "${formatDurationMinutes(mins)} (${pct.toPersianDigits()}٪)",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            LinearProgressIndicator(
                                                progress = { mins.toFloat() / totalMin.toFloat() },
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(6.dp)
                                                    .clip(RoundedCornerShape(3.dp)),
                                                color = color,
                                                trackColor = MaterialTheme.colorScheme.surfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun StatCard(
    title: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = accent
            )
        }
    }
}
