package com.nuvio.app.features.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.People
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.livetv.data.LiveTvKeys
import com.nuvio.app.features.livetv.sync.LiveTvCloudSync
import com.nuvio.app.features.livetv.sync.SyncParts
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.sharing.SharingCatalog
import com.nuvio.app.features.sharing.SharingController
import com.nuvio.app.features.sharing.SharingField
import com.nuvio.app.features.sharing.SharingMessages
import com.nuvio.app.features.sharing.SharingPlatform
import com.nuvio.app.features.sharing.SharingRules
import com.nuvio.app.features.sharing.SharingScope
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** The rows of a [SettingsRows] card, in order. Rows left out by an `if` leave no divider behind. */
internal class SettingsRowsBuilder {
    internal class Row(val title: StringResource?, val keys: List<String>, val content: @Composable () -> Unit)

    internal val rows = mutableListOf<Row>()

    fun row(content: @Composable () -> Unit) {
        rows += Row(null, emptyList(), content)
    }

    /** [keys] are the saved choices the row stands for: they get the "All profiles · All devices" line under it. */
    fun row(title: StringResource, vararg keys: String, content: @Composable () -> Unit) {
        rows += Row(title, keys.toList(), content)
    }
}

/** A settings card with dividers between its rows, and under each row who the setting is for. */
@Composable
internal fun SettingsRows(title: StringResource?, isTablet: Boolean, build: SettingsRowsBuilder.() -> Unit) {
    val rows = SettingsRowsBuilder().apply(build).rows
    if (rows.isEmpty()) return
    val card: @Composable () -> Unit = {
        SettingsGroup(isTablet = isTablet) {
            rows.forEachIndexed { index, row ->
                if (index > 0) SettingsGroupDivider(isTablet = isTablet)
                row.content()
                row.title?.let { AppliesToLine(stringResource(it), row.keys, isTablet) }
            }
        }
    }
    if (title == null) card() else SettingsSection(title = stringResource(title), isTablet = isTablet) { card() }
}

/** The parental lock always goes to every device, so it is shown but can't be changed here. */
private val ALWAYS_SENT = setOf("live/parental_pin", "live/lock_adult_content", "live/lock_logins")

/** What a row's line says. A row may stand for several saved choices. */
internal data class ChoiceState(
    /** Null: they differ. */
    val scope: SharingScope?,
    /** Null: some go to other devices and some don't. */
    val sent: Boolean?,
    val canChangeProfiles: Boolean,
    val canChangeDevices: Boolean,
    val always: Boolean = false,
    /** They only differ because they start out that way; nobody made them differ. */
    val usual: Boolean = false,
) {
    val editable: Boolean get() = canChangeProfiles || canChangeDevices
    val limited: Boolean get() = !usual && (scope != SharingScope.ALL_PROFILES || sent != true)
}

internal fun choiceState(fields: List<SharingField>, rules: SharingRules, profile: Int): ChoiceState {
    require(fields.isNotEmpty())
    if (fields.all { it.id in ALWAYS_SENT }) {
        return ChoiceState(SharingScope.ALL_PROFILES, sent = true, canChangeProfiles = false, canChangeDevices = false, always = true)
    }
    val scope = fields.map { rules.scope(it, profile) }.distinct().singleOrNull()
    val sent = fields.map { goesToOtherDevices(it, rules, profile) }.distinct().singleOrNull()
    return ChoiceState(
        scope = scope,
        sent = sent,
        canChangeProfiles = fields.any { it.canCopy },
        canChangeDevices = fields.any { !it.ownerManaged && it.deviceOnly == null },
        usual = (scope == null || sent == null) && fields.all {
            val starting = SharingRules()
            rules.scope(it, profile) == starting.scope(it, profile) &&
                goesToOtherDevices(it, rules, profile) == goesToOtherDevices(it, starting, profile)
        },
    )
}

/** Some Live TV choices stay on the phone until someone shares them (which logos and names to show, for one). */
private fun goesToOtherDevices(field: SharingField, rules: SharingRules, profile: Int): Boolean =
    rules.canSync(field, profile) &&
        (field.owner != "live" || field.key !in LiveTvKeys.SYNC_EXCLUDED || rules.isManaged(field, profile))

@Composable
private fun rememberChoiceState(fields: List<SharingField>): ChoiceState {
    val rules by SharingController.rules.collectAsState()
    // The older switches in Sync decide too, for a setting nobody has chosen for.
    val parts by SyncParts.revision.collectAsState()
    val active = SharingController.activeProfile
    return remember(fields, rules, parts, active) { choiceState(fields, rules, active) }
}

@Composable
private fun activeProfileName(): String {
    val state by ProfileRepository.state.collectAsStateWithLifecycle()
    return state.profiles.firstOrNull { it.profileIndex == SharingController.activeProfile }?.name
        ?: stringResource(Res.string.sharing_main_profile)
}

@Composable
private fun choiceWords(state: ChoiceState): String {
    val who = when (state.scope) {
        SharingScope.ALL_PROFILES -> stringResource(Res.string.sharing_all_profiles)
        SharingScope.THIS_PROFILE -> stringResource(Res.string.choice_only_profile, activeProfileName())
        null -> stringResource(if (state.usual) Res.string.choice_profiles_usual else Res.string.choice_profiles_differ)
    }
    val where = when (state.sent) {
        true -> stringResource(Res.string.choice_all_devices)
        false -> stringResource(Res.string.sharing_device_only)
        null -> stringResource(Res.string.choice_devices_differ)
    }
    return listOfNotNull(who, where, if (state.always) stringResource(Res.string.choice_always) else null).joinToString(" · ")
}

/** Under a setting: who it is for and which devices get it. A tap changes that. */
@Composable
internal fun AppliesToLine(title: String, keys: List<String>, isTablet: Boolean, sidePadding: Dp = if (isTablet) 20.dp else 16.dp) {
    val fields = remember(keys) { keys.mapNotNull(SharingCatalog.byId::get) }
    if (!SharingPlatform.available || fields.isEmpty()) return
    val tokens = MaterialTheme.nuvio
    val state = rememberChoiceState(fields)
    val tint = if (state.limited) tokens.colors.accent else tokens.colors.textMuted
    var showSheet by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                enabled = state.editable,
                onClickLabel = stringResource(Res.string.choice_change, title),
                role = Role.Button,
                onClick = { showSheet = true },
            )
            .heightIn(min = 44.dp)
            .padding(horizontal = sidePadding, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.People, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
        Text(
            text = choiceWords(state),
            style = MaterialTheme.typography.bodySmall,
            color = tint,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (state.editable) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
        }
    }
    if (showSheet) AppliesToSheet(title, fields, state, onDismiss = { showSheet = false })
}

/** The row at the top of a page: changes every setting on it at once. */
@Composable
internal fun WholePageLine(keys: List<String>, isTablet: Boolean) {
    // The parental lock's own rows can't be changed, and the page's choice leaves them alone.
    val fields = remember(keys) { keys.filter { it !in ALWAYS_SENT }.mapNotNull(SharingCatalog.byId::get) }
    if (!SharingPlatform.available || fields.size < 2) return
    val state = rememberChoiceState(fields)
    if (!state.editable) return
    val title = stringResource(Res.string.choice_whole_page)
    var showSheet by remember { mutableStateOf(false) }
    SettingsGroup(isTablet = isTablet) {
        SettingsNavigationRow(
            title = title,
            description = choiceWords(state),
            isTablet = isTablet,
            trailingContent = {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.nuvio.colors.textMuted)
            },
            onClick = { showSheet = true },
        )
    }
    if (showSheet) AppliesToSheet(title, fields, state, onDismiss = { showSheet = false })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppliesToSheet(title: String, fields: List<SharingField>, state: ChoiceState, onDismiss: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    val scope = rememberCoroutineScope()
    val rules by SharingController.rules.collectAsState()
    val busy by SharingController.busy.collectAsState()
    val message by SharingController.message.collectAsState()
    val cloud by LiveTvCloudSync.state.collectAsState()
    val active = SharingController.activeProfile
    // Sharing with all profiles is the main profile's to start; others can only join what is shared.
    val canShare = active == 1 || fields.all { !it.canCopy || it.id in rules.allProfiles }
    fun change(action: suspend () -> Unit) {
        scope.launch { SharingController.run { action() } }
    }

    NuvioModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = tokens.colors.textPrimary)
                Text(stringResource(Res.string.choice_applies_to), style = MaterialTheme.typography.bodyMedium, color = tokens.colors.textMuted)
            }
            message?.let { Note(stringResource(SharingMessages.of(it))) }
            if (state.canChangeProfiles) {
                Heading(stringResource(Res.string.choice_who))
                SettingsGroup(isTablet = false) {
                    Option(stringResource(Res.string.sharing_all_profiles), state.scope == SharingScope.ALL_PROFILES, !busy && canShare) {
                        change { SharingController.setScopeAll(fields, SharingScope.ALL_PROFILES) }
                    }
                    SettingsGroupDivider(isTablet = false)
                    Option(stringResource(Res.string.choice_only_profile, activeProfileName()), state.scope == SharingScope.THIS_PROFILE, !busy) {
                        change { SharingController.setScopeAll(fields, SharingScope.THIS_PROFILE) }
                    }
                }
                if (!canShare) Note(stringResource(Res.string.choice_main_profile_only))
            }
            if (state.canChangeDevices) {
                Heading(stringResource(Res.string.choice_which_devices))
                SettingsGroup(isTablet = false) {
                    Option(stringResource(Res.string.choice_all_devices), state.sent == true, !busy) {
                        change { SharingController.setSyncAll(fields, true) }
                    }
                    SettingsGroupDivider(isTablet = false)
                    Option(stringResource(Res.string.sharing_device_only), state.sent == false, !busy) {
                        change { SharingController.setSyncAll(fields, false) }
                    }
                }
                if (fields.any { it.performance }) Note(stringResource(Res.string.sharing_sync_performance_note))
                // Nuvio's account carries some of these itself; the app's own sync says nothing about them.
                if (!cloud.enabled && fields.any { !rules.handledByNuvio(it, active) }) Note(stringResource(Res.string.choice_sync_setup))
            }
            DialogButton(
                text = stringResource(Res.string.sharing_done),
                style = DialogButtonStyle.Primary,
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.nuvio.colors.textSecondary)
}

@Composable
private fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.nuvio.colors.textMuted)
}

@Composable
private fun Option(text: String, chosen: Boolean, enabled: Boolean, onPick: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, role = Role.RadioButton, onClick = { if (!chosen) onPick() })
            .heightIn(min = 54.dp)
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = if (enabled) tokens.colors.textPrimary else tokens.colors.textMuted,
            modifier = Modifier.weight(1f),
        )
        RadioButton(selected = chosen, enabled = enabled, onClick = { if (!chosen) onPick() })
    }
}
