package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.PlanApplication
import com.example.cloud.CloudSyncRepository
import com.example.cloud.GoogleAuthHelper
import com.example.core.calendar.ClockSyncMode
import com.example.core.calendar.JalaliDate
import com.example.core.calendar.formatMinuteOfDay
import com.example.core.calendar.toPersianDigits
import com.example.data.local.SubjectEntity
import com.example.data.preferences.UserSettings
import com.example.timer.AlarmSoundManager
import com.example.timer.BackgroundReliabilityHelper
import com.example.ui.theme.SubjectPalette
import com.example.ui.theme.ThemeMode
import com.example.ui.viewmodel.CloudMetaUiState
import com.example.ui.viewmodel.CloudSyncViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: UserSettings,
    currentClockLabel: String,
    subjects: List<SubjectEntity>,
    onBack: () -> Unit,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetDayStartMinute: (Int) -> Unit,
    onSetSoundEnabled: (Boolean) -> Unit,
    onSetVibrationEnabled: (Boolean) -> Unit,
    onSetClockSyncMode: (ClockSyncMode) -> Unit,
    onSetAlarmSound: (uri: String?, title: String) -> Unit,
    onUpsertSubject: (String?, String, Long) -> Unit,
    onDeleteSubject: (String) -> Unit,
    onExportBackup: suspend () -> String,
    onImportBackup: (String) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isPreviewPlaying by AlarmSoundManager.isPlaying.collectAsStateWithLifecycle()

    DisposableEffect(Unit) {
        onDispose {
            AlarmSoundManager.stop()
        }
    }

    var newSubjectName by remember { mutableStateOf("") }
    var newSubjectColor by remember { mutableStateOf(SubjectPalette.first()) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val json = onExportBackup()
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    }
                    onShowMessage("فایل پشتیبان با موفقیت ذخیره شد.")
                } catch (e: Exception) {
                    onShowMessage("خطا در ذخیره فایل: ${e.localizedMessage}")
                }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val content = context.contentResolver.openInputStream(uri)?.use { input ->
                        input.bufferedReader(Charsets.UTF_8).readText()
                    } ?: ""
                    if (content.isNotBlank()) {
                        onImportBackup(content)
                    }
                } catch (e: Exception) {
                    onShowMessage("خطا در خواندن فایل: ${e.localizedMessage}")
                }
            }
        }
    }

    val ringtonePickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val pickedUri: Uri? = result.data?.let { data ->
                IntentCompat.getParcelableExtra(
                    data,
                    RingtoneManager.EXTRA_RINGTONE_PICKED_URI,
                    Uri::class.java
                )
            }
            if (pickedUri != null) {
                val title = runCatching {
                    RingtoneManager.getRingtone(context, pickedUri)?.getTitle(context)
                }.getOrNull().orEmpty().ifBlank { "زنگ انتخابی گوشی" }
                onSetAlarmSound(pickedUri.toString(), title)
            }
        }
    }

    val audioFilePickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val displayName = resolveAudioFileName(context, uri)
            onSetAlarmSound(uri.toString(), displayName)
        }
    }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        onShowMessage(if (granted) "مجوز اعلان فعال شد." else "مجوز اعلان رد شد.")
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("تنظیمات و پشتیبان‌گیری") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "بازگشت")
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 680.dp),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Theme
                item {
                    SettingsSectionCard(title = "ظاهر و تم برنامه") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ThemeMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = settings.themeMode == mode,
                                    onClick = { onSetThemeMode(mode) },
                                    label = { Text(mode.label) }
                                )
                            }
                        }
                    }
                }

                // Study Day Start Hour
                item {
                    SettingsSectionCard(title = "ساعت شروع روز مطالعاتی") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = formatMinuteOfDay(settings.studyDayStartMinute),
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = {
                                    onSetDayStartMinute((settings.studyDayStartMinute - 30).coerceAtLeast(0))
                                }) {
                                    Text("-۳۰ د")
                                }
                                OutlinedButton(onClick = {
                                    onSetDayStartMinute((settings.studyDayStartMinute + 30).coerceAtMost(23 * 60))
                                }) {
                                    Text("+۳۰ د")
                                }
                            }
                        }
                    }
                }

                // Clock Sync, Alarm Sound, Vibration & Permissions
                item {
                    val lifecycleOwner = LocalLifecycleOwner.current
                    var reliability by remember {
                        mutableStateOf(BackgroundReliabilityHelper.checkStatus(context))
                    }
                    DisposableEffect(lifecycleOwner, context) {
                        val obs = LifecycleEventObserver { _, event ->
                            if (event == Lifecycle.Event.ON_RESUME) {
                                reliability = BackgroundReliabilityHelper.checkStatus(context)
                            }
                        }
                        lifecycleOwner.lifecycle.addObserver(obs)
                        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
                    }

                    SettingsSectionCard(title = "همگام‌سازی ساعت، آلارم و مجوزها") {
                        Text(
                            text = "منبع ساعت برای آلارم سر ساعت فعالیت‌ها (الان: $currentClockLabel)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ClockSyncMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = settings.clockSyncMode == mode,
                                    onClick = { onSetClockSyncMode(mode) },
                                    label = { Text(mode.label) },
                                    modifier = Modifier.testTag("clock_mode_${mode.name}")
                                )
                            }
                        }

                        HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("صدای زنگ آلارم و پایان فعالیت", style = MaterialTheme.typography.bodyLarge)
                            Switch(checked = settings.soundEnabled, onCheckedChange = onSetSoundEnabled)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("لرزش در زمان هشدار", style = MaterialTheme.typography.bodyLarge)
                            Switch(checked = settings.vibrationEnabled, onCheckedChange = onSetVibrationEnabled)
                        }

                        HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

                        // Alarm sound selector
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "آهنگ آلارم فعلی:",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = settings.alarmSoundTitle,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.testTag("selected_alarm_sound_title")
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = {
                                            if (isPreviewPlaying) {
                                                AlarmSoundManager.stop()
                                            } else {
                                                AlarmSoundManager.previewSound(context, settings.alarmSoundUri)
                                            }
                                        },
                                        modifier = Modifier.testTag("preview_alarm_sound_button")
                                    ) {
                                        Icon(
                                            imageVector = if (isPreviewPlaying) Icons.Default.Stop else Icons.Default.PlayArrow,
                                            contentDescription = if (isPreviewPlaying) "توقف پخش" else "پخش آزمایشی"
                                        )
                                    }
                                    if (settings.alarmSoundUri != null) {
                                        IconButton(
                                            onClick = {
                                                AlarmSoundManager.stop()
                                                onSetAlarmSound(null, UserSettings.DEFAULT_ALARM_SOUND_TITLE)
                                            },
                                            modifier = Modifier.testTag("reset_alarm_sound_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Refresh,
                                                contentDescription = "بازگشت به زنگ پیش‌فرض"
                                            )
                                        }
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                                            putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALL)
                                            putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "انتخاب آهنگ آلارم Plan")
                                            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                                            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                                            val existing = settings.alarmSoundUri?.let { runCatching { Uri.parse(it) }.getOrNull() }
                                                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                                            putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, existing)
                                        }
                                        runCatching {
                                            ringtonePickerLauncher.launch(intent)
                                        }.onFailure {
                                            onShowMessage("امکان باز کردن انتخابگر زنگ گوشی وجود ندارد؛ از دکمه فایل صوتی استفاده کنید.")
                                        }
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("pick_ringtone_button"),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Default.MusicNote, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("زنگ‌های گوشی")
                                }

                                OutlinedButton(
                                    onClick = {
                                        audioFilePickerLauncher.launch(arrayOf("audio/*"))
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("pick_audio_file_button"),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Default.AudioFile, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("فایل صوتی / آهنگ")
                                }
                            }
                        }

                        if (!reliability.hasNotificationsPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            OutlinedButton(
                                onClick = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("فعال‌سازی مجوز اعلان‌ها")
                            }
                        }
                        if (!reliability.hasExactAlarmPermission) {
                            OutlinedButton(
                                onClick = { BackgroundReliabilityHelper.openExactAlarmSettings(context) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("تنظیم مجوز آلارم دقیق در سیستم")
                            }
                        }
                        if (!reliability.hasFullScreenIntentPermission) {
                            OutlinedButton(
                                onClick = { BackgroundReliabilityHelper.openFullScreenIntentSettings(context) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("اجازه نمایش صفحه آلارم روی قفل صفحه")
                            }
                        }
                        OutlinedButton(
                            onClick = { BackgroundReliabilityHelper.openBatteryOptimizationSettings(context) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                if (reliability.isIgnoringBatteryOptimizations) {
                                    "بهینه‌سازی باتری: نامحدود (تأیید شده ✓)"
                                } else {
                                    "تنظیم بهینه‌سازی باتری برای زنگ مطمئن پس‌زمینه"
                                }
                            )
                        }
                        Text(
                            text = "نکته: در گوشی‌های شیائومی، سامسونگ و هواوی، برای زنگ زدن سر وقت در حالت قفل صفحه، گزینه «شروع خودکار / Auto-start» و «بدون محدودیت باتری» را در تنظیمات برنامه فعال نگه دارید.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Subjects Management
                item {
                    SettingsSectionCard(title = "مدیریت درس‌ها و رنگ اختصاصی") {
                        subjects.forEach { subj ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clip(CircleShape)
                                            .background(Color(subj.colorHex))
                                    )
                                    Text(subj.name, style = MaterialTheme.typography.bodyLarge)
                                }
                                IconButton(onClick = { onDeleteSubject(subj.id) }) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = "حذف درس",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = newSubjectName,
                            onValueChange = { newSubjectName = it },
                            label = { Text("نام درس جدید") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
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
                                    onUpsertSubject(null, newSubjectName.trim(), newSubjectColor)
                                    newSubjectName = ""
                                }
                            },
                            modifier = Modifier.align(Alignment.End)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("افزودن درس")
                        }
                    }
                }

                // Offline JSON Backup & Restore
                item {
                    SettingsSectionCard(title = "پشتیبان‌گیری آفلاین (فایل JSON)") {
                        Text(
                            text = "از کل برنامه‌ها، تاریخچه ۹۰+ روزه، درس‌ها و مرورها خروجی بگیرید یا نسخه قبلی را بازیابی کنید.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    val name = "plan_backup_${JalaliDate.todayIso()}.json"
                                    exportLauncher.launch(name)
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("export_json_button"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("خروجی فایل")
                            }
                            OutlinedButton(
                                onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("import_json_button"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("بازیابی فایل")
                            }
                        }
                    }
                }

                // Optional Firebase Cloud Sync & Backup (strictly auth-gated!)
                item {
                    CloudBackupSection(onShowMessage = onShowMessage)
                }

                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

private fun resolveAudioFileName(context: android.content.Context, uri: Uri): String {
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    val name = cursor.getString(idx)
                    if (!name.isNullOrBlank()) return name
                }
            }
        }
    }
    return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "آهنگ انتخابی از حافظه"
}

@Composable
private fun CloudBackupSection(onShowMessage: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    var isSigningIn by remember { mutableStateOf(false) }
    var authErrorMessage by remember { mutableStateOf<String?>(null) }

    SettingsSectionCard(title = "پشتیبان‌گیری و همگام‌سازی ابری (اختیاری)") {
        val user = currentUser
        if (user == null) {
            Text(
                text = "عملکردهای اصلی برنامه کاملاً آفلاین هستند. برای همگام‌سازی بین دستگاه‌ها، می‌توانید با حساب گوگل وارد شوید.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (authErrorMessage != null) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("cloud_auth_error_banner")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = authErrorMessage!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { authErrorMessage = null }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "بستن پیام خطا",
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            Button(
                onClick = {
                    isSigningIn = true
                    authErrorMessage = null
                    GoogleAuthHelper.onGoogleSignInClicked(
                        context = context,
                        credentialManager = credentialManager,
                        scope = scope,
                        onAuthSuccess = {
                            isSigningIn = false
                            authErrorMessage = null
                            currentUser = Firebase.auth.currentUser
                            onShowMessage("ورود با حساب گوگل انجام شد.")
                        },
                        onAuthError = { msg ->
                            isSigningIn = false
                            authErrorMessage = msg
                        },
                        onAuthCancelled = {
                            isSigningIn = false
                        }
                    )
                },
                enabled = !isSigningIn,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("google_signin_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                if (isSigningIn) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp
                    )
                } else {
                    Text("ورود با گوگل برای همگام‌سازی ابری")
                }
            }
        } else {
            key(user.uid) {
                val app = context.applicationContext as PlanApplication
                val syncViewModel: CloudSyncViewModel = viewModel(
                    key = user.uid,
                    factory = viewModelFactory {
                        initializer {
                            CloudSyncViewModel(
                                cloudRepository = CloudSyncRepository(app, app.repository),
                                currentUserId = user.uid
                            )
                        }
                    }
                )
                val metaState by syncViewModel.syncMetaState.collectAsStateWithLifecycle()
                val isSyncing by syncViewModel.isSyncing.collectAsStateWithLifecycle()
                val statusMsg by syncViewModel.statusMessage.collectAsStateWithLifecycle()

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
                        Icon(Icons.Default.CloudDone, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Column {
                            Text(
                                text = user.displayName ?: "حساب گوگل متصل",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = user.email ?: "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            GoogleAuthHelper.signOut(credentialManager, scope) {
                                currentUser = null
                                onShowMessage("از حساب ابری خارج شدید.")
                            }
                        },
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.Logout, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("خروج")
                    }
                }

                when (val s = metaState) {
                    CloudMetaUiState.Loading -> {
                        Text("در حال بررسی وضعیت پشتیبان ابری...", style = MaterialTheme.typography.bodySmall)
                    }
                    is CloudMetaUiState.Error -> {
                        Text(s.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    is CloudMetaUiState.Ready -> {
                        val meta = s.meta
                        if (meta == null) {
                            Text(
                                text = "هنوز نسخه پشتیبانی در فضای ابری ذخیره نشده است.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            val updatedText = meta.updatedAt?.toDate()?.time?.let {
                                JalaliDate.fromEpochMillis(it).formatFull()
                            } ?: "ثبت شده"
                            Text(
                                text = "آخرین پشتیبان ابری: $updatedText • ${meta.blocksCount.toPersianDigits()} فعالیت، ${meta.reviewsCount.toPersianDigits()} مرور (${meta.deviceLabel})",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                if (statusMsg != null) {
                    Text(
                        text = statusMsg!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { syncViewModel.backupToCloud() },
                        enabled = !isSyncing,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        if (isSyncing) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                        } else {
                            Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("ذخیره در ابر")
                        }
                    }
                    OutlinedButton(
                        onClick = { syncViewModel.restoreFromCloud() },
                        enabled = !isSyncing,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("بازیابی از ابر")
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                content()
            }
        )
    }
}
