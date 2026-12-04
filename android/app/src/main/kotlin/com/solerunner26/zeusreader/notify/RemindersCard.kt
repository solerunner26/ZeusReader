package com.solerunner26.zeusreader.notify

import android.Manifest
import android.app.TimePickerDialog
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.fillMaxWidth
import com.solerunner26.zeusreader.ui.components.SecondaryButton
import com.solerunner26.zeusreader.ui.components.SectionCard
import com.solerunner26.zeusreader.ui.components.SwitchRow
import com.solerunner26.zeusreader.ui.theme.ZeusTheme
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Settings → Reminders: daily nudge (with time), streak saver, permission and a test notification. */
@Composable
fun RemindersCard() {
    val context = LocalContext.current
    val prefs = remember { ReminderPrefs(context) }
    var daily by remember { mutableStateOf(prefs.dailyEnabled) }
    var streak by remember { mutableStateOf(prefs.streakSaverEnabled) }
    var at by remember { mutableIntStateOf(prefs.dailyAtMinutes) }
    var allowed by remember { mutableStateOf(ReadingReminders.canPost(context)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        allowed = granted && ReadingReminders.canPost(context)
        if (allowed) ReadingReminders.schedule(context)
    }
    fun ensurePermission() {
        if (allowed) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !prefs.askedForPermission) {
            prefs.askedForPermission = true
            ask.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            // Already refused once (or notifications switched off): open the app's notification settings.
            context.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
    val timeLabel = LocalTime.of(at / 60, at % 60).format(DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()))
    SectionCard(title = "Reminders") {
        if (!allowed) {
            Text(
                "Notifications are off for ZeusReader, so Bolt can't remind you. Tap below to allow them.",
                style = ZeusTheme.type.caption,
                color = ZeusTheme.colors.accentInk
            )
            SecondaryButton("Allow notifications", { ensurePermission() }, icon = Icons.Rounded.NotificationsActive, modifier = Modifier.fillMaxWidth())
        }
        SwitchRow(
            "Daily reading reminder",
            daily,
            { v -> daily = v; prefs.dailyEnabled = v; if (v) ensurePermission(); ReadingReminders.schedule(context) },
            subtitle = "At $timeLabel, only if today's goal isn't met yet",
            icon = Icons.Rounded.NotificationsActive
        )
        if (daily) {
            SecondaryButton(
                "Remind me at $timeLabel",
                {
                    TimePickerDialog(context, { _, h, m ->
                        at = h * 60 + m
                        prefs.dailyAtMinutes = at
                        ReadingReminders.schedule(context)
                    }, at / 60, at % 60, false).show()
                },
                icon = Icons.Rounded.Schedule,
                modifier = Modifier.fillMaxWidth()
            )
        }
        SwitchRow(
            "Streak saver",
            streak,
            { v -> streak = v; prefs.streakSaverEnabled = v; if (v) ensurePermission(); ReadingReminders.schedule(context) },
            subtitle = "9:30 pm alert if you haven't read yet and a streak is running",
            icon = Icons.Rounded.LocalFireDepartment
        )
        SecondaryButton("Send a test reminder", {
            if (!allowed) ensurePermission() else ReadingReminders.post(context, "test")
        }, modifier = Modifier.fillMaxWidth())
    }
}

/** Ask once, right after the reader reaches Home, so reminders work without visiting Settings. */
@Composable
fun AskForReminderPermissionOnce() {
    val context = LocalContext.current
    val prefs = remember { ReminderPrefs(context) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) ReadingReminders.schedule(context)
    }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !prefs.askedForPermission && !ReadingReminders.canPost(context)) {
            prefs.askedForPermission = true
            ask.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
