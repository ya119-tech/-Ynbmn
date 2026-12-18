package com.example.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.core.calendar.formatDurationMinutes
import com.example.core.calendar.formatMinuteOfDay
import com.example.core.calendar.toPersianDigits
import com.example.data.local.BlockType
import com.example.data.local.StudyBlockEntity
import kotlin.math.roundToInt

@Composable
fun CompletionFeedbackDialog(
    block: StudyBlockEntity,
    nextBlock: StudyBlockEntity? = null,
    onDismiss: () -> Unit,
    onSaveFeedback: (blockId: String, quality: Int?, progress: Int?, notes: String) -> Unit,
    onChooseNext: (completedBlockId: String, quality: Int?, progress: Int?, notes: String, nextBlockId: String) -> Unit,
    onFinishDay: (completedBlockId: String, dateIso: String, quality: Int?, progress: Int?, notes: String) -> Unit
) {
    var quality by remember { mutableIntStateOf(block.qualityRating ?: 4) }
    var progress by remember { mutableIntStateOf(block.completionProgressPercent ?: 100) }
    var notes by remember { mutableStateOf(block.notes) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(32.dp)
                    )
                    Column {
                        Text(
                            text = if (block.type == BlockType.BREAK) "زمان استراحت به پایان رسید" else "زمان مطالعه به پایان رسید",
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.testTag("completion_dialog_title")
                        )
                        Text(
                            text = if (block.type == BlockType.BREAK) block.subjectName else "${block.subjectName} • ${block.topicTitle}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                if (block.type == BlockType.STUDY) {
                    Text(
                        text = if (block.isReviewSession) {
                            "جلسه مرور در تاریخچه مبحث ثبت شد."
                        } else {
                            "زمان این جلسه به مبحث اضافه شد. مرور خودکار تنها پس از «اتمام دور اول مطالعه» ایجاد می‌شود."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Text("کیفیت مطالعه (۱ تا ۵):", style = MaterialTheme.typography.titleSmall)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        for (star in 1..5) {
                            Icon(
                                imageVector = if (star <= quality) Icons.Filled.Star else Icons.Outlined.StarBorder,
                                contentDescription = "امتیاز $star",
                                tint = if (star <= quality) Color(0xFFF59E0B) else MaterialTheme.colorScheme.outline,
                                modifier = Modifier
                                    .size(36.dp)
                                    .clickable { quality = star }
                                    .padding(2.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("میزان پیشرفت مبحث:", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "${progress.toPersianDigits()}٪",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Slider(
                        value = progress.toFloat(),
                        onValueChange = { progress = ((it / 5f).roundToInt() * 5).coerceIn(0, 100) },
                        valueRange = 0f..100f,
                        steps = 19
                    )

                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("یادداشت یا خلاصه وضعیت") },
                        maxLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Text(
                        text = "زمان استراحت تمام شد. صدای آلارم با انتخاب گزینه زیر متوقف می‌شود.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (nextBlock != null) {
                    val nextAccent = Color(nextBlock.subjectColorHex)
                    val gapMinutes = (nextBlock.startMinuteOfDay - block.endMinuteOfDay).coerceAtLeast(0)
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Alarm,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = if (nextBlock.type == BlockType.BREAK) {
                                        "فعالیت بعدی: استراحت آماده شروع است"
                                    } else {
                                        "فعالیت بعدی در برنامه امروز:"
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Text(
                                text = if (nextBlock.type == BlockType.BREAK) {
                                    nextBlock.subjectName
                                } else {
                                    "${nextBlock.subjectName} — ${nextBlock.topicTitle}"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = nextAccent
                            )
                            Text(
                                text = "ساعت ${formatMinuteOfDay(nextBlock.startMinuteOfDay)} تا ${formatMinuteOfDay(nextBlock.endMinuteOfDay)} (${formatDurationMinutes(nextBlock.durationMinutes)})",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            if (gapMinutes > 0) {
                                Text(
                                    text = "فاصله زمانی تا فعالیت بعدی: ${formatDurationMinutes(gapMinutes)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(2.dp))
                if (nextBlock != null) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(
                            onClick = {
                                onChooseNext(
                                    block.id,
                                    if (block.type == BlockType.STUDY) quality else null,
                                    if (block.type == BlockType.STUDY) progress else null,
                                    notes,
                                    nextBlock.id
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("confirm_and_start_next_button"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("کار بعدی")
                        }
                        if (block.type == BlockType.STUDY) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(onClick = onDismiss) {
                                    Text("بستن")
                                }
                                OutlinedButton(
                                    onClick = { onSaveFeedback(block.id, quality, progress, notes) },
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text("فقط ثبت ارزیابی")
                                }
                            }
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(
                            onClick = {
                                onFinishDay(
                                    block.id,
                                    block.dateIso,
                                    if (block.type == BlockType.STUDY) quality else null,
                                    if (block.type == BlockType.STUDY) progress else null,
                                    notes
                                )
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF15803D)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("finish_day_dialog_button"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.DoneAll, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("اتمام برنامه روز")
                        }
                        if (block.type == BlockType.STUDY) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(onClick = onDismiss) {
                                    Text("بستن")
                                }
                                OutlinedButton(
                                    onClick = { onSaveFeedback(block.id, quality, progress, notes) },
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text("ثبت ارزیابی")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
