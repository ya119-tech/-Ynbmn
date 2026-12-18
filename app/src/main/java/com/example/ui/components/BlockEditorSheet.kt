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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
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
import com.example.data.local.StudyTopicEntity
import com.example.data.local.SubjectEntity
import com.example.data.local.TopicPhase
import com.example.domain.ScheduleEngine
import com.example.domain.StudyRepository
import com.example.ui.theme.SubjectPalette
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BlockEditorSheet(
    dateIso: String,
    existingBlocks: List<StudyBlockEntity>,
    subjects: List<SubjectEntity>,
    existingTopics: List<StudyTopicEntity> = emptyList(),
    defaultStartMinute: Int,
    editingBlock: StudyBlockEntity? = null,
    onDismiss: () -> Unit,
    onCreateSubject: (name: String, colorHex: Long) -> Unit,
    onSaveNew: (startMinute: Int, durationMinutes: Int, subject: SubjectEntity, topic: String, notes: String, existingTopicId: String?) -> Unit,
    onSaveEdit: (blockId: String, startMinute: Int, durationMinutes: Int, subject: SubjectEntity?, topic: String, notes: String, existingTopicId: String?) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isBreakEdit = editingBlock?.type == BlockType.BREAK

    val initialDuration = editingBlock?.durationMinutes ?: 60
    val initialStart = editingBlock?.startMinuteOfDay
        ?: ScheduleEngine.findNextAvailableStart(existingBlocks, defaultStartMinute, initialDuration)

    var startMinute by remember { mutableIntStateOf(initialStart) }
    var durationMinutes by remember {
        mutableIntStateOf(
            if (isBreakEdit) initialDuration
            else initialDuration.coerceIn(StudyRepository.MIN_STUDY_MINUTES, StudyRepository.MAX_STUDY_MINUTES)
        )
    }
    var selectedSubject by remember(subjects) {
        mutableStateOf(
            subjects.firstOrNull { it.id == editingBlock?.subjectId }
                ?: subjects.firstOrNull { it.name == editingBlock?.subjectName }
                ?: subjects.firstOrNull()
        )
    }

    var isContinuationMode by remember {
        mutableStateOf(editingBlock?.isContinuation == true || (editingBlock?.topicId != null && existingTopics.any { it.id == editingBlock.topicId }))
    }
    var selectedTopicId by remember { mutableStateOf(editingBlock?.topicId) }
    var topicSearchQuery by remember { mutableStateOf("") }

    var topicTitle by remember { mutableStateOf(editingBlock?.topicTitle ?: "") }
    var notes by remember { mutableStateOf(editingBlock?.notes ?: "") }
    var showNewSubjectRow by remember { mutableStateOf(false) }
    var newSubjectName by remember { mutableStateOf("") }
    var newSubjectColor by remember { mutableStateOf(SubjectPalette.first()) }
    var validationError by remember { mutableStateOf<String?>(null) }

    val maxDurationAtStart = (1440 - startMinute).coerceIn(1, StudyRepository.MAX_STUDY_MINUTES)

    val filteredExistingTopics = remember(existingTopics, topicSearchQuery, selectedSubject) {
        existingTopics.filter { t ->
            topicSearchQuery.isBlank() ||
                t.title.contains(topicSearchQuery, ignoreCase = true) ||
                t.subjectName.contains(topicSearchQuery, ignoreCase = true)
        }
    }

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
                // Mode switch: New Topic vs Continue Previous Topic
                if (existingTopics.isNotEmpty()) {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = !isContinuationMode,
                            onClick = {
                                isContinuationMode = false
                                selectedTopicId = null
                                validationError = null
                            },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                            modifier = Modifier.testTag("new_topic_mode_button")
                        ) {
                            Text("مبحث جدید")
                        }
                        SegmentedButton(
                            selected = isContinuationMode,
                            onClick = {
                                isContinuationMode = true
                                validationError = null
                            },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                            modifier = Modifier.testTag("continue_previous_topic_chip")
                        ) {
                            Text("ادامه مبحث قبلی")
                        }
                    }
                }

                if (isContinuationMode && existingTopics.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Default.Link,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "انتخاب از مباحث ذخیره‌شده قبلی",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        OutlinedTextField(
                            value = topicSearchQuery,
                            onValueChange = { topicSearchQuery = it },
                            placeholder = { Text("جست‌وجو در مباحث قبلی...") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 190.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            filteredExistingTopics.forEach { topic ->
                                val isChosen = selectedTopicId == topic.id
                                val topicPhase = enumValues<TopicPhase>()
                                    .firstOrNull { it.name == topic.phase } ?: TopicPhase.FIRST_ROUND_IN_PROGRESS
                                val accent = Color(topic.subjectColorHex)
                                Surface(
                                    onClick = {
                                        selectedTopicId = topic.id
                                        topicTitle = topic.title
                                        selectedSubject = subjects.firstOrNull { it.id == topic.subjectId }
                                            ?: subjects.firstOrNull { it.name == topic.subjectName }
                                            ?: selectedSubject
                                        validationError = null
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (isChosen) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surface
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                        .then(
                                            if (isChosen) Modifier.border(
                                                1.5.dp,
                                                MaterialTheme.colorScheme.primary,
                                                RoundedCornerShape(12.dp)
                                            ) else Modifier
                                        )
                                        .testTag("existing_topic_option_${topic.id}")
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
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
                                                    text = topic.title,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                                Text(
                                                    text = "${topic.subjectName} • ${topicPhase.labelFa}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        if (isChosen) {
                                            Text(
                                                text = "انتخاب شده",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (selectedTopicId != null) {
                            Text(
                                text = "این جلسه به ادامه مبحث «$topicTitle» متصل می‌شود و زمان آن با جلسات قبل جمع می‌گردد.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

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
                                onClick = {
                                    selectedSubject = subject
                                    if (isContinuationMode && selectedTopicId != null) {
                                        val linked = existingTopics.firstOrNull { it.id == selectedTopicId }
                                        if (linked != null && linked.subjectId != subject.id) {
                                            selectedTopicId = null
                                        }
                                    }
                                },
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
                                            .size(32.dp)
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

                if (!isContinuationMode || selectedTopicId == null) {
                    OutlinedTextField(
                        value = topicTitle,
                        onValueChange = {
                            topicTitle = it
                            selectedTopicId = null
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
            }

            // Start Time & Precision Duration Picker Row
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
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
                            startMinute = (startMinute + 15).coerceAtMost((1440 - durationMinutes).coerceAtLeast(0))
                            validationError = null
                        }) {
                            Text("+۱۵ د")
                        }
                    }
                }

                if (!isBreakEdit) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("مدت مطالعه:", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = formatDurationMinutes(durationMinutes),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.testTag("duration_display_text")
                            )
                        }

                        // Independent 15-minute AND 1-minute controls
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = {
                                    durationMinutes = (durationMinutes - 15).coerceAtLeast(StudyRepository.MIN_STUDY_MINUTES)
                                    validationError = null
                                },
                                modifier = Modifier
                                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                    .testTag("duration_minus_15_button")
                            ) {
                                Text("-۱۵")
                            }

                            FilledTonalIconButton(
                                onClick = {
                                    durationMinutes = (durationMinutes - 1).coerceAtLeast(StudyRepository.MIN_STUDY_MINUTES)
                                    validationError = null
                                },
                                modifier = Modifier.testTag("duration_minus_1_button")
                            ) {
                                Icon(Icons.Default.Remove, contentDescription = "کاهش ۱ دقیقه")
                            }

                            Text(
                                text = "${durationMinutes.toPersianDigits()} دقیقه",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp)
                            )

                            FilledTonalIconButton(
                                onClick = {
                                    durationMinutes = (durationMinutes + 1).coerceAtMost(maxDurationAtStart)
                                    validationError = null
                                },
                                modifier = Modifier.testTag("duration_plus_1_button")
                            ) {
                                Icon(Icons.Default.Add, contentDescription = "افزایش ۱ دقیقه")
                            }

                            OutlinedButton(
                                onClick = {
                                    durationMinutes = (durationMinutes + 15).coerceAtMost(maxDurationAtStart)
                                    validationError = null
                                },
                                modifier = Modifier
                                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                    .testTag("duration_plus_15_button")
                            ) {
                                Text("+۱۵")
                            }
                        }

                        Slider(
                            value = durationMinutes.coerceIn(15, 180).toFloat(),
                            onValueChange = { raw ->
                                val stepped = ((raw / 5f).roundToInt() * 5).coerceIn(15, maxDurationAtStart.coerceAtMost(180))
                                durationMinutes = stepped
                                validationError = null
                            },
                            valueRange = 15f..180f,
                            steps = 32
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(30, 45, 60, 75, 90, 120).forEach { preset ->
                                FilterChip(
                                    selected = durationMinutes == preset,
                                    onClick = {
                                        durationMinutes = preset.coerceAtMost(maxDurationAtStart)
                                        validationError = null
                                    },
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
                        if (!isBreakEdit && isContinuationMode && selectedTopicId == null && topicTitle.trim().isEmpty()) {
                            validationError = "لطفاً یکی از مباحث قبلی را انتخاب کنید."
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
                        val effectiveTopicId = if (isContinuationMode) selectedTopicId else null
                        if (editingBlock == null) {
                            onSaveNew(
                                startMinute,
                                durationMinutes,
                                selectedSubject!!,
                                topicTitle.trim(),
                                notes.trim(),
                                effectiveTopicId
                            )
                        } else {
                            onSaveEdit(
                                editingBlock.id,
                                startMinute,
                                durationMinutes,
                                selectedSubject,
                                topicTitle.trim(),
                                notes.trim(),
                                effectiveTopicId
                            )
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
