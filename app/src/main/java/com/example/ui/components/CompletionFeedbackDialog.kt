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
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Button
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
    onConfirmAndStartNext: ((completedBlockId: String, quality: Int?, progress: Int?, notes: String, nextBlockId: String) -> Unit)? = null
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
                            text = if (block.type == BlockType.BREAK) "پایان زمان استراحت!" else "باکس مطالعه تکمیل شد!",
                            style = MaterialTheme.typography.titleLarge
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
                            "مرور ثبت شد و مرحله بعدی برنامه مرور هوشمند به‌روزرسانی گردید."
                        } else {
                            "مبحث در «مباحث مطالعه‌شده امروز» ثبت شد و مرورهای ۱، ۳، ۷، ۴۰ و ۹۰ روزه زمان‌بندی شدند."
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
                                    .size(34.dp)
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
                        text = "زمان استراحت تمام شد. آماده شروع فعالیت بعدی هستی!",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (nextBlock != null) {
                    val nextAccent = Color(nextBlock.subjectColorHex)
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
                                    text = "نوبت فعالیت بعدی:",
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
                        }
                    }
                }

                Spacer(Modifier.height(2.dp))
                if (nextBlock != null && onConfirmAndStartNext != null) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(
                            onClick = {
                                onConfirmAndStartNext(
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
                            Text("تأیید و شروع کار بعدی")
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            if (block.type == BlockType.STUDY) {
                                TextButton(onClick = onDismiss) {
                                    Text("بعداً")
                                }
                                OutlinedButton(
                                    onClick = { onSaveFeedback(block.id, quality, progress, notes) },
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text("فقط ثبت ارزیابی")
                                }
                            } else {
                                TextButton(onClick = onDismiss) {
                                    Text("فعلاً بستن")
                                }
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        if (block.type == BlockType.STUDY) {
                            TextButton(onClick = onDismiss) {
                                Text("بعداً")
                            }
                            Button(
                                onClick = { onSaveFeedback(block.id, quality, progress, notes) },
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("ثبت ارزیابی")
                            }
                        } else {
                            Button(
                                onClick = onDismiss,
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("باشه")
                            }
                        }
                    }
                }
            }
        }
    }
}
