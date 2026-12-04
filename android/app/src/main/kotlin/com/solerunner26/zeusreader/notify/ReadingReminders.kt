package com.solerunner26.zeusreader.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.solerunner26.zeusreader.MainActivity
import com.solerunner26.zeusreader.R
import com.solerunner26.zeusreader.mascot.MascotStore
import com.solerunner26.zeusreader.ui.stats.ReaderProfile
import com.solerunner26.zeusreader.ui.stats.ReadingTimeStore
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.TimeUnit

/** What the reader chose in Settings → Reminders. */
class ReminderPrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("zeus_reminders", Context.MODE_PRIVATE)

    var dailyEnabled: Boolean
        get() = prefs.getBoolean("daily_enabled", true)
        set(v) = prefs.edit().putBoolean("daily_enabled", v).apply()

    /** Minutes after midnight for the daily nudge (default 8:00 pm). */
    var dailyAtMinutes: Int
        get() = prefs.getInt("daily_at", 20 * 60)
        set(v) = prefs.edit().putInt("daily_at", v.coerceIn(0, 24 * 60 - 1)).apply()

    var streakSaverEnabled: Boolean
        get() = prefs.getBoolean("streak_enabled", true)
        set(v) = prefs.edit().putBoolean("streak_enabled", v).apply()

    /** Fixed late-evening check so a streak never ends silently. */
    val streakAtMinutes: Int get() = 21 * 60 + 30

    var askedForPermission: Boolean
        get() = prefs.getBoolean("asked_permission", false)
        set(v) = prefs.edit().putBoolean("asked_permission", v).apply()
}

/**
 * System notifications from Bolt: a daily reading nudge (only if today's goal isn't met yet) and an
 * evening streak saver (only if there's a streak and nothing read today). Scheduled with WorkManager,
 * so they survive reboots; each run schedules the next one.
 */
object ReadingReminders {
    const val CHANNEL_DAILY = "reading_daily"
    const val CHANNEL_STREAK = "reading_streak"
    private const val WORK_DAILY = "reminder_daily"
    private const val WORK_STREAK = "reminder_streak"
    private const val KIND = "kind"
    private const val ID_DAILY = 4101
    private const val ID_STREAK = 4102

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_DAILY, "Daily reading reminder", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "A gentle nudge from Bolt at the time you choose, only when today's goal isn't met."
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_STREAK, "Streak saver", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "An evening alert when your reading streak is about to end."
            }
        )
    }

    /** (Re)schedule both reminders from the current settings. Safe to call often. */
    fun schedule(context: Context, now: LocalDateTime = LocalDateTime.now()) {
        val prefs = ReminderPrefs(context)
        val wm = WorkManager.getInstance(context)
        if (prefs.dailyEnabled) enqueue(wm, WORK_DAILY, "daily", delayUntil(now, prefs.dailyAtMinutes)) else wm.cancelUniqueWork(WORK_DAILY)
        if (prefs.streakSaverEnabled) enqueue(wm, WORK_STREAK, "streak", delayUntil(now, prefs.streakAtMinutes)) else wm.cancelUniqueWork(WORK_STREAK)
    }

    /** Called by a finishing reminder: queue tomorrow's run after this one completes. */
    internal fun scheduleNext(context: Context, kind: String) {
        val prefs = ReminderPrefs(context)
        val (name, at, on) = if (kind == "streak") Triple(WORK_STREAK, prefs.streakAtMinutes, prefs.streakSaverEnabled) else Triple(WORK_DAILY, prefs.dailyAtMinutes, prefs.dailyEnabled)
        if (!on) return
        enqueue(WorkManager.getInstance(context), name, kind, delayUntil(LocalDateTime.now().plusMinutes(1), at), ExistingWorkPolicy.APPEND_OR_REPLACE)
    }

    private fun enqueue(wm: WorkManager, name: String, kind: String, delay: Duration, policy: ExistingWorkPolicy = ExistingWorkPolicy.REPLACE) {
        val req = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInitialDelay(delay.toMillis(), TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(KIND to kind))
            .addTag("zeus_reminder")
            .build()
        wm.enqueueUniqueWork(name, policy, req)
    }

    /** Time until the next [minutes]-after-midnight (tomorrow if today's moment has passed). */
    internal fun delayUntil(now: LocalDateTime, minutes: Int): Duration {
        var target = now.toLocalDate().atTime(LocalTime.of(minutes / 60, minutes % 60))
        if (!target.isAfter(now.plusSeconds(30))) target = target.plusDays(1)
        return Duration.between(now, target)
    }

    fun canPost(context: Context): Boolean =
        (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    /** What Bolt should say right now, or null to stay quiet. Pure, so it is unit-tested. */
    internal fun message(kind: String, todayMinutes: Int, goalMinutes: Int, streak: Int, owlName: String): Pair<String, String>? = when (kind) {
        "streak" -> if (streak >= 1 && todayMinutes == 0) {
            "Your $streak-day streak ends at midnight 🔥" to
                "$owlName saved your page. Read just 5 minutes to keep the streak alive."
        } else null
        "test" -> "$owlName is here 🦉" to "Reminders are on. I'll nudge you to read and guard your streak."
        else -> when {
            todayMinutes >= goalMinutes -> null
            todayMinutes == 0 && streak >= 2 -> "Keep your $streak-day streak going" to "$owlName is waiting by your book. $goalMinutes minutes today?"
            todayMinutes == 0 -> "Time to read with $owlName 📖" to "A few pages before bed — your daily goal is $goalMinutes minutes."
            else -> "Almost there!" to "${goalMinutes - todayMinutes} more minutes to reach today's goal. $owlName believes in you."
        }
    }

    /** Consecutive days with at least a minute of reading, ending today or yesterday. */
    internal fun streakFrom(days: Map<LocalDate, Long>, today: LocalDate): Int {
        val active = days.filterValues { it >= 60L }.keys
        var cursor = if (today in active) today else today.minusDays(1)
        var n = 0
        while (cursor in active) { n++; cursor = cursor.minusDays(1) }
        return n
    }

    fun post(context: Context, kind: String) {
        val days = ReadingTimeStore.load(context)
        val today = LocalDate.now()
        val todayMinutes = ((days[today] ?: 0L) / 60L).toInt()
        val (title, text) = message(
            kind,
            todayMinutes = todayMinutes,
            goalMinutes = ReaderProfile(context).dailyGoalMinutes,
            streak = streakFrom(days, today),
            owlName = MascotStore(context).displayName
        ) ?: return
        if (!canPost(context)) return
        createChannels(context)
        val open = PendingIntent.getActivity(
            context,
            if (kind == "streak") 2 else 1,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = NotificationCompat.Builder(context, if (kind == "streak") CHANNEL_STREAK else CHANNEL_DAILY)
            .setSmallIcon(R.drawable.ic_stat_owl)
            .setLargeIcon(owlIcon(context))
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setColor(0xFFFF7A00.toInt())
            .setContentIntent(open)
            .addAction(0, "Read now", open)
            .setAutoCancel(true)
            .setPriority(if (kind == "streak") NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .build()
        @Suppress("MissingPermission")
        NotificationManagerCompat.from(context).notify(if (kind == "streak") ID_STREAK else ID_DAILY, n)
    }

    private fun owlIcon(context: Context): Bitmap? = runCatching {
        val base = context.assets.open("owl/owl/classic/00.webp").use { BitmapFactory.decodeStream(it) } ?: return null
        // Crop to the bird so it fills the round large-icon slot.
        val side = (base.width * 0.76f).toInt()
        val out = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(
            base,
            Rect((base.width * 0.12f).toInt(), (base.width * 0.17f).toInt(), (base.width * 0.12f).toInt() + side, (base.width * 0.17f).toInt() + side),
            Rect(0, 0, 256, 256),
            Paint(Paint.FILTER_BITMAP_FLAG)
        )
        base.recycle()
        out
    }.getOrNull()

    internal const val KEY_KIND = KIND
}

class ReminderWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val kind = inputData.getString(ReadingReminders.KEY_KIND) ?: "daily"
        runCatching { ReadingReminders.post(applicationContext, kind) }
        // Chain the next day's run (appended, so this running job is never cancelled).
        if (kind != "test") runCatching { ReadingReminders.scheduleNext(applicationContext, kind) }
        return Result.success()
    }
}
