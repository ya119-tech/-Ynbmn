package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.data.local.BlockStatus
import com.example.data.local.BlockType
import com.example.data.local.StudyBlockEntity
import com.example.data.local.SubjectEntity
import com.example.timer.AlarmFinishedScreen
import com.example.ui.components.BlockEditorSheet
import com.example.ui.theme.PlanTheme
import com.example.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class PlanComposeRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun blockEditorSheet_independent_1min_and_15min_buttons_set_exact_46_and_30_minutes() {
        val subject = SubjectEntity("s1", "زیست‌شناسی", 0xFF0F766EL)
        var savedDuration = -1

        composeRule.setContent {
            PlanTheme(themeMode = ThemeMode.LIGHT) {
                BlockEditorSheet(
                    dateIso = "2026-12-14",
                    existingBlocks = emptyList(),
                    subjects = listOf(subject),
                    defaultStartMinute = 480,
                    onDismiss = {},
                    onCreateSubject = { _, _ -> },
                    onSaveNew = { _, duration, _, _, _, _ -> savedDuration = duration },
                    onSaveEdit = { _, _, _, _, _, _, _ -> }
                )
            }
        }
        composeRule.waitForIdle()

        // Default is 60 min: -15 -> 45, +1 -> 46
        composeRule.onNodeWithTag("duration_minus_15_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("duration_plus_1_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("duration_display_text").performScrollTo().assertTextContains("۴۶ دقیقه")

        // Minus 1 -> 45, Minus 15 -> 30
        composeRule.onNodeWithTag("duration_minus_1_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("duration_minus_15_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("duration_display_text").performScrollTo().assertTextContains("۳۰ دقیقه")

        // Set back to 61 (+15 -> 45, +15 -> 60, +1 -> 61) and save
        composeRule.onNodeWithTag("duration_plus_15_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("duration_plus_15_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("duration_plus_1_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("block_topic_input").performScrollTo().performTextInput("فتوسنتز")
        composeRule.onNodeWithTag("save_block_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(61, savedDuration)
    }

    @Test
    fun alarmFinishedScreen_shows_next_button_only_when_next_block_exists_and_finish_day_when_last() {
        val b1 = StudyBlockEntity(
            id = "b1", dateIso = "2026-12-14", sortOrder = 0,
            startMinuteOfDay = 480, durationMinutes = 60, endMinuteOfDay = 540,
            type = BlockType.STUDY, subjectId = "s1", subjectName = "زیست",
            subjectColorHex = 0xFF0F766EL, topicTitle = "گفتار اول", status = BlockStatus.COMPLETED
        )
        val b2 = StudyBlockEntity(
            id = "b2", dateIso = "2026-12-14", sortOrder = 1,
            startMinuteOfDay = 630, durationMinutes = 45, endMinuteOfDay = 675,
            type = BlockType.STUDY, subjectId = "s2", subjectName = "فیزیک",
            subjectColorHex = 0xFF2563EBL, topicTitle = "دینامیک", status = BlockStatus.NOT_STARTED
        )

        var nextClicked = false
        composeRule.setContent {
            PlanTheme(themeMode = ThemeMode.LIGHT) {
                AlarmFinishedScreen(
                    loaded = true,
                    completedBlock = b1,
                    nextBlock = b2,
                    onNextActivity = { _, _ -> nextClicked = true },
                    onFinishDay = {},
                    onFallbackClose = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("alarm_finished_title").assertTextContains("زمان مطالعه به پایان رسید")
        composeRule.onNodeWithTag("alarm_next_activity_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("alarm_finish_day_button").assertDoesNotExist()
        composeRule.onNodeWithTag("alarm_next_activity_button").performClick()
        assertTrue(nextClicked)
    }

    @Test
    fun alarmFinishedScreen_shows_finish_day_button_only_on_last_block() {
        val lastBlock = StudyBlockEntity(
            id = "b_last", dateIso = "2026-12-14", sortOrder = 2,
            startMinuteOfDay = 720, durationMinutes = 60, endMinuteOfDay = 780,
            type = BlockType.STUDY, subjectId = "s3", subjectName = "شیمی",
            subjectColorHex = 0xFFEA580CL, topicTitle = "اسیدها", status = BlockStatus.COMPLETED
        )

        var finishDayClicked = false
        composeRule.setContent {
            PlanTheme(themeMode = ThemeMode.LIGHT) {
                AlarmFinishedScreen(
                    loaded = true,
                    completedBlock = lastBlock,
                    nextBlock = null,
                    onNextActivity = { _, _ -> },
                    onFinishDay = { finishDayClicked = true },
                    onFallbackClose = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("alarm_finish_day_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("alarm_next_activity_button").assertDoesNotExist()
        composeRule.onNodeWithTag("alarm_finish_day_button").performClick()
        assertTrue(finishDayClicked)
    }
}
