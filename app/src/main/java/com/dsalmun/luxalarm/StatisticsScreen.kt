/*
 * This file is part of Lux Alarm, authored by Daniel Salmun.
 *
 * Lux Alarm is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Lux Alarm is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with Lux Alarm.  If not, see <https://www.gnu.org/licenses/>.
 */
package com.dsalmun.luxalarm

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dsalmun.luxalarm.data.AlarmStatEvent
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatisticsScreen(onBackClick: () -> Unit) {
    val allEvents by
        AppContainer.repository.getAllStats().collectAsStateWithLifecycle(initialValue = emptyList())
    val insightsEnabled by
        AppContainer.settingsManager.bedtimeInsightsEnabled.collectAsStateWithLifecycle()
    val bedtimeHour by AppContainer.settingsManager.bedtimeHour.collectAsStateWithLifecycle()
    val bedtimeMinute by AppContainer.settingsManager.bedtimeMinute.collectAsStateWithLifecycle()
    val targetSleepHours by
        AppContainer.settingsManager.targetSleepHours.collectAsStateWithLifecycle()
    var selectedTab by remember { mutableIntStateOf(0) }
    var dateFilter by remember { mutableStateOf(DateRangeFilter.LAST_30_DAYS) }
    var typeFilter by remember { mutableStateOf(AlarmTypeFilter.ALL) }
    var dismissalFilter by remember { mutableStateOf(DismissalFilter.ALL) }
    var showClearConfirm by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val filteredEvents =
        remember(allEvents, dateFilter, typeFilter, dismissalFilter) {
            StatsCalculator.filterEvents(allEvents, dateFilter, typeFilter, dismissalFilter)
        }
    val summary = remember(filteredEvents) { StatsCalculator.summarize(filteredEvents) }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("Wake-up Analytics") },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(
                            painter = painterResource(R.drawable.arrow_back_24px),
                            contentDescription = "Back",
                        )
                    }
                },
                actions = {
                    if (allEvents.isNotEmpty()) {
                        IconButton(onClick = { showClearConfirm = true }) {
                            Icon(
                                painter = painterResource(R.drawable.delete_24px),
                                contentDescription = "Clear Statistics",
                            )
                        }
                    }
                },
                colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        titleContentColor = MaterialTheme.colorScheme.primary,
                    ),
            )
        },
    ) { innerPadding ->
        Column(modifier = Modifier.padding(innerPadding).fillMaxSize()) {
            PrimaryTabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Overview") },
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("Timeline") },
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = { Text("Insights") },
                )
                Tab(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    text = { Text("Export") },
                )
            }

            FilterBar(
                dateFilter = dateFilter,
                typeFilter = typeFilter,
                dismissalFilter = dismissalFilter,
                onDateChange = { dateFilter = it },
                onTypeChange = { typeFilter = it },
                onDismissalChange = { dismissalFilter = it },
            )

            when (selectedTab) {
                0 -> OverviewTab(summary = summary)
                1 -> TimelineTab(events = filteredEvents)
                2 ->
                    InsightsTab(
                        events = allEvents,
                        insightsEnabled = insightsEnabled,
                        bedtimeHour = bedtimeHour,
                        bedtimeMinute = bedtimeMinute,
                        targetSleepHours = targetSleepHours,
                    )
                3 -> ExportTab(events = filteredEvents, summary = summary)
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Clear wake-up statistics?") },
            text = { Text("This will delete all recorded alarm sessions and streaks.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearConfirm = false
                        scope.launch {
                            AppContainer.repository.clearAllStats()
                            LuxAlarmStatsWidgetProvider.updateAllWidgets(context)
                        }
                    },
                ) {
                    Text("Clear", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun FilterBar(
    dateFilter: DateRangeFilter,
    typeFilter: AlarmTypeFilter,
    dismissalFilter: DismissalFilter,
    onDateChange: (DateRangeFilter) -> Unit,
    onTypeChange: (AlarmTypeFilter) -> Unit,
    onDismissalChange: (DismissalFilter) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DateRangeFilter.entries.forEach { option ->
                FilterChip(
                    selected = dateFilter == option,
                    onClick = { onDateChange(option) },
                    label = { Text(option.label) },
                )
            }
        }
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AlarmTypeFilter.entries.forEach { option ->
                FilterChip(
                    selected = typeFilter == option,
                    onClick = { onTypeChange(option) },
                    label = { Text(option.label) },
                )
            }
            DismissalFilter.entries.filter { it != DismissalFilter.ALL }.forEach { option ->
                FilterChip(
                    selected = dismissalFilter == option,
                    onClick = {
                        onDismissalChange(
                            if (dismissalFilter == option) DismissalFilter.ALL else option,
                        )
                    },
                    label = { Text(option.label) },
                )
            }
        }
    }
}

@Composable
private fun OverviewTab(summary: AlarmStatsSummary) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors =
                CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(20.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "Wake-up Efficiency Score",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Text(
                        text = "${summary.totalSessions} alarm sessions analyzed",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f),
                    )
                }
                Text(
                    text = "${summary.efficiencyScore}/100",
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StatKpiCard(
                title = "Light Auto-Silence",
                value = "${summary.autoLightRatePercent}%",
                subtitle = "${summary.autoLightCount} auto / ${summary.manualCount} manual",
                modifier = Modifier.weight(1f),
            )
            StatKpiCard(
                title = "Avg Reaction",
                value = "${summary.avgReactionSeconds}s",
                subtitle = "Fast ${summary.fastestReactionSeconds}s · Slow ${summary.slowestReactionSeconds}s",
                modifier = Modifier.weight(1f),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StatKpiCard(
                title = "Wake Streak",
                value = "${summary.currentStreakDays}d",
                subtitle = "Best streak: ${summary.bestStreakDays} days",
                modifier = Modifier.weight(1f),
            )
            StatKpiCard(
                title = "Dark Relapses",
                value = "${summary.totalRetriggers}",
                subtitle = "${summary.relapseRatePercent}% sessions re-rang",
                modifier = Modifier.weight(1f),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StatKpiCard(
                title = "Average Lux",
                value = "${summary.avgLux} lx",
                subtitle = "Last wake: ${summary.lastLux} lx",
                modifier = Modifier.weight(1f),
            )
            StatKpiCard(
                title = "Total Alarms",
                value = "${summary.totalSessions}",
                subtitle = "In selected filter",
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun StatKpiCard(
    title: String,
    value: String,
    subtitle: String,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = value,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            )
        }
    }
}

@Composable
private fun TimelineTab(events: List<AlarmStatEvent>) {
    if (events.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text(
                text = "No alarm sessions match the current filters.",
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        return
    }

    val ordered = remember(events) { events.sortedBy { it.startedAtMillis } }
    val dateFmt = remember { SimpleDateFormat("MMM dd, HH:mm", Locale.getDefault()) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "timeline-chart") { TimelineChartCard(ordered) }

        items(events, key = { it.id }) { event ->
            val isAuto = event.dismissalMethod == AlarmStatEvent.METHOD_AUTO_LIGHT
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors =
                    CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    ),
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = dateFmt.format(Date(event.startedAtMillis)),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = if (isAuto) "Auto Light" else "Manual",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isAuto) Color(0xFF10B981) else Color(0xFFF59E0B),
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = event.alarmLabel.ifBlank { "Alarm #${event.alarmId}" },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text =
                            "Reaction: ${event.reactionSeconds}s · Lux: ${event.luxAtSilence.toInt()} lx · Re-triggers: ${event.retriggerCount}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                    )
                }
            }
        }
    }
}

@Composable
private fun TimelineChartCard(ordered: List<AlarmStatEvent>) {
    val barColor = Color(0xFF6366F1)
    val luxColor = Color(0xFF10B981)
    val relapseColor = Color(0xFFEF4444)
    val gridColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.18f)

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Reaction Time & Light Timeline",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                LegendDot(color = barColor, label = "Reaction (s)")
                LegendDot(color = luxColor, label = "Lux")
                LegendDot(color = relapseColor, label = "Re-triggered")
            }
            Spacer(modifier = Modifier.height(12.dp))

            val maxReaction = (ordered.maxOfOrNull { it.reactionSeconds } ?: 1).coerceAtLeast(10)
            val maxLux = (ordered.maxOfOrNull { it.luxAtSilence.toInt() } ?: 50).coerceAtLeast(50)

            Canvas(modifier = Modifier.fillMaxWidth().height(180.dp)) {
                val w = size.width
                val h = size.height
                val bottomPad = 16f
                val chartH = h - bottomPad

                // Horizontal grid lines
                for (i in 0..3) {
                    val y = chartH * (i / 3f)
                    drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1.5f)
                }

                val count = ordered.size
                val slotW = w / count.coerceAtLeast(1)
                val barW = (slotW * 0.45f).coerceIn(6f, 36f)
                val luxPath = Path()

                ordered.forEachIndexed { idx, event ->
                    val centerX = slotW * idx + slotW / 2f
                    val barRatio = (event.reactionSeconds.toFloat() / maxReaction).coerceIn(0f, 1f)
                    val barH = barRatio * chartH
                    drawRect(
                        color = barColor.copy(alpha = 0.75f),
                        topLeft = Offset(centerX - barW / 2f, chartH - barH),
                        size = Size(barW, barH),
                    )

                    val luxRatio = (event.luxAtSilence / maxLux).coerceIn(0f, 1f)
                    val luxY = chartH - (luxRatio * chartH)
                    if (idx == 0) luxPath.moveTo(centerX, luxY) else luxPath.lineTo(centerX, luxY)
                    drawCircle(color = luxColor, radius = 6f, center = Offset(centerX, luxY))

                    if (event.retriggerCount > 0) {
                        drawCircle(
                            color = relapseColor,
                            radius = 6f,
                            center = Offset(centerX, chartH - barH - 8f),
                        )
                    }
                }

                if (ordered.size > 1) {
                    drawPath(
                        path = luxPath,
                        color = luxColor,
                        style = Stroke(width = 4f, cap = StrokeCap.Round),
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Peak reaction: ${maxReaction}s · Peak light: ${maxLux} lx",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            )
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(10.dp).background(color, CircleShape))
        Spacer(modifier = Modifier.width(6.dp))
        Text(text = label, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun InsightsTab(
    events: List<AlarmStatEvent>,
    insightsEnabled: Boolean,
    bedtimeHour: Int,
    bedtimeMinute: Int,
    targetSleepHours: Float,
) {
    if (!insightsEnabled) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text(
                text =
                    "Sleep & Wake Consistency Insights are turned off. Enable them in Settings → Sleep & Wake Consistency.",
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        return
    }

    val buckets = remember(events) { StatsCalculator.computeWeeklyWakeWindows(events) }
    val bestBucket =
        remember(buckets) {
            buckets.maxByOrNull { it.avgLux - (it.avgReactionSeconds * 2) }
        }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors =
                CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Weekly Best Wake Window",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                if (bestBucket != null) {
                    Text(
                        text =
                            "${bestBucket.hourLabel} · Avg ${bestBucket.avgLux} lx · ${bestBucket.avgReactionSeconds}s reaction",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                } else {
                    Text(
                        text = "Complete alarms this week to discover your brightest wake window.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                    )
                }
                Text(
                    text =
                        String.format(
                            Locale.US,
                            "Bedtime goal: %02d:%02d · Sleep target: %.0fh",
                            bedtimeHour,
                            bedtimeMinute,
                            targetSleepHours,
                        ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f),
                )
            }
        }

        if (buckets.isNotEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors =
                    CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Alarm Hour vs. Actual Wake-Up Lux (7 Days)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    val maxLux = buckets.maxOf { it.avgLux }.coerceAtLeast(50)
                    val barColor = Color(0xFF10B981)
                    val gridColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.2f)

                    Canvas(modifier = Modifier.fillMaxWidth().height(160.dp)) {
                        val w = size.width
                        val h = size.height
                        for (i in 0..3) {
                            val y = h * (i / 3f)
                            drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1.5f)
                        }
                        val slotW = w / buckets.size
                        val barW = (slotW * 0.5f).coerceIn(10f, 44f)
                        buckets.forEachIndexed { idx, bucket ->
                            val centerX = slotW * idx + slotW / 2f
                            val barH = (bucket.avgLux.toFloat() / maxLux).coerceIn(0f, 1f) * h
                            drawRect(
                                color = barColor,
                                topLeft = Offset(centerX - barW / 2f, h - barH),
                                size = Size(barW, barH),
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        buckets.forEach { b ->
                            Text(
                                text = "${b.hourLabel}\n${b.avgLux}lx",
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExportTab(events: List<AlarmStatEvent>, summary: AlarmStatsSummary) {
    val context = LocalContext.current
    var lastExportedPath by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Excel Report (.xlsx) with Embedded Chart",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text =
                        "Exports ${events.size} filtered alarm sessions with reaction times, lux levels, re-triggers, and an embedded Wake-up Timeline column chart.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                )
                Text(
                    text = "Current Efficiency Score: ${summary.efficiencyScore}/100",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        Button(
            onClick = {
                try {
                    val file = ExcelExporter.exportStatsToXlsx(context, events)
                    lastExportedPath = file.absolutePath
                    val uri =
                        FileProvider.getUriForFile(
                            context,
                            "${context.packageName}.fileprovider",
                            file,
                        )
                    val shareIntent =
                        Intent(Intent.ACTION_SEND).apply {
                            type =
                                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                    context.startActivity(
                        Intent.createChooser(shareIntent, "Export Lux Alarm Excel Report"),
                    )
                } catch (e: Exception) {
                    Toast.makeText(
                            context,
                            "Export failed: ${e.message}",
                            Toast.LENGTH_LONG,
                        )
                        .show()
                }
            },
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) {
            Text("Export Excel (.xlsx) with Graph")
        }

        lastExportedPath?.let { path ->
            Text(
                text = "Saved to: $path",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
