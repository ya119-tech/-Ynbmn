package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.domain.ScheduleEngine

@Composable
fun ReviewOffsetsDialog(
    title: String,
    subtitle: String,
    initialOffsetsCsv: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (List<Int>) -> Unit
) {
    val initial = remember(initialOffsetsCsv) { ScheduleEngine.parseOffsetsCsv(initialOffsetsCsv) }
    val inputs = remember(initialOffsetsCsv) {
        mutableStateListOf(
            initial[0].toString(),
            initial[1].toString(),
            initial[2].toString(),
            initial[3].toString(),
            initial[4].toString()
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    for (i in 0..2) {
                        OutlinedTextField(
                            value = inputs[i],
                            onValueChange = { raw ->
                                inputs[i] = raw.filter { it.isDigit() }.take(4)
                            },
                            label = { Text("مرور ${i + 1}") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("review_offset_input_$i")
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    for (i in 3..4) {
                        OutlinedTextField(
                            value = inputs[i],
                            onValueChange = { raw ->
                                inputs[i] = raw.filter { it.isDigit() }.take(4)
                            },
                            label = { Text("مرور ${i + 1}") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("review_offset_input_$i")
                        )
                    }
                }
                Text(
                    text = "اعداد به معنی تعداد روز پس از تاریخ اتمام دور اول مطالعه هستند (پیش‌فرض: ۱، ۳، ۷، ۴۰، ۹۰).",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val parsed = (0 until 5).map { idx ->
                        (inputs[idx].toIntOrNull() ?: ScheduleEngine.REVIEW_STAGE_OFFSETS[idx]).coerceIn(1, 3650)
                    }
                    onConfirm(parsed)
                },
                modifier = Modifier.testTag("confirm_review_offsets_button")
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = {
                    ScheduleEngine.REVIEW_STAGE_OFFSETS.forEachIndexed { idx, value ->
                        inputs[idx] = value.toString()
                    }
                }) {
                    Text("پیش‌فرض")
                }
                TextButton(onClick = onDismiss) {
                    Text("انصراف")
                }
            }
        }
    )
}
