package ai.opencode.feature.settings

import ai.opencode.core.dependencies.dependency
import ai.opencode.core.store.observe
import ai.opencode.core.ui.OpenCodeContentUnavailable
import ai.opencode.core.ui.OpenCodeTextStyles
import ai.opencode.core.ui.OpenCodeTheme
import ai.opencode.core.ui.SFSymbol
import ai.opencode.server.OpenCodeServer
import ai.opencode.server.live.OpenCodeInsightsClient
import ai.opencode.server.model.OpenCodeSessionStats
import ai.opencode.server.model.OpenCodeUsageLimits
import ai.opencode.server.model.OpenCodeUsageMeter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.days

/**
 * Settings › Usage: the server's own session stats and provider limits. Read on open and when the
 * range changes; a read failure never hides the last good numbers.
 */
@Composable
fun UsageSettingsView(store: SettingsStore) {
    val server by store.observe { it.server }
    val current = server
    if (current == null) {
        SettingsPageScaffold(title = "Usage", store = store) {}
        return
    }
    val client = remember { dependency(OpenCodeInsightsClient) }
    var range by rememberSaveable { mutableIntStateOf(30) }
    var retry by remember { mutableIntStateOf(0) }
    var stats by remember(current) { mutableStateOf<OpenCodeSessionStats?>(null) }
    var limits by remember(current) { mutableStateOf<OpenCodeUsageLimits?>(null) }
    var loading by remember(current) { mutableStateOf(true) }
    var error by remember(current) { mutableStateOf<String?>(null) }
    LaunchedEffect(current, range, retry) {
        loading = true
        error = null
        try {
            val to = System.currentTimeMillis()
            val from = if (range == 0) null else to - range.days.inWholeMilliseconds
            stats = client.sessionStats(current, from = from, to = to)
            limits = runCatching { client.usageLimits(current) }.getOrNull()
        } catch (failure: Exception) {
            error = failure.message ?: "Couldn’t load usage."
        } finally {
            loading = false
        }
    }

    SettingsPageScaffold(title = "Usage", store = store) {
        item(key = "range") {
            SettingsSection(header = "Period") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(7 to "7d", 30 to "30d", 90 to "90d", 0 to "All").forEach { (days, label) ->
                        UsageChoice(label, selected = range == days, onClick = { range = days }, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
        if (loading && stats == null) {
            item(key = "loading") {
                Box(Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                }
            }
        }
        error?.let { message ->
            item(key = "error") {
                OpenCodeContentUnavailable(
                    symbol = SFSymbol.ExclamationmarkTriangle,
                    title = "Couldn’t Load Usage",
                    description = message,
                    action = "Try Again",
                    onAction = { retry++ },
                    modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
                )
            }
        }
        stats?.let { data ->
            item(key = "overview") {
                SettingsSection(header = "Overview") {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        UsageMetric("Sessions", formatCount(data.sessions), Modifier.weight(1f))
                        UsageMetric("Prompts", formatCount(data.prompts), Modifier.weight(1f))
                        UsageMetric("Steps", formatCount(data.steps), Modifier.weight(1f))
                    }
                    SettingsDivider()
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        UsageMetric("Tokens", formatCompact(data.tokens.total), Modifier.weight(1f))
                        UsageMetric("Cost", formatUSD(data.cost), Modifier.weight(1f))
                        UsageMetric("Active days", formatCount(data.activeDays), Modifier.weight(1f))
                    }
                    SettingsDivider()
                    SettingsValueRow("Streak", plural(data.streak, "day"))
                    data.toolCalls?.let {
                        SettingsDivider()
                        SettingsValueRow("Tool calls", "${formatCount(it)} · ${formatCount(data.toolSucceeded ?: 0)} ok · ${formatCount(data.toolFailed ?: 0)} failed")
                    }
                }
            }
            item(key = "activity") {
                SettingsSection(header = "Activity", footer = footerText("Steps per day, in ${ZoneId.systemDefault().id}.")) {
                    UsageActivity(data)
                }
            }
            if (data.models.isNotEmpty()) {
                item(key = "models") {
                    SettingsSection(header = "Models") {
                        data.models.forEachIndexed { index, model ->
                            SettingsRowFrame(Modifier.semantics(mergeDescendants = true) {}) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(model.model.id, style = SettingsText.title, color = OpenCodeTheme.colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${model.model.providerID} · ${formatCount(model.steps)} steps · ${formatCompact(model.tokens.total)} tokens",
                                        style = OpenCodeTextStyles.subheadline,
                                        color = OpenCodeTheme.colors.secondaryText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Text(formatUSD(model.cost), style = SettingsText.title.copy(fontFeatureSettings = "tnum"), color = OpenCodeTheme.colors.secondaryText)
                            }
                            if (index != data.models.lastIndex) SettingsDivider(inset = true)
                        }
                    }
                }
            }
        }
        limits?.let { data ->
            item(key = "limits") {
                SettingsSection(header = "Limits", footer = footerText(data.workspaceName ?: data.workspaceID)) {
                    data.go?.let { go ->
                        UsageMeterRow("Rolling", go.rolling)
                        SettingsDivider()
                        UsageMeterRow("Weekly", go.weekly)
                        SettingsDivider()
                        UsageMeterRow("Monthly", go.monthly)
                    }
                    data.budgets.forEach { budget ->
                        if (data.go != null || budget != data.budgets.first()) SettingsDivider()
                        SettingsRowFrame(Modifier.semantics(mergeDescendants = true) {}) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(budget.id.ifBlank { "Budget" }, style = SettingsText.title, color = OpenCodeTheme.colors.text)
                                Text(
                                    "${formatUSD(budget.spent)} of ${formatUSD(budget.limit)}",
                                    style = OpenCodeTextStyles.subheadline,
                                    color = OpenCodeTheme.colors.secondaryText,
                                )
                                val fraction = if (budget.limit > 0) (budget.spent / budget.limit).coerceIn(0.0, 1.0) else 0.0
                                UsageBar(fraction.toFloat())
                            }
                        }
                    }
                    SettingsDivider()
                    SettingsButtonRow("Refresh", onClick = { retry++ })
                }
            }
        }
        if (stats != null || limits != null) {
            item(key = "refresh") {
                SettingsSection { SettingsButtonRow("Refresh", onClick = { retry++ }) }
            }
        }
    }
}

@Composable
private fun UsageChoice(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier
            .height(36.dp)
            .background(if (selected) OpenCodeTheme.colors.inlineCodeFill else OpenCodeTheme.colors.groupedCard, shape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected; contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = SettingsText.title,
            color = if (selected) OpenCodeTheme.colors.text else OpenCodeTheme.colors.secondaryText,
        )
    }
}

@Composable
private fun UsageMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(value, style = OpenCodeTextStyles.title2.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"), color = OpenCodeTheme.colors.text, maxLines = 1)
        Text(label, style = OpenCodeTextStyles.caption1, color = OpenCodeTheme.colors.secondaryText, maxLines = 1)
    }
}

@Composable
private fun UsageActivity(stats: OpenCodeSessionStats) {
    val activity = stats.activity
    if (activity.isEmpty()) {
        Text("No activity in this period.", style = SettingsText.summary, color = OpenCodeTheme.colors.secondaryText, modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp))
        return
    }
    val max = max(1, activity.maxOf { it.steps })
    Row(
        Modifier.fillMaxWidth().height(90.dp).padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        activity.forEach { day ->
            val fraction = (day.steps.toFloat() / max).coerceIn(0f, 1f)
            Box(
                Modifier.weight(1f).height((4 + 62 * fraction).dp).background(
                    OpenCodeTheme.colors.text.copy(alpha = if (day.steps == 0) 0.08f else 0.32f + 0.5f * fraction),
                    RoundedCornerShape(2.dp),
                ),
            )
        }
    }
    Text(
        "${activity.first().date} → ${activity.last().date}",
        style = OpenCodeTextStyles.caption1,
        color = OpenCodeTheme.colors.tertiaryText,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
    )
}

@Composable
private fun UsageMeterRow(label: String, meter: OpenCodeUsageMeter) {
    SettingsRowFrame(Modifier.semantics(mergeDescendants = true) {}) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(label, style = SettingsText.title, color = OpenCodeTheme.colors.text)
                Spacer(Modifier.weight(1f))
                Text(
                    "${meter.percent.roundToInt().coerceIn(0, 100)}%" + if (meter.limited) " · Limited" else "",
                    style = SettingsText.title.copy(fontFeatureSettings = "tnum"),
                    color = if (meter.limited) SettingsTint.Red.color() else OpenCodeTheme.colors.secondaryText,
                )
            }
            UsageBar((meter.percent / 100.0).toFloat())
        }
    }
}

@Composable
private fun UsageBar(fraction: Float) {
    Box(Modifier.fillMaxWidth().height(5.dp).background(OpenCodeTheme.colors.inlineCodeFill, RoundedCornerShape(3.dp))) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(5.dp).background(OpenCodeTheme.colors.text.copy(alpha = 0.65f), RoundedCornerShape(3.dp)))
    }
}

private fun formatCount(value: Int): String = NumberFormat.getIntegerInstance().format(value)
private fun formatCount(value: Long): String = NumberFormat.getIntegerInstance().format(value)

private fun formatCompact(value: Long): String = when {
    value >= 1_000_000_000 -> String.format(Locale.US, "%.1fB", value / 1_000_000_000.0)
    value >= 1_000_000 -> String.format(Locale.US, "%.1fM", value / 1_000_000.0)
    value >= 1_000 -> String.format(Locale.US, "%.1fk", value / 1_000.0)
    else -> value.toString()
}
private fun formatUSD(value: Double): String = "$" + String.format(Locale.US, "%.2f", value)
private fun plural(value: Int, noun: String) = "$value $noun" + if (value == 1) "" else "s"
