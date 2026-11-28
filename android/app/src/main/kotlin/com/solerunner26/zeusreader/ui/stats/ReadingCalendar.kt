package com.solerunner26.zeusreader.ui.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import com.solerunner26.zeusreader.ui.components.CappedFontScale
import com.solerunner26.zeusreader.ui.components.CircleIconButton
import com.solerunner26.zeusreader.ui.components.ProgressBar
import com.solerunner26.zeusreader.ui.components.ZeusCard
import com.solerunner26.zeusreader.ui.theme.ZeusShapes
import com.solerunner26.zeusreader.ui.theme.ZeusSizes
import com.solerunner26.zeusreader.ui.theme.ZeusSpacing
import com.solerunner26.zeusreader.ui.theme.ZeusTheme
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle

/** "45m", "1h20" — short labels that fit under a calendar day. */
internal fun shortMinutes(minutes: Int): String = when {
    minutes <= 0 -> ""
    minutes < 60 -> "${minutes}m"
    minutes % 60 == 0 -> "${minutes / 60}h"
    else -> "${minutes / 60}h${(minutes % 60).toString().padStart(2, '0')}"
}

/**
 * Reading calendar: every date sits in a ring that fills with the minutes read that day (a full,
 * glowing ring = daily goal reached), the time is written under it, and the month total is on top.
 * Swipe through months with the arrows; tap a day to see its time.
 */
@Composable
fun ReadingCalendar(
    dailyMinutes: Map<LocalDate, Int>,
    dailyGoalMinutes: Int,
    modifier: Modifier = Modifier,
    today: LocalDate = LocalDate.now()
) {
    val c = ZeusTheme.colors
    val type = ZeusTheme.type
    val locale = LocalConfiguration.current.locales[0]
    var month by remember { mutableStateOf(YearMonth.from(today)) }
    var picked by remember(month) { mutableStateOf<LocalDate?>(null) }
    val inMonth = dailyMinutes.filterKeys { YearMonth.from(it) == month }
    val total = inMonth.values.sum()
    val daysRead = inMonth.count { it.value > 0 }
    val goalDays = inMonth.count { dailyGoalMinutes > 0 && it.value >= dailyGoalMinutes }
    val goal = dailyGoalMinutes.coerceAtLeast(1)

    ZeusCard(modifier.fillMaxWidth().testTag("reading_calendar")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircleIconButton(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous month", { month = month.minusMonths(1) })
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${month.month.getDisplayName(TextStyle.FULL, locale)} ${month.year}", style = type.title, color = c.ink, maxLines = 1)
                Text(
                    if (total > 0) "${minutesLabel(total)} read · $daysRead days" else "No reading yet",
                    style = type.caption, color = c.muted, maxLines = 2, textAlign = TextAlign.Center
                )
            }
            CircleIconButton(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next month", { month = month.plusMonths(1) }, enabled = month < YearMonth.from(today))
        }
        if (dailyGoalMinutes > 0) {
            val monthGoal = goal * month.lengthOfMonth()
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ZeusSpacing.sm)) {
                ProgressBar(total.toFloat() / monthGoal, Modifier.weight(1f), height = ZeusSizes.progressThin)
                Text("$goalDays goal days", style = type.caption, color = c.accentInk, maxLines = 1)
            }
        }
        CappedFontScale(1.25f) {
            Column(verticalArrangement = Arrangement.spacedBy(ZeusSpacing.xs)) {
                Row(Modifier.fillMaxWidth()) {
                    DayOfWeek.entries.forEach { d ->
                        Text(
                            d.getDisplayName(TextStyle.NARROW, locale),
                            style = type.tiny, color = c.muted, textAlign = TextAlign.Center, modifier = Modifier.weight(1f)
                        )
                    }
                }
                val first = month.atDay(1)
                val lead = first.dayOfWeek.value - 1
                val cells = lead + month.lengthOfMonth()
                val rows = (cells + 6) / 7
                for (r in 0 until rows) {
                    Row(Modifier.fillMaxWidth()) {
                        for (col in 0 until 7) {
                            val dayNum = r * 7 + col - lead + 1
                            if (dayNum !in 1..month.lengthOfMonth()) {
                                Spacer(Modifier.weight(1f))
                            } else {
                                val date = month.atDay(dayNum)
                                val minutes = dailyMinutes[date] ?: 0
                                DayCell(
                                    day = dayNum,
                                    minutes = minutes,
                                    progress = minutes.toFloat() / goal,
                                    isToday = date == today,
                                    isFuture = date.isAfter(today),
                                    selected = picked == date,
                                    onClick = { picked = if (picked == date) null else date },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        }
        picked?.let { d ->
            val m = dailyMinutes[d] ?: 0
            Text(
                "${d.dayOfWeek.getDisplayName(TextStyle.FULL, locale)} ${d.dayOfMonth}: " +
                    if (m > 0) "${minutesLabel(m)} of reading" + (if (m >= goal) " — goal reached" else "") else "no reading",
                style = type.label, color = c.ink,
                modifier = Modifier.fillMaxWidth().clip(ZeusShapes.tile).background(c.tint).padding(ZeusSpacing.sm)
            )
        }
    }
}

@Composable
private fun DayCell(
    day: Int,
    minutes: Int,
    progress: Float,
    isToday: Boolean,
    isFuture: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = ZeusTheme.colors
    val type = ZeusTheme.type
    val reached = progress >= 1f
    val track = c.line
    val accent = c.accent
    val accent2 = c.accent2
    Column(
        modifier
            .clip(ZeusShapes.tile)
            .clickable(enabled = !isFuture, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "Day $day: " + if (minutes > 0) "${minutesLabel(minutes)} read" else "no reading" }
            .padding(vertical = ZeusSpacing.xxs),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.size(ZeusSizes.calendarRing), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(ZeusSizes.calendarRing)) {
                val stroke = ZeusSizes.calendarRingStroke.toPx()
                val inset = stroke / 2f
                val arcSize = Size(size.width - stroke, size.height - stroke)
                if (reached) drawCircle(accent.copy(alpha = 0.18f), radius = size.minDimension / 2f - stroke)
                drawArc(track, 0f, 360f, false, topLeft = Offset(inset, inset), size = arcSize, style = Stroke(stroke))
                if (progress > 0f) {
                    drawArc(
                        brush = androidx.compose.ui.graphics.Brush.sweepGradient(listOf(accent, accent2, accent)),
                        startAngle = -90f,
                        sweepAngle = 360f * progress.coerceIn(0.04f, 1f),
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(stroke, cap = StrokeCap.Round)
                    )
                }
                if (selected || isToday) {
                    drawCircle(if (selected) accent else c.ink.copy(alpha = 0.5f), radius = size.minDimension / 2f, style = Stroke(stroke / 2f))
                }
            }
            Text(
                "$day",
                style = type.label.copy(fontWeight = if (isToday || reached) FontWeight.ExtraBold else FontWeight.Medium),
                color = when {
                    isFuture -> c.muted.copy(alpha = 0.5f)
                    reached -> c.accentInk
                    else -> c.ink
                },
                maxLines = 1
            )
        }
        Text(shortMinutes(minutes).ifBlank { " " }, style = type.tiny, color = if (reached) c.accentInk else c.muted, maxLines = 1)
    }
}
