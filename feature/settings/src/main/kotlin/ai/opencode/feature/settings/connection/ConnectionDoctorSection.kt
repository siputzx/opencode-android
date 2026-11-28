package ai.opencode.feature.settings.connection

import ai.opencode.core.dependencies.dependency
import ai.opencode.core.ui.OpenCodeTextStyles
import ai.opencode.core.ui.OpenCodeTheme
import ai.opencode.feature.settings.SettingsButtonRow
import ai.opencode.feature.settings.SettingsDivider
import ai.opencode.feature.settings.SettingsRowFrame
import ai.opencode.feature.settings.SettingsSection
import ai.opencode.feature.settings.SettingsTint
import ai.opencode.feature.settings.SettingsValueRow
import ai.opencode.feature.settings.SettingsText
import ai.opencode.server.OpenCodeServer
import ai.opencode.server.live.OpenCodeConnectionDoctor
import ai.opencode.server.model.OpenCodeConnectionCheck
import ai.opencode.server.model.OpenCodeConnectionReport
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * Settings › Server › Connection: what network the phone is on, whether Tailscale is active, and a
 * staged DNS/TCP/TLS/API probe. Plain HTTP on a LAN or tailnet stays allowed; public hosts need
 * HTTPS.
 */
@Composable
internal fun ConnectionDoctorSection(server: OpenCodeServer) {
    val context = LocalContext.current
    val tailscale = rememberTailscaleStatus()
    val doctor = remember { dependency(OpenCodeConnectionDoctor) }
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var report by remember(server.persistenceID) { mutableStateOf<OpenCodeConnectionReport?>(null) }

    SettingsSection(header = "Network & Diagnostics") {
        SettingsValueRow("Address", server.host)
        SettingsDivider()
        SettingsValueRow(
            "Network",
            when {
                tailscale.active -> "Tailscale"
                tailscale.vpnActive -> "VPN"
                else -> "Direct"
            },
        )
        SettingsDivider()
        SettingsValueRow(
            "Tailscale",
            when {
                tailscale.tailnetAddress != null -> tailscale.tailnetAddress
                tailscale.installed -> "Installed · VPN off"
                else -> "Not detected"
            },
        )
        if (tailscale.installed && !tailscale.active) {
            SettingsDivider()
            SettingsButtonRow("Open Tailscale", onClick = { openTailscale(context) })
        }
        SettingsDivider()
        SettingsButtonRow(
            if (checking) "Testing…" else "Test Connection",
            onClick = {
                if (checking) return@SettingsButtonRow
                checking = true
                error = null
                scope.launch {
                    try {
                        report = doctor.check(server)
                    } catch (failure: Exception) {
                        error = failure.message ?: "The test couldn’t run."
                    } finally {
                        checking = false
                    }
                }
            },
            enabled = !checking,
        )
        error?.let { message ->
            SettingsDivider()
            SettingsRowFrame {
                Text(message, style = OpenCodeTextStyles.subheadline, color = SettingsTint.Red.color(), modifier = Modifier.weight(1f))
            }
        }
    }

    report?.let { data ->
        SettingsSection(
            header = "Last Test",
            footer = footerText(
                buildString {
                    append(data.url)
                    if (data.version != null) append(" · OpenCode ").append(data.version)
                    if (data.addresses.isNotEmpty()) append("\n").append(data.addresses.joinToString(", "))
                },
            ),
        ) {
            data.checks.forEachIndexed { index, check ->
                ConnectionCheckRow(check)
                if (index != data.checks.lastIndex) SettingsDivider()
            }
        }
    }
}

@Composable
private fun ConnectionCheckRow(check: OpenCodeConnectionCheck) {
    val color = when (check.status) {
        OpenCodeConnectionCheck.Status.ok -> SettingsTint.Green.color()
        OpenCodeConnectionCheck.Status.failed -> SettingsTint.Red.color()
        OpenCodeConnectionCheck.Status.skipped -> OpenCodeTheme.colors.tertiaryText
    }
    SettingsRowFrame(Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(check.label, style = SettingsText.title, color = OpenCodeTheme.colors.text)
                Spacer(Modifier.weight(1f))
                Text(
                    when (check.status) {
                        OpenCodeConnectionCheck.Status.ok -> "OK"
                        OpenCodeConnectionCheck.Status.failed -> "Failed"
                        OpenCodeConnectionCheck.Status.skipped -> "Skipped"
                    },
                    style = SettingsText.title.copy(fontWeight = FontWeight.SemiBold),
                    color = color,
                )
                check.millis?.let { millis ->
                    Text(" · ${millis}ms", style = OpenCodeTextStyles.subheadline, color = OpenCodeTheme.colors.secondaryText)
                }
            }
            Text(check.detail, style = OpenCodeTextStyles.footnote, color = OpenCodeTheme.colors.secondaryText, maxLines = 5)
        }
    }
}

@Composable
private fun footerText(text: String): @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit =
    { ai.opencode.feature.settings.SettingsFooterText(text) }
