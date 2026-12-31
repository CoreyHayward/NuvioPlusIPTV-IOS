package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.uikit.LocalUIViewController
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.livetv.data.LiveTvFiles
import com.nuvio.app.features.livetv.sync.LiveTvCloudSync
import com.nuvio.app.features.livetv.sync.WireGuardAccountSync
import androidx.compose.runtime.collectAsState
import com.nuvio.app.core.ui.nuvio
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.settings_vpn_profiles_description
import nuvio.composeapp.generated.resources.settings_vpn_profiles_title
import nuvio.composeapp.generated.resources.settings_vpn_check_guide
import nuvio.composeapp.generated.resources.settings_vpn_check_ip
import nuvio.composeapp.generated.resources.settings_vpn_check_player
import nuvio.composeapp.generated.resources.settings_vpn_check_playlist
import nuvio.composeapp.generated.resources.settings_vpn_connect
import nuvio.composeapp.generated.resources.settings_vpn_direct_comparison
import nuvio.composeapp.generated.resources.settings_vpn_disconnect
import nuvio.composeapp.generated.resources.settings_vpn_import
import nuvio.composeapp.generated.resources.settings_vpn_profile_empty
import nuvio.composeapp.generated.resources.settings_vpn_profile_import_failed
import nuvio.composeapp.generated.resources.settings_vpn_profile_imported
import nuvio.composeapp.generated.resources.settings_vpn_remove
import nuvio.composeapp.generated.resources.settings_vpn_run_id_note
import nuvio.composeapp.generated.resources.settings_vpn_save_verification
import nuvio.composeapp.generated.resources.settings_vpn_validation_note
import org.jetbrains.compose.resources.stringResource
import platform.Foundation.NSFileManager
import platform.Foundation.NSString
import platform.Foundation.NSUUID
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.stringWithContentsOfFile
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIPasteboard
import platform.UIKit.UIDocumentPickerMode
import platform.UIKit.UIDocumentPickerViewController
import platform.darwin.NSObject
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSURL

@Composable
internal actual fun PlatformVpnProfilesRow(isTablet: Boolean) {
    var showSettings by remember { mutableStateOf(false) }
    SettingsGroupDivider(isTablet = isTablet)
    SettingsNavigationRow(
        title = stringResource(Res.string.settings_vpn_profiles_title),
        description = stringResource(Res.string.settings_vpn_profiles_description),
        icon = Icons.Default.VpnKey,
        isTablet = isTablet,
        onClick = { showSettings = true },
    )
    if (showSettings) {
        IosWireGuardSettingsDialog(onDismiss = { showSettings = false })
    }
}

@Serializable
private data class ProfileRows(val profiles: List<ProfileRow> = emptyList(), val selectedId: String? = null)

@Serializable
private data class ProfileRow(val id: String, val name: String, val kind: String, val editable: Boolean)

@Serializable
private data class WireGuardSnapshot(
    val protectionRequested: Boolean = false,
    val proxyChallenges: Long = 0,
    val openVPN: Boolean = false,
    val packetTuning: Boolean = true,
    val packetReport: String = "",
    val coreTunWriteErrors: Long = 0,
    val coreTunReadErrors: Long = 0,
    val proxyAccepted: Long = 0,
    val upstream407: Long = 0,
    val status: String = "disconnected",
    val detail: String = "",
    val profileName: String = "",
    val profileId: String = "",
    val mode: String = "OFF",
    val personal: Boolean = false,
    val lan: Boolean = false,
    val user: Int = 1,
    val received: Long = 0,
    val sent: Long = 0,
)

@Serializable
private data class WireGuardVerificationSettings(
    val ipEchoUrl: String = "https://api.ipify.org",
    val expectedIp: String = "",
    val syntheticOrigin: String = "",
    val playlistUrl: String = "",
    val guideUrl: String = "",
    val playerUrl: String = "",
    val directComparison: Boolean = false,
)

private val settingsJson = Json { ignoreUnknownKeys = true }

@Composable
private fun IosWireGuardSettingsDialog(onDismiss: () -> Unit) {
    val checkGuideTitle = stringResource(Res.string.settings_vpn_check_guide)
    val checkIpTitle = stringResource(Res.string.settings_vpn_check_ip)
    val checkPlayerTitle = stringResource(Res.string.settings_vpn_check_player)
    val checkPlaylistTitle = stringResource(Res.string.settings_vpn_check_playlist)
    val connectTitle = stringResource(Res.string.settings_vpn_connect)
    val directComparisonTitle = stringResource(Res.string.settings_vpn_direct_comparison)
    val disconnectTitle = stringResource(Res.string.settings_vpn_disconnect)
    val importTitle = stringResource(Res.string.settings_vpn_import)
    val emptyProfileTitle = stringResource(Res.string.settings_vpn_profile_empty)
    val importFailedMessage = stringResource(Res.string.settings_vpn_profile_import_failed)
    val importedMessage = stringResource(Res.string.settings_vpn_profile_imported)
    val removeTitle = stringResource(Res.string.settings_vpn_remove)
    val runIdNote = stringResource(Res.string.settings_vpn_run_id_note)
    val saveVerificationTitle = stringResource(Res.string.settings_vpn_save_verification)
    val validationNote = stringResource(Res.string.settings_vpn_validation_note)
    val bridge = remember { IosWireGuardBridgeFactory.create() }
    val users by com.nuvio.app.features.profiles.ProfileRepository.state.collectAsState()
    val cloud by LiveTvCloudSync.state.collectAsState()
    var syncEnabled by remember { mutableStateOf(LiveTvCloudSync.vpnSyncEnabled()) }
    var syncAllowed by remember { mutableStateOf(false) }
    fun profilesChanged() {
        if (LiveTvCloudSync.vpnSyncEnabled()) LiveTvCloudSync.syncNow()
    }
    var snapshot by remember { mutableStateOf(WireGuardSnapshot()) }
    var profiles by remember { mutableStateOf(ProfileRows()) }
    var importMessage by remember { mutableStateOf("") }
    var showRouteChecks by remember { mutableStateOf(false) }
    var showDiagnostics by remember { mutableStateOf(false) }
    var speedRunning by remember { mutableStateOf(false) }
    var speedResult by remember { mutableStateOf("") }
    var resultMessage by remember { mutableStateOf("") }
    var runId by remember { mutableStateOf("") }
    var verification by remember { mutableStateOf(WireGuardVerificationSettings()) }
    var playerCheckStatus by remember { mutableStateOf("idle") }
    val scope = rememberCoroutineScope()
    var pendingOpen by remember { mutableStateOf<Pair<String, String>?>(null) }
    var editing by remember { mutableStateOf<String?>(null) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    fun clearLogin() {
        editing = null
        pendingOpen = null
        username = ""
        password = ""
    }
    fun configure(option: String, enabled: Boolean) {
        bridge?.configure(option, enabled)
        if (option != "lan") profilesChanged()
    }
    LaunchedEffect(snapshot.user) { clearLogin() }
    LaunchedEffect(snapshot.profileId, snapshot.protectionRequested) {
        runId = ""
        resultMessage = ""
    }
    LaunchedEffect(snapshot.profileId, snapshot.status) {
        if (snapshot.status != "connected") speedResult = ""
    }
    val importProfile = rememberIosWireGuardProfileImporter { name, contents, failure ->
        clearLogin()
        if (name == null || contents == null || bridge == null) {
            importMessage = failure.orEmpty()
        } else if (name.endsWith(".ovpn", ignoreCase = true) && bridge.openVpnAuth(contents) == 2) {
            importMessage = ""
            pendingOpen = name to contents
        } else if (bridge.importProfile(name, contents, "", "")) {
            profilesChanged()
            importMessage = importedMessage
        } else {
            importMessage = importFailedMessage
        }
    }

    LaunchedEffect(bridge) {
        if (bridge != null) {
            verification = runCatching {
                settingsJson.decodeFromString<WireGuardVerificationSettings>(bridge.verificationSettingsJson())
            }.getOrDefault(WireGuardVerificationSettings())
        }
        while (isActive) {
            if (bridge != null) {
                snapshot = runCatching { settingsJson.decodeFromString<WireGuardSnapshot>(bridge.snapshotJson()) }
                    .getOrDefault(WireGuardSnapshot())
                profiles = runCatching { settingsJson.decodeFromString<ProfileRows>(bridge.profilesJson()) }
                    .getOrDefault(ProfileRows())
                playerCheckStatus = bridge.playerCheckStatus()
                syncEnabled = LiveTvCloudSync.vpnSyncEnabled()
                syncAllowed = LiveTvCloudSync.state.value.enabled && WireGuardAccountSync.allowed()
            }
            delay(1_000)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.96f).fillMaxHeight(0.92f).widthIn(max = 680.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.nuvio.colors.background,
        ) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "In-app VPN",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.nuvio.colors.textPrimary,
                        fontWeight = FontWeight.SemiBold,
                    )
                    TextButton(onClick = onDismiss) { Text("Close") }
                }
                val statusLabel = when {
                    snapshot.status == "disconnected" && snapshot.protectionRequested -> "Protection paused"
                    else -> snapshot.status.replaceFirstChar { it.uppercase() }
                }
                Text(
                    text = "${statusLabel}${snapshot.profileName.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()}",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.nuvio.colors.textPrimary,
                    fontWeight = FontWeight.Medium,
                )
                if (snapshot.detail.isNotBlank()) Text(snapshot.detail, color = MaterialTheme.nuvio.colors.textMuted)
                if (snapshot.status == "connected") {
                    Text("Received ${vpnSize(snapshot.received)}   ·   Sent ${vpnSize(snapshot.sent)}",
                        color = MaterialTheme.nuvio.colors.textMuted)
                }
                Button(
                    modifier = Modifier.fillMaxWidth(),
                    enabled = bridge != null && (snapshot.protectionRequested || profiles.selectedId != null),
                    onClick = { if (snapshot.protectionRequested) bridge?.disconnect() else bridge?.connect() },
                ) { Text(if (snapshot.protectionRequested) disconnectTitle else connectTitle) }

                HorizontalDivider()
                Text("Protection", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.nuvio.colors.textPrimary)
                val userLabel = users.activeProfile?.name ?: "Profile ${snapshot.user}"
                val scopeLabel = if (snapshot.personal) userLabel else "All profiles without an override"
                val modeLabel = when (snapshot.mode) {
                    "HTTP_ONLY" -> "HTTP only"
                    "HTTP_HTTPS" -> "HTTP + HTTPS"
                    else -> "Manual"
                }
                if (snapshot.protectionRequested) {
                    Text("$scopeLabel · $modeLabel" + if (snapshot.lan) " · LAN allowed" else "",
                        color = MaterialTheme.nuvio.colors.textPrimary)
                    if (snapshot.mode == "HTTP_ONLY") Text("HTTPS uses your normal connection.", color = MaterialTheme.nuvio.colors.textMuted)
                    Text("Disconnect before changing protection or the active profile.", color = MaterialTheme.nuvio.colors.textMuted)
                } else {
                    SettingsSwitchRow(
                        title = "Use separate settings for $userLabel",
                        description = if (snapshot.personal) "Turn off to return to shared settings." else "Changes apply to all profiles using shared settings.",
                        checked = snapshot.personal, isTablet = false,
                        onCheckedChange = { configure("personal", it) },
                    )
                    Text("Automatic protection", color = MaterialTheme.nuvio.colors.textPrimary)
                    listOf("OFF" to "Off · connect manually", "HTTP_ONLY" to "HTTP only",
                        "HTTP_HTTPS" to "HTTP + HTTPS").forEach { (mode, label) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = snapshot.mode == mode, enabled = mode == "OFF" || profiles.selectedId != null,
                                onClick = { configure(mode, true) })
                            Text(label, color = MaterialTheme.nuvio.colors.textPrimary)
                        }
                    }
                    Text("Automatic modes connect now and when Nuvio returns to the foreground. HTTP only sends HTTPS directly.",
                        color = MaterialTheme.nuvio.colors.textMuted)
                    SettingsSwitchRow(
                        title = "Allow local network",
                        description = "Reach private IP addresses on this Wi-Fi or Ethernet network directly. Device only.",
                        checked = snapshot.lan, isTablet = false, onCheckedChange = { configure("lan", it) },
                    )
                }
                HorizontalDivider()
                Text("Saved profiles", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.nuvio.colors.textPrimary)
                if (profiles.profiles.isEmpty()) {
                    Text(emptyProfileTitle, color = MaterialTheme.nuvio.colors.textMuted)
                }
                profiles.profiles.forEach { profile ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(
                            enabled = !snapshot.protectionRequested,
                            selected = profile.id == profiles.selectedId,
                            onClick = {
                                bridge?.selectProfile(profile.id)
                                profilesChanged()
                            },
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(profile.name, color = MaterialTheme.nuvio.colors.textPrimary)
                            Text(profile.kind, color = MaterialTheme.nuvio.colors.textMuted)
                            if (profile.editable) TextButton(
                                enabled = !snapshot.protectionRequested || profile.id != profiles.selectedId,
                                onClick = {
                                    clearLogin()
                                    editing = profile.id
                                    pendingOpen = profile.name to ""
                                },
                            ) { Text("Edit login") }
                        }
                        TextButton(
                            enabled = !snapshot.protectionRequested || profile.id != profiles.selectedId,
                            onClick = {
                                bridge?.removeProfile(profile.id)
                                LiveTvCloudSync.wireGuardRemoved(profile.id)
                                profilesChanged()
                            },
                        ) { Text(removeTitle) }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = importProfile) { Text(importTitle) }
                    pendingOpen?.let { (file, config) ->
                        Text("OpenVPN login for $file", color = MaterialTheme.nuvio.colors.textPrimary)
                        Text("Saved in Keychain and shared with your account if VPN sync is on.", color = MaterialTheme.nuvio.colors.textMuted)
                        OutlinedTextField(
                            value = username, onValueChange = { username = it }, singleLine = true,
                            label = { Text("Username") }, modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = password, onValueChange = { password = it }, singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            label = { Text("Password") }, modifier = Modifier.fillMaxWidth(),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                enabled = username.isNotBlank() && password.isNotEmpty(),
                                onClick = {
                                    importMessage = if ((editing?.let { bridge?.editLogin(it, username, password) }
                                            ?: bridge?.importProfile(file, config, username, password)) == true) {
                                        profilesChanged()
                                        if (editing != null) "Login updated." else importedMessage
                                    } else if (editing != null) "Could not update the saved login." else importFailedMessage
                                    clearLogin()
                                },
                            ) { Text(if (editing == null) "Save profile" else "Update login") }
                            TextButton(onClick = { clearLogin() }) { Text("Cancel") }
                        }
                    }
                }
                if (importMessage.isNotBlank()) Text(importMessage, color = MaterialTheme.nuvio.colors.textMuted)
                HorizontalDivider()
                Text("Setup Sync", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.nuvio.colors.textPrimary)
                com.nuvio.app.features.livetv.ui.VpnAccountSyncRow(isTablet = false)
                if (syncEnabled && syncAllowed) {
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !cloud.busy,
                        onClick = { LiveTvCloudSync.syncNow() },
                    ) { Text(if (cloud.busy) "Syncing…" else "Sync now") }
                    cloud.message?.let { Text(it, color = MaterialTheme.nuvio.colors.textMuted) }
                }
                HorizontalDivider()
                TextButton(onClick = { showDiagnostics = !showDiagnostics }) {
                    Text(if (showDiagnostics) "Hide diagnostics" else "IP check and diagnostics")
                }
                if (showDiagnostics) {
                    Text(validationNote, color = MaterialTheme.nuvio.colors.textMuted)
                    if (snapshot.status == "connected" && showRouteChecks) {
                        Text(
                            "Local proxy · ${snapshot.proxyAccepted} accepted · ${snapshot.proxyChallenges} auth challenges · ${snapshot.upstream407} upstream HTTP 407s",
                            color = MaterialTheme.nuvio.colors.textMuted,
                        )
                    }
                    Text("VPN performance test", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.nuvio.colors.textPrimary)
                    if (snapshot.openVPN) {
                        SettingsSwitchRow(
                            title = "Larger OpenVPN packet buffers",
                            description = "Experimental, device-only setting. Reconnect after changing it. Off reproduces the original buffers.",
                            checked = snapshot.packetTuning,
                            enabled = !speedRunning && bridge != null,
                            isTablet = false,
                            onCheckedChange = { enabled ->
                                bridge?.setPacketTuning(enabled)
                                snapshot = snapshot.copy(packetTuning = enabled)
                                speedResult = ""
                            },
                        )
                        if (snapshot.packetReport.isNotEmpty()) {
                            Text(snapshot.packetReport, color = MaterialTheme.nuvio.colors.textMuted)
                            Text(
                                "OpenVPN core TUN write/read errors: ${snapshot.coreTunWriteErrors}/${snapshot.coreTunReadErrors}",
                                color = MaterialTheme.nuvio.colors.textMuted,
                            )
                        }
                    }
                    Text("Stop playback before testing. Measures one HTTPS download through the VPN only (up to 16 MiB / 15 seconds).", color = MaterialTheme.nuvio.colors.textMuted)
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = bridge != null && snapshot.status == "connected" && !speedRunning,
                        onClick = {
                            speedRunning = true
                            speedResult = ""
                            scope.launch {
                                try {
                                    speedResult = withContext(Dispatchers.Default) {
                                        bridge?.runThroughputTest() ?: "Speed test unavailable"
                                    }
                                } finally {
                                    speedRunning = false
                                }
                            }
                        },
                    ) { Text(if (speedRunning) "Testing VPN speed…" else "Test VPN download speed") }
                    if (speedResult.isNotEmpty()) Text(speedResult, color = MaterialTheme.nuvio.colors.textPrimary)
                    if (snapshot.packetReport.isNotEmpty() || speedResult.isNotEmpty()) {
                        TextButton(onClick = {
                            UIPasteboard.generalPasteboard.string = buildString {
                                appendLine("VPN performance test (build 255)")
                                appendLine(if (snapshot.openVPN) "OpenVPN" else "WireGuard")
                                if (snapshot.packetReport.isNotEmpty()) {
                                    appendLine(snapshot.packetReport)
                                    appendLine("OpenVPN core TUN write/read errors: ${snapshot.coreTunWriteErrors}/${snapshot.coreTunReadErrors}")
                                }
                                if (speedResult.isNotEmpty()) appendLine(speedResult)
                            }
                        }) { Text("Copy performance report") }
                    }
                    HorizontalDivider()
                    Text("VPN IP check", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.nuvio.colors.textPrimary)
                    OutlinedTextField(
                        value = verification.ipEchoUrl,
                        onValueChange = { verification = verification.copy(ipEchoUrl = it) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("HTTPS IP echo endpoint") },
                        singleLine = true,
                    )
                    if (verification.ipEchoUrl != WireGuardVerificationSettings().ipEchoUrl) {
                        TextButton(onClick = {
                            verification = verification.copy(ipEchoUrl = WireGuardVerificationSettings().ipEchoUrl, expectedIp = "")
                            runId = ""
                            resultMessage = "Default IP service restored. Save or run the check to keep it."
                        }) { Text("Restore default IP service") }
                    }
                    OutlinedTextField(
                        value = verification.expectedIp,
                        onValueChange = { verification = verification.copy(expectedIp = it) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Expected VPN IP (optional)") },
                        singleLine = true,
                    )
                    SettingsSwitchRow(
                        title = directComparisonTitle,
                        description = "Off by default. When enabled, the check makes one separate request outside Nuvio's VPN proxy.",
                        checked = verification.directComparison,
                        isTablet = false,
                        onCheckedChange = { verification = verification.copy(directComparison = it) },
                    )

                    HorizontalDivider()
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = {
                            bridge?.saveVerificationSettings(
                                verification.ipEchoUrl, verification.expectedIp, verification.syntheticOrigin,
                                verification.playlistUrl, verification.guideUrl, verification.playerUrl, verification.directComparison,
                            )
                            resultMessage = "Verification settings saved."
                        }) { Text(saveVerificationTitle) }
                        Button(modifier = Modifier.fillMaxWidth(), enabled = bridge != null && snapshot.status == "connected", onClick = {
                            val id = NSUUID().UUIDString.lowercase()
                            runId = id
                            bridge?.saveVerificationSettings(
                                verification.ipEchoUrl, verification.expectedIp, verification.syntheticOrigin,
                                verification.playlistUrl, verification.guideUrl, verification.playerUrl, verification.directComparison,
                            )
                            val endpoint = tagRunId(verification.ipEchoUrl, verification.syntheticOrigin, id, requireOrigin = false)
                            if (endpoint == null) {
                                resultMessage = "The IP echo URL or synthetic origin is invalid."
                                return@Button
                            }
                            val requested = verification
                            resultMessage = "Checking the VPN tunnel…"
                            scope.launch {
                                val tunnelIp = withContext(Dispatchers.Default) { bridge?.checkEgress(endpoint) ?: "unavailable" }
                                if (runId != id) return@launch
                                if (tunnelIp == "unavailable" || tunnelIp.startsWith("error:")) {
                                    val reason = tunnelIp.removePrefix("error:")
                                    resultMessage = when (reason) {
                                        "timeout" -> "The IP service timed out. Retry or choose another HTTPS IP service."
                                        "dns" -> "The VPN could not resolve the IP service hostname."
                                        "certificate" -> "The IP service certificate could not be verified."
                                        "format" -> "The IP service must return a plain IP address."
                                        "connect", "read" -> "Could not reach the IP service reliably through the VPN. Try another HTTPS IP service."
                                        "url" -> "Enter an HTTPS IP service URL without credentials."
                                        else -> if (reason.startsWith("http ")) "IP service returned HTTP ${reason.substringAfter(' ')}. Try another HTTPS IP service."
                                            else "VPN unavailable or changed during the IP check. Retry when connected."
                                    }
                                    return@launch
                                }
                                val expected = requested.expectedIp.trim()
                                val matches = expected.isEmpty() || bridge?.compareExpectedIp(tunnelIp, expected) == true
                                var report = "Tunnel IP: $tunnelIp${if (expected.isEmpty()) "" else if (matches) " · matches expected" else " · does not match expected"}"
                                if (requested.directComparison && verification.directComparison) {
                                    val directIp = withContext(Dispatchers.Default) { bridge?.checkDirectEgress(endpoint) ?: "unavailable" }
                                    report += " · direct: $directIp"
                                }
                                if (runId == id) resultMessage = report
                            }
                        }) { Text(checkIpTitle) }
                    }
                    TextButton(onClick = { showRouteChecks = !showRouteChecks }) {
                        Text(if (showRouteChecks) "Hide route checks" else "Advanced route checks")
                    }
                    if (showRouteChecks) {
                        Text(
                            runIdNote,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.nuvio.colors.textMuted,
                        )
                        OutlinedTextField(
                            value = verification.syntheticOrigin,
                            onValueChange = { verification = verification.copy(syntheticOrigin = it) },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Controlled HTTPS origin") },
                            singleLine = true,
                        )
                        OutlinedTextField(
                            value = verification.playlistUrl,
                            onValueChange = { verification = verification.copy(playlistUrl = it) },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Synthetic M3U URL") },
                            singleLine = true,
                        )
                        OutlinedTextField(
                            value = verification.guideUrl,
                            onValueChange = { verification = verification.copy(guideUrl = it) },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Synthetic XMLTV URL") },
                            singleLine = true,
                        )
                        OutlinedTextField(
                            value = verification.playerUrl,
                            onValueChange = { verification = verification.copy(playerUrl = it) },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Synthetic MP4 or HLS URL") },
                            singleLine = true,
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(modifier = Modifier.fillMaxWidth(), enabled = bridge != null && snapshot.status == "connected" && verification.playlistUrl.isNotBlank(), onClick = {
                                val id = NSUUID().UUIDString.lowercase()
                                runId = id
                                val url = tagRunId(verification.playlistUrl, verification.syntheticOrigin, id, requireOrigin = true)
                                if (url == null) {
                                    resultMessage = "The M3U URL must be HTTPS, match the controlled origin, and include {run_id}."
                                } else {
                                    resultMessage = "Checking M3U refresh…"
                                    scope.launch {
                                        resultMessage = if (runIosWireGuardRefreshCheck(url, playlist = true)) {
                                            "M3U refresh path passed · run $id"
                                        } else "M3U refresh path failed · run $id"
                                    }
                                }
                            }) { Text(checkPlaylistTitle) }
                            OutlinedButton(modifier = Modifier.fillMaxWidth(), enabled = bridge != null && snapshot.status == "connected" && verification.guideUrl.isNotBlank(), onClick = {
                                val id = NSUUID().UUIDString.lowercase()
                                runId = id
                                val url = tagRunId(verification.guideUrl, verification.syntheticOrigin, id, requireOrigin = true)
                                if (url == null) {
                                    resultMessage = "The XMLTV URL must be HTTPS, match the controlled origin, and include {run_id}."
                                } else {
                                    resultMessage = "Checking XMLTV refresh…"
                                    scope.launch {
                                        resultMessage = if (runIosWireGuardRefreshCheck(url, playlist = false)) {
                                            "XMLTV refresh path passed · run $id"
                                        } else "XMLTV refresh path failed · run $id"
                                    }
                                }
                            }) { Text(checkGuideTitle) }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(modifier = Modifier.fillMaxWidth(), enabled = bridge != null && snapshot.status == "connected" && verification.playerUrl.isNotBlank(), onClick = {
                                val id = NSUUID().UUIDString.lowercase()
                                runId = id
                                val url = tagRunId(verification.playerUrl, verification.syntheticOrigin, id, requireOrigin = true)
                                if (url == null) {
                                    resultMessage = "The player URL must be HTTPS, match the controlled origin, and include {run_id}."
                                } else if (bridge?.startPlayerCheck(url) == true) {
                                    resultMessage = "libmpv is checking the synthetic stream · run $id"
                                } else {
                                    resultMessage = "Connect and verify the VPN before starting the libmpv check."
                                }
                            }) { Text(checkPlayerTitle) }
                            Text("Player check: $playerCheckStatus", color = MaterialTheme.nuvio.colors.textMuted)
                        }
                    }
                    if (runId.isNotBlank()) Text("Run ID: $runId", color = MaterialTheme.nuvio.colors.textMuted)
                    if (resultMessage.isNotBlank()) Text(resultMessage, color = MaterialTheme.nuvio.colors.textPrimary)
                }
            }
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
@Composable
private fun rememberIosWireGuardProfileImporter(onResult: (String?, String?, String?) -> Unit): () -> Unit {
    val presenter = LocalUIViewController.current
    val scope = rememberCoroutineScope()
    val latestResult = rememberUpdatedState(onResult)
    val delegate = remember {
        object : NSObject(), UIDocumentPickerDelegateProtocol {
            override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
                val url = didPickDocumentsAtURLs.firstOrNull() as? NSURL ?: return
                val path = url.path ?: return
                val accessed = url.startAccessingSecurityScopedResource()
                scope.launch {
                    val result = withContext(Dispatchers.Default) {
                        runCatching {
                            val size = (NSFileManager.defaultManager.attributesOfItemAtPath(path, error = null)?.get("NSFileSize") as? Number)
                                ?.toLong() ?: 0L
                            require(size in 1..1_048_576)
                            val file = url.lastPathComponent ?: "WireGuard.conf"
                            if (file.endsWith(".zip", ignoreCase = true)) {
                                val config = IosWireGuardBridgeFactory.create()?.unpackBundle(path)
                                    ?: error("Unsupported OpenVPN bundle")
                                return@runCatching (file.dropLast(4) + ".ovpn") to config
                            }
                            val content = NSString.stringWithContentsOfFile(path, NSUTF8StringEncoding, null) as? String
                                ?: error("Could not read this file as UTF-8 text.")
                            (url.lastPathComponent ?: "WireGuard.conf") to content
                        }
                    }
                    if (accessed) url.stopAccessingSecurityScopedResource()
                    result.fold(
                        onSuccess = { (name, content) -> latestResult.value(name, content, null) },
                        onFailure = { latestResult.value(null, null, "Could not read this VPN profile file.") },
                    )
                }
            }
        }
    }
    return {
        val picker = UIDocumentPickerViewController(
            documentTypes = listOf("public.text", "public.data"),
            inMode = UIDocumentPickerMode.UIDocumentPickerModeImport,
        )
        picker.delegate = delegate
        picker.allowsMultipleSelection = false
        presenter.presentViewController(picker, true, null)
    }
}

private fun tagRunId(rawUrl: String, rawOrigin: String, runId: String, requireOrigin: Boolean): String? {
    val template = rawUrl.trim()
    if (template.isEmpty()) return null
    val hasRunId = template.contains("{run_id}")
    if (requireOrigin && !hasRunId) return null
    if (hasRunId && !hasRunIdInPathOrQuery(template)) return null
    if (hasUrlUserInfo(template)) return null
    val url = runCatching { io.ktor.http.Url(template.replace("{run_id}", runId)) }.getOrNull() ?: return null
    if (url.protocol.name != "https") return null
    val rawOriginValue = rawOrigin.trim().takeIf { it.isNotEmpty() }
    if (rawOriginValue != null && hasUrlUserInfo(rawOriginValue)) return null
    val origin = rawOriginValue?.let { runCatching { io.ktor.http.Url(it) }.getOrNull() }
    val sameOrigin = origin != null && origin.protocol.name == "https" &&
        origin.host.equals(url.host, ignoreCase = true) && origin.port == url.port
    if (requireOrigin && !sameOrigin) return null
    if (template.contains("{run_id}") && !sameOrigin) return null
    return template.replace("{run_id}", runId)
}

private fun hasRunIdInPathOrQuery(value: String): Boolean {
    val withoutFragment = value.substringBefore('#')
    val afterScheme = withoutFragment.substringAfter("://", "")
    val pathOrQueryStart = afterScheme.indexOfFirst { it == '/' || it == '?' }
    return pathOrQueryStart >= 0 && "{run_id}" in afterScheme.substring(pathOrQueryStart)
}

private fun hasUrlUserInfo(value: String): Boolean {
    val authority = value.substringAfter("://", "").substringBefore('/').substringBefore('?').substringBefore('#')
    return '@' in authority
}

private suspend fun runIosWireGuardRefreshCheck(url: String, playlist: Boolean): Boolean {
    val id = NSUUID().UUIDString.lowercase().replace("-", "")
    val file = "check-$id.${if (playlist) "m3u" else "xml"}"
    return try {
        LiveTvFiles.download(
            url = url,
            dir = "vpn-verification",
            name = file,
            userAgent = "Nuvio iOS VPN check",
            checkPlaylist = playlist,
            requireProtectedRoute = true,
        )
        true
    } catch (_: Throwable) {
        false
    } finally {
        LiveTvFiles.delete("vpn-verification", file)
    }
}

private fun vpnSize(bytes: Long): String {
    val unit = when {
        bytes >= 1_073_741_824 -> 1_073_741_824L to "GiB"
        bytes >= 1_048_576 -> 1_048_576L to "MiB"
        bytes >= 1024 -> 1024L to "KiB"
        else -> return "$bytes B"
    }
    return "${bytes / unit.first}.${bytes % unit.first * 10 / unit.first} ${unit.second}"
}
