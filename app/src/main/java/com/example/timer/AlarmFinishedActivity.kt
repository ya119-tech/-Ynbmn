package com.example.timer

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Coffee
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.MainActivity
import com.example.PlanApplication
import com.example.core.calendar.JalaliDate
import com.example.core.calendar.formatDurationMinutes
import com.example.core.calendar.formatMinuteOfDay
import com.example.data.local.BlockType
import com.example.data.local.StudyBlockEntity
import com.example.data.preferences.UserSettings
import com.example.ui.theme.PlanTheme
import kotlinx.coroutines.launch

class AlarmFinishedActivity : ComponentActivity() {

    private var completedBlockIdState = mutableStateOf<String?>(null)
    private var nextBlockIdState = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        configureLockScreenFlags()

        completedBlockIdState.value = intent?.getStringExtra(TimerNotificationHelper.EXTRA_COMPLETED_BLOCK_ID)
        nextBlockIdState.value = intent?.getStringExtra(TimerNotificationHelper.EXTRA_NEXT_BLOCK_ID)

        val app = applicationContext as PlanApplication

        setContent {
            val settings by app.repository.settingsFlow.collectAsStateWithLifecycle(initialValue = UserSettings())
            val completedId = completedBlockIdState.value
            val explicitNextId = nextBlockIdState.value

            var completedBlock by remember(completedId) { mutableStateOf<StudyBlockEntity?>(null) }
            var nextBlock by remember(completedId, explicitNextId) { mutableStateOf<StudyBlockEntity?>(null) }
            var loaded by remember(completedId) { mutableStateOf(false) }

            LaunchedEffect(completedId, explicitNextId) {
                if (completedId.isNullOrBlank()) {
                    loaded = true
                    return@LaunchedEffect
                }
                val block = app.database.studyBlockDao().getBlockById(completedId)
                completedBlock = block
                if (block != null) {
                    val dayBlocks = app.database.studyBlockDao().getBlocksForDateOnce(block.dateIso)
                    nextBlock = TimerController.findNextPendingBlock(dayBlocks, block)
                        ?: explicitNextId?.let { app.database.studyBlockDao().getBlockById(it) }
                }
                loaded = true
            }

            PlanTheme(themeMode = settings.themeMode) {
                val scope = rememberCoroutineScope()
                BackHandler {
                    // Prevent accidental silent back dismissal while alarm is active unless handled explicitly
                    if (completedBlock == null && loaded) {
                        AlarmSoundManager.stop()
                        finish()
                    }
                }

                AlarmFinishedScreen(
                    loaded = loaded,
                    completedBlock = completedBlock,
                    nextBlock = nextBlock,
                    onNextActivity = { completed, next ->
                        scope.launch {
                            app.timerController.chooseNextAfterCompletion(completed.id, next.id)
                            dismissKeyguardAndOpenHome(openMain = true)
                        }
                    },
                    onFinishDay = { completed ->
                        scope.launch {
                            app.timerController.finishDayAfterCompletion(completed.id, completed.dateIso)
                            dismissKeyguardAndOpenHome(openMain = false)
                        }
                    },
                    onFallbackClose = {
                        AlarmSoundManager.stop()
                        finish()
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        completedBlockIdState.value = intent.getStringExtra(TimerNotificationHelper.EXTRA_COMPLETED_BLOCK_ID)
        nextBlockIdState.value = intent.getStringExtra(TimerNotificationHelper.EXTRA_NEXT_BLOCK_ID)
    }

    private fun configureLockScreenFlags() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        @Suppress("DEPRECATION")
        window.addFlags(
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        )
    }

    private fun dismissKeyguardAndOpenHome(openMain: Boolean) {
        val navigateHome = {
            if (openMain) {
                startActivity(
                    Intent(this, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    }
                )
            }
            finish()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val km = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
            if (km.isKeyguardLocked) {
                km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
                    override fun onDismissSucceeded() {
                        navigateHome()
                    }

                    override fun onDismissCancelled() {
                        navigateHome()
                    }

                    override fun onDismissError() {
                        navigateHome()
                    }
                })
                return
            }
        }
        navigateHome()
    }
}

@Composable
fun AlarmFinishedScreen(
    loaded: Boolean,
    completedBlock: StudyBlockEntity?,
    nextBlock: StudyBlockEntity?,
    onNextActivity: (completed: StudyBlockEntity, next: StudyBlockEntity) -> Unit,
    onFinishDay: (completed: StudyBlockEntity) -> Unit,
    onFallbackClose: () -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "alarm_pulse")
    val scale by infiniteTransition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.07f,
        animationSpec = infiniteRepeatable(
            animation = tween(750),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            if (!loaded) {
                Text("در حال بارگذاری...", style = MaterialTheme.typography.titleMedium)
            } else if (completedBlock == null) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text("زمان فعالیت به پایان رسید", style = MaterialTheme.typography.headlineSmall)
                    Button(onClick = onFallbackClose) {
                        Text("بستن")
                    }
                }
            } else {
                val accent = Color(completedBlock.subjectColorHex)
                val isBreakFinished = completedBlock.type == BlockType.BREAK

                val scrollState = rememberScrollState()
                Column(
                    modifier = Modifier
                        .widthIn(max = 520.dp)
                        .fillMaxWidth()
                        .verticalScroll(scrollState),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(96.dp)
                            .scale(scale)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Alarm,
                            contentDescription = "هشدار پایان زمان",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(48.dp)
                        )
                    }

                    Text(
                        text = if (isBreakFinished) "زمان استراحت به پایان رسید" else "زمان مطالعه به پایان رسید",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.testTag("alarm_finished_title")
                    )

                    // Completed activity summary card
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(12.dp)
                                        .clip(CircleShape)
                                        .background(accent)
                                )
                                Text(
                                    text = completedBlock.subjectName,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = accent,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(Modifier.weight(1f))
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = Color(0xFF16A34A),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            if (!isBreakFinished && completedBlock.topicTitle.isNotBlank()) {
                                Text(
                                    text = completedBlock.topicTitle,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Text(
                                text = "${JalaliDate.fromIso(completedBlock.dateIso).formatFull()} • ${formatDurationMinutes(completedBlock.durationMinutes)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (nextBlock != null) {
                        val nextAccent = Color(nextBlock.subjectColorHex)
                        val gapMinutes = (nextBlock.startMinuteOfDay - completedBlock.endMinuteOfDay).coerceAtLeast(0)

                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = if (nextBlock.type == BlockType.BREAK) Icons.Default.Coffee else Icons.Default.Schedule,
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
                                    style = MaterialTheme.typography.titleMedium,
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
                                        text = "فاصله خالی تا این برنامه (${formatDurationMinutes(gapMinutes)}) لحاظ شده است.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                                    )
                                }
                            }
                        }

                        Button(
                            onClick = { onNextActivity(completedBlock, nextBlock) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(58.dp)
                                .testTag("alarm_next_activity_button"),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "کار بعدی",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    } else {
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = Color(0xFF16A34A).copy(alpha = 0.14f)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "تمامی باکس‌های ثبت‌شده امروز به پایان رسید!",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF15803D)
                                )
                                Text(
                                    text = "با زدن دکمه زیر صدای آلارم قطع شده و برنامه امروز بسته می‌شود.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Button(
                            onClick = { onFinishDay(completedBlock) },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF15803D)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(58.dp)
                                .testTag("alarm_finish_day_button"),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Icon(Icons.Default.DoneAll, contentDescription = null, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "اتمام برنامه روز",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}
