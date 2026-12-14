package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import com.example.core.calendar.JalaliDate
import com.example.core.calendar.formatDurationMinutes
import com.example.core.calendar.formatMinuteOfDay
import com.example.core.calendar.toPersianDigits
import com.example.data.local.BlockType
import com.example.data.local.StudyBlockEntity
import com.example.data.local.SubjectEntity
import com.example.domain.ScheduleEngine
import com.example.ui.theme.SubjectPalette
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BlockEditorSheet(
    dateIso: String,
    existingBlocks: List<StudyBlockEntity>,
    subjects: List<SubjectEntity>,
    defaultStartMinute: Int,
    editingBlock: StudyBlockEntity? = null,
    onDismiss: () -> Unit,
    onCreateSubject: (name: String, colorHex: Long) -> Unit,
    onSaveNew: (startMinute: Int, durationMinutes: Int, subject: SubjectEntity, topic: String, notes: String) -> Unit,
    onSaveEdit: (blockId: String, startMinute: Int, durationMinutes: Int, subject: SubjectEntity?, topic: String, notes: String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isBreakEdit = editingBlock?.type == BlockType.BREAK

    val initialDuration = editingBlock?.durationMinutes ?: 60
    val initialStart = editingBlock?.startMinuteOfDay
        ?: ScheduleEngine.findNextAvailableStart(existingBlocks, defaultStartMinute, initialDuration)

    var startMinute by remember { mutableIntStateOf(initialStart) }
    var durationMinutes by remember { mutableIntStateOf(if (isBreakEdit) initialDuration else initialDuration.coerceIn(45, 120)) }
    var selectedSubject by remember(subjects) {
        mutableStateOf(
            subjects.firstOrNull { it.id == editingBlock?.subjectId }
                ?: subjects.firstOrNull { it.name == editingBlock?.subjectName }
                ?: subjects.firstOrNull()
        )
    }
    var topicTitle by remember { mutableStateOf(editingBlock?.topicTitle ?: "") }
    var notes by remember { mutableStateOf(editingBlock?.notes ?: "") }
    var showNewSubjectRow by remember { mutableStateOf(false) }
    var newSubjectName by remember { mutableStateOf("") }
    var newSubjectColor by remember { mutableStateOf(SubjectPalette.first()) }
    var validationError by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = when {
                    editingBlock == null -> "افزودن باکس مطالعه جدید"
                    isBreakEdit -> "ویرایش زمان استراحت"
                    else -> "ویرایش باکس مطالعه"
                },
                style = MaterialTheme.typography.headlineSmall
            )
            Text(
                text = JalaliDate.fromIso(dateIso).formatFull(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary
            )

            if (!isBreakEdit) {
                // Subject Selection
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "انتخاب درس",
                            style = MaterialTheme.typography.titleMedium
                        )
                        TextButton(onClick = { showNewSubjectRow = !showNewSubjectRow }) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("درس جدید")
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        subjects.forEach { subject ->
                            val isSelected = selectedSubject?.id == subject.id
                            FilterChip(
                                selected = isSelected,
                                onClick = { selectedSubject = subject },
                                label = { Text(subject.name) },
                                leadingIcon = {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(Color(subject.colorHex))
                                    )
                                }
                            )
                        }
                    }

                    if (showNewSubjectRow) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedTextField(
                                value = newSubjectName,
                                onValueChange = { newSubjectName = it },
                                label = { Text("نام درس جدید") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                SubjectPalette.forEach { hex ->
                                    val chosen = hex == newSubjectColor
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(Color(hex))
                                            .then(
                                                if (chosen) Modifier.border(2.5.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                                else Modifier
                                            )
                                            .clickable { newSubjectColor = hex }
                                    )
                                }
                            }
                            Button(
                                onClick = {
                                    if (newSubjectName.trim().isNotEmpty()) {
                                        onCreateSubject(newSubjectName.trim(), newSubjectColor)
                                        newSubjectName = ""
                                        showNewSubjectRow = false
                                    }
                                },
                                modifier = Modifier.align(Alignment.End)
                            ) {
                                Text("ثبت درس")
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = topicTitle,
                    onValueChange = {
                        topicTitle = it
                        validationError = null
                    },
                    label = { Text("مبحث مورد مطالعه") },
                    placeholder = { Text("مثلاً: گفتار اول فصل دوم") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("block_topic_input")
                )
            }

            // Start Time Picker Row
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Schedule,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("زمان‌بندی", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        text = "${formatMinuteOfDay(startMinute)} تا ${formatMinuteOfDay(startMinute + durationMinutes)}",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("ساعت شروع:", style = MaterialTheme.typography.bodyMedium)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(onClick = {
                            startMinute = (startMinute - 15).coerceAtLeast(0)
                            validationError = null
                        }) {
                            Text("-۱۵ د")
                        }
                        Text(
                            text = formatMinuteOfDay(startMinute),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(horizontal = 6.dp)
                        )
                        OutlinedButton(onClick = {
                            startMinute = (startMinute + 15).coerceAtMost(1440 - durationMinutes)
                            validationError = null
                        }) {
                            Text("+۱۵ د")
                        }
                    }
                }

                if (!isBreakEdit) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("مدت مطالعه:", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = formatDurationMinutes(durationMinutes),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Slider(
                            value = durationMinutes.toFloat(),
                            onValueChange = { raw ->
                                val stepped = ((raw / 5f).roundToInt() * 5).coerceIn(45, 120)
                                durationMinutes = stepped
                                validationError = null
                            },
                            valueRange = 45f..120f,
                            steps = 14
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(45, 60, 75, 90, 120).forEach { preset ->
                                FilterChip(
                                    selected = durationMinutes == preset,
                                    onClick = { durationMinutes = preset },
                                    label = { Text("${preset.toPersianDigits()} دقیقه") }
                                )
                            }
                        }
                    }
                }
            }

            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text("توضیحات و یادداشت (اختیاری)") },
                maxLines = 3,
                modifier = Modifier.fillMaxWidth()
            )

            if (validationError != null) {
                Text(
                    text = validationError!!,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onDismiss) {
                    Text("انصراف")
                }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        if (!isBreakEdit && selectedSubject == null) {
                            validationError = "لطفاً ابتدا یک درس انتخاب یا اضافه کنید."
                            return@Button
                        }
                        if (!isBreakEdit && topicTitle.trim().isEmpty()) {
                            validationError = "وارد کردن عنوان مبحث الزامی است."
                            return@Button
                        }
                        val endMin = startMinute + durationMinutes
                        if (endMin > 1440) {
                            validationError = "پایان فعالیت نباید از ساعت ۲۴:۰۰ عبور کند."
                            return@Button
                        }
                        if (editingBlock == null) {
                            onSaveNew(startMinute, durationMinutes, selectedSubject!!, topicTitle.trim(), notes.trim())
                        } else {
                            onSaveEdit(editingBlock.id, startMinute, durationMinutes, selectedSubject, topicTitle.trim(), notes.trim())
                        }
                        onDismiss()
                    },
                    modifier = Modifier.testTag("save_block_button")
                ) {
                    Text(if (editingBlock == null) "افزودن به برنامه" else "ذخیره تغییرات")
                }
            }
        }
    }
}
