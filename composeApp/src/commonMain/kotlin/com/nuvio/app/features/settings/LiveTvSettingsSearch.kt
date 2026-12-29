package com.nuvio.app.features.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.isIos
import com.nuvio.app.features.livetv.data.LiveTvDns
import com.nuvio.app.features.livetv.record.NetworkLibraryPlatform
import com.nuvio.app.features.livetv.record.RecordingPlatform
import com.nuvio.app.features.livetv.sports.SportsRepository
import com.nuvio.app.features.livetv.sports.probe.sportsProbeSupported
import com.nuvio.app.features.livetv.sync.LiveTvDriveSync
import com.nuvio.app.features.livetv.ui.CrashReportPlatform
import com.nuvio.app.features.livetv.ui.GroupFlags
import com.nuvio.app.features.livetv.record.RecordingCommercialPlatform
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** Everything in Settings › Live TV & extras, each with the heading it is under. */
@Composable
internal fun liveTvSettingsSearchEntries(): List<SettingsSearchEntry> {
    val extrasTitle = stringResource(SettingsPage.LiveTv.titleRes)
    val sports by SportsRepository.settings.collectAsStateWithLifecycle()
    val drive by LiveTvDriveSync.state.collectAsStateWithLifecycle()
    val entries = mutableListOf<SettingsSearchEntry>()

    @Composable
    fun page(page: SettingsPage) {
        val title = stringResource(page.titleRes)
        entries.add(
            SettingsSearchEntry(
                "extras-" + page.name, title, "", extrasTitle, "", "", page.icon,
                SettingsSearchTarget.Page(page),
            ),
        )
    }
    page(SettingsPage.LiveTv)
    EXTRAS_PAGES.forEach { if (it == SettingsPage.Sharing || extrasHeadings(it).isNotEmpty()) page(it) }

    var heading = ExtrasHeading.Sources
    var syncSection: StringResource = Res.string.sharing_section_backups

    @Composable
    fun add(name: StringResource, summary: StringResource?, page: SettingsPage, section: StringResource, under: ExtrasHeading?) {
        val title = stringResource(name)
        entries.add(
            SettingsSearchEntry(
                key = "live-tv-" + (under?.name ?: page.name) + "-" + title,
                title = title,
                description = summary?.let { stringResource(it) }.orEmpty(),
                page = stringResource(page.titleRes),
                section = stringResource(section),
                category = extrasTitle,
                icon = page.icon,
                target = SettingsSearchTarget.Row(page, title),
                extrasHeading = under,
            ),
        )
    }

    @Composable
    fun row(name: StringResource, summary: StringResource? = null) {
        // A heading this device doesn't have has no settings to find.
        if (heading in extrasHeadings(heading.page)) add(name, summary, heading.page, heading.title, heading)
    }

    @Composable
    fun syncRow(name: StringResource, summary: StringResource? = null) = add(name, summary, SettingsPage.Sharing, syncSection, null)

    heading = ExtrasHeading.Sources
    row(Res.string.livetv_add_m3u, Res.string.livetv_add_m3u_description)
    row(Res.string.livetv_add_xtream, Res.string.livetv_add_xtream_description)
    row(Res.string.livetv_add_stalker, Res.string.livetv_add_stalker_description)
    row(Res.string.livetv_addon_add, Res.string.livetv_addon_add_description)
    row(Res.string.livetv_add_epg, Res.string.livetv_add_epg_description)
    row(Res.string.livetv_update_all)
    row(Res.string.livetv_playlist_refresh, Res.string.livetv_playlist_refresh_description)
    row(Res.string.livetv_epg_refresh, Res.string.livetv_epg_refresh_description)
    row(Res.string.livetv_show_update_banners, Res.string.livetv_show_update_banners_description)

    heading = ExtrasHeading.Channels
    row(Res.string.mobile_auto_clean, Res.string.mobile_auto_clean_desc)
    row(Res.string.mobile_clean_terms, Res.string.mobile_clean_terms_desc)
    row(Res.string.livetv_clean_group_names, Res.string.livetv_clean_group_names_description)
    row(Res.string.livetv_phone_logos, Res.string.livetv_phone_logos_description)
    row(Res.string.livetv_phone_names, Res.string.livetv_phone_names_description)
    row(Res.string.livetv_phone_numbers, Res.string.livetv_phone_numbers_description)
    row(Res.string.livetv_group_duplicate_channels, Res.string.livetv_group_duplicate_channels_description)
    row(Res.string.extras_channel_order, Res.string.extras_channel_order_desc)
    row(Res.string.extras_number_channels, Res.string.extras_number_channels_desc)
    row(Res.string.livetv_hide_stray_entries, Res.string.livetv_hide_stray_entries_description)

    heading = ExtrasHeading.Groups
    row(Res.string.extras_show_favorites, Res.string.extras_show_favorites_desc)
    row(Res.string.extras_show_recent, Res.string.extras_show_recent_desc)
    row(Res.string.extras_group_order, Res.string.extras_group_order_desc)
    row(Res.string.mobile_show_group_counts, Res.string.mobile_show_group_counts_desc)
    row(Res.string.mobile_group_icons, Res.string.mobile_group_icons_desc)
    if (GroupFlags.available) row(Res.string.live_group_flags, Res.string.live_group_flags_desc)
    row(Res.string.mobile_show_all_channels_group, Res.string.mobile_show_all_channels_group_desc)

    heading = ExtrasHeading.GuideLayout
    row(Res.string.mobile_compact_rows, Res.string.mobile_compact_rows_desc)
    row(Res.string.mobile_detailed_guide_rows, Res.string.mobile_detailed_guide_rows_desc)
    row(Res.string.mobile_two_line_channel_names, Res.string.mobile_two_line_channel_names_desc)
    row(Res.string.live_two_line_titles)
    row(Res.string.live_guide_star)
    row(Res.string.live_guide_catchup_icon)
    row(Res.string.mobile_show_episode_numbers, Res.string.mobile_show_episode_numbers_desc)
    row(Res.string.mobile_show_program_times, Res.string.mobile_show_program_times_desc)
    row(Res.string.sharing_f_live_show_quality_badges, Res.string.mobile_show_quality_badges_desc)
    row(Res.string.livetv_now_line, Res.string.livetv_now_line_description)

    heading = ExtrasHeading.GuideListings
    row(Res.string.livetv_days_ahead, Res.string.livetv_days_ahead_description)
    row(Res.string.livetv_hours_back, Res.string.livetv_hours_back_description)

    heading = ExtrasHeading.Reminders
    row(Res.string.livetv_reminders_list, Res.string.livetv_reminders_list_description)
    row(Res.string.livetv_reminder_lead, Res.string.livetv_reminder_lead_description)

    heading = ExtrasHeading.ChangingChannels
    row(Res.string.livetv_backup_order_title, Res.string.livetv_backup_order_row_subtitle)

    heading = ExtrasHeading.PictureSound
    row(Res.string.livetv_subtitle_size, Res.string.livetv_subtitle_size_description)
    row(Res.string.livetv_subtitle_position, Res.string.livetv_subtitle_position_description)
    if (!isIos) row(Res.string.livetv_captions_by_default, Res.string.livetv_captions_by_default_description)
    row(Res.string.livetv_audio_sync_settings, Res.string.livetv_audio_sync_settings_hint)
    row(Res.string.livetv_remember_audio, Res.string.livetv_remember_audio_description)
    if (!isIos) row(Res.string.livetv_pause_rewind, Res.string.livetv_pause_rewind_description)
    if (!isIos) row(Res.string.livetv_rewind_anytime, Res.string.livetv_rewind_anytime_description)
    if (!isIos) row(Res.string.livetv_rewind_minutes, Res.string.livetv_rewind_minutes_description)
    if (!isIos) row(Res.string.live_buffer_size, Res.string.live_buffer_size_desc)
    if (!isIos) row(Res.string.livetv_adaptive_buffer, Res.string.livetv_adaptive_buffer_description)
    row(Res.string.livetv_stream_format, Res.string.livetv_stream_format_description)
    row(Res.string.livetv_reconnect_automatically, Res.string.livetv_reconnect_automatically_description)
    row(Res.string.livetv_switch_backup, Res.string.livetv_switch_backup_description)
    if (!isIos) row(Res.string.livetv_catchup_cache_local, Res.string.livetv_catchup_cache_local_description)
    row(Res.string.livetv_catchup_prefer_hls, Res.string.livetv_catchup_prefer_hls_description)

    heading = ExtrasHeading.SportsTeams
    row(Res.string.livetv_sports_region)

    heading = ExtrasHeading.SportsWatching
    row(Res.string.livetv_sports_autoplay, Res.string.livetv_sports_autoplay_hint)
    if (sports.gameAutoplay == com.nuvio.app.features.livetv.sports.SportsAutoplayMode.CHECK) row(Res.string.livetv_sports_autoplay_limit, Res.string.livetv_sports_autoplay_limit_hint)
    row(Res.string.livetv_sports_hide_scores, Res.string.livetv_sports_hide_scores_description)
    if (!sports.hideScores) row(Res.string.livetv_sports_score_delay, Res.string.livetv_sports_score_delay_description)
    row(Res.string.livetv_sports_score_chip, Res.string.livetv_sports_score_chip_description)
    if (!sports.hideScores) row(Res.string.livetv_goal_popups, Res.string.livetv_goal_popups_description)
    if (sports.scoresOnChannels) row(Res.string.livetv_lc_corner_card, Res.string.livetv_lc_corner_card_desc)
    row(Res.string.livetv_lc_pinned, Res.string.livetv_lc_pinned_desc)
    row(Res.string.mobile_card_design, Res.string.mobile_card_design_desc)
    row(Res.string.livetv_spread, Res.string.livetv_spread_hint)
    row(Res.string.livetv_sports_only_my_channels, Res.string.livetv_sports_only_my_channels_description)
    row(Res.string.livetv_sports_include_hidden_groups, Res.string.livetv_sports_include_hidden_groups_description)
    row(Res.string.livetv_sports_best_channel_first, Res.string.livetv_sports_best_channel_first_description)

    heading = ExtrasHeading.SportsAlerts
    row(Res.string.livetv_game_alerts, Res.string.livetv_game_alerts_description)

    heading = ExtrasHeading.SportsChannels
    row(Res.string.livetv_sports_channels_from)
    row(Res.string.livetv_sports_preferred_groups)
    if (sportsProbeSupported) row(Res.string.sports_channel_checks, Res.string.sports_channel_checks_description)
    row(Res.string.livetv_sports_clear_fixes, Res.string.livetv_sports_clear_fixes_description)

    heading = ExtrasHeading.SportsReplays
    row(Res.string.livetv_sports_show_highlights, Res.string.livetv_sports_show_highlights_description)
    row(Res.string.livetv_sports_show_condensed, Res.string.livetv_sports_show_condensed_description)

    heading = ExtrasHeading.OnDemand
    row(Res.string.livetv_vod_options, Res.string.livetv_vod_search_sources)
    row(Res.string.livetv_vod_update_now)
    row(Res.string.livetv_vod_default_sort, Res.string.livetv_vod_default_sort_description)
    row(Res.string.livetv_vod_merge_duplicates, Res.string.livetv_vod_merge_duplicates_description)
    row(Res.string.livetv_vod_hide_non_english, Res.string.livetv_vod_hide_non_english_description)
    row(Res.string.livetv_clean_vod_group_names, Res.string.livetv_clean_vod_group_names_description)
    row(Res.string.livetv_vod_in_streams, Res.string.livetv_vod_in_streams_description)
    row(Res.string.livetv_vod_tab_position, Res.string.livetv_vod_tab_position_description)
    row(Res.string.livetv_vod_autoplay, Res.string.livetv_vod_autoplay_description)

    heading = ExtrasHeading.StreamSources
    row(Res.string.quality_rules_title, Res.string.quality_rules_subtitle)
    row(Res.string.stream_sort_sources)

    heading = ExtrasHeading.SeekThumbnails
    row(Res.string.livetv_thumbs_title, Res.string.livetv_thumbs_desc)
    row(Res.string.livetv_thumbs_include_4k_title, Res.string.livetv_thumbs_include_4k_desc)
    row(Res.string.livetv_thumbs_clear_title)

    heading = ExtrasHeading.WatchStats
    row(Res.string.watch_stats_title, Res.string.watch_stats_settings_description)

    heading = ExtrasHeading.Recordings
    row(Res.string.livetv_rec_storage_title)
    if (NetworkLibraryPlatform.available) row(Res.string.livetv_rec_network_folder, Res.string.livetv_rec_network_folder_description)
    row(Res.string.livetv_rec_padding_pre, Res.string.livetv_rec_padding_pre_description)
    row(Res.string.livetv_rec_padding_post, Res.string.livetv_rec_padding_post_description)
    row(Res.string.livetv_rec_series_keep, Res.string.livetv_rec_series_keep_description)
    row(Res.string.livetv_rec_delete_after, Res.string.livetv_rec_delete_after_description)
    row(Res.string.livetv_rec_space_rule, Res.string.livetv_rec_space_rule_description)
    row(Res.string.livetv_rec_optimization)
    if (RecordingCommercialPlatform.available()) row(Res.string.livetv_recording_commercial_show_title, Res.string.livetv_recording_commercial_show_description)
    if (RecordingCommercialPlatform.available()) row(Res.string.livetv_recording_commercial_auto_title, Res.string.livetv_recording_commercial_auto_description)
    if (RecordingCommercialPlatform.available()) row(Res.string.livetv_recording_commercial_detect_title, Res.string.livetv_recording_commercial_detect_description)
    if (!RecordingPlatform.canScheduleExact()) row(Res.string.livetv_rec_exact_alarms, Res.string.livetv_rec_exact_alarms_description)
    if (!RecordingPlatform.notificationsAllowed()) row(Res.string.livetv_rec_notifications, Res.string.livetv_rec_notifications_description)

    row(Res.string.extras_show_posters)

    heading = ExtrasHeading.Downloads
    row(Res.string.dlp_movies, Res.string.dlp_movies_desc)
    row(Res.string.dlp_show_button, Res.string.dlp_show_button_desc)

    heading = ExtrasHeading.Music
    row(Res.string.mobile_music_enabled, Res.string.mobile_music_enabled_desc)
    row(Res.string.mobile_music_while_browsing, Res.string.mobile_music_while_browsing_desc)
    row(Res.string.mobile_music_background_play, Res.string.mobile_music_background_play_desc)

    heading = ExtrasHeading.NuTube
    row(Res.string.mobile_videos_enabled, Res.string.mobile_videos_enabled_desc)

    heading = ExtrasHeading.WhenLiveOpens
    row(Res.string.live_start_group, Res.string.live_start_group_desc)
    row(Res.string.live_start_full_screen, Res.string.live_start_full_screen_desc)

    heading = ExtrasHeading.LiveInNuvio
    row(Res.string.livetv_search_options, Res.string.livetv_search_options_description)
    row(Res.string.livetv_lc_preview_home, Res.string.livetv_lc_preview_home_desc)
    row(Res.string.livetv_lc_preview_muted, Res.string.livetv_lc_preview_muted_desc)

    heading = ExtrasHeading.Clock
    row(Res.string.livetv_24_hour_clock, Res.string.livetv_24_hour_clock_description)

    heading = ExtrasHeading.Calendar
    row(Res.string.livetv_calendar_country, Res.string.livetv_calendar_country_description)
    row(Res.string.livetv_ui_cal_upcoming_row, Res.string.livetv_ui_cal_upcoming_row_desc)
    row(Res.string.livetv_ui_cal_new_cards, Res.string.livetv_ui_cal_new_cards_desc)
    row(Res.string.livetv_ui_cal_hide_spoilers, Res.string.livetv_ui_cal_hide_spoilers_desc)
    row(Res.string.livetv_ui_cal_games, Res.string.livetv_ui_cal_games_desc)

    heading = ExtrasHeading.Parental
    row(Res.string.livetv_parental_pin, Res.string.livetv_parental_pin_description)
    row(Res.string.livetv_parental_lock_adult, Res.string.livetv_parental_lock_adult_description)
    row(Res.string.livetv_parental_lock_logins, Res.string.livetv_parental_lock_logins_description)
    row(Res.string.livetv_parental_locked_groups, Res.string.livetv_parental_locked_groups_description)

    heading = ExtrasHeading.ConnectionHelp
    if (LiveTvDns.supported) row(Res.string.livetv_dns, Res.string.livetv_dns_description)
    row(Res.string.livetv_report_title, Res.string.livetv_report_description)
    if (CrashReportPlatform.supported) row(Res.string.livetv_crash_report_title, Res.string.livetv_crash_report_description)

    // Where the menu can be arranged, these two are part of it.
    heading = ExtrasHeading.MenuFeatures
    if (!com.nuvio.app.PhoneMenu.supported) {
        row(Res.string.livetv_show_tab, Res.string.livetv_show_tab_description)
        row(Res.string.livetv_sports_show, Res.string.livetv_sports_show_description)
    }

    // ---- Profiles, sync & backup
    syncSection = Res.string.sharing_section_backups
    val sharing = com.nuvio.app.features.sharing.SharingPlatform.available
    syncRow(Res.string.livetv_import_file, Res.string.livetv_import_file_description)
    syncRow(Res.string.livetv_export_file, Res.string.livetv_export_file_description)
    syncSection = Res.string.sharing_group_sync
    if (drive.available && !drive.connected && !sharing) syncRow(Res.string.livetv_drive_sign_in, Res.string.livetv_drive_sign_in_description)
    if (drive.available && drive.connected) syncRow(Res.string.livetv_drive_account)
    if (drive.available && drive.connected) syncRow(Res.string.livetv_drive_auto_sync, Res.string.livetv_drive_auto_sync_description)
    if (drive.available && drive.connected) syncRow(Res.string.livetv_backup_now, Res.string.livetv_backup_now_description)
    if (drive.available && drive.connected) syncRow(Res.string.livetv_restore, Res.string.livetv_restore_description)
    if (drive.available && drive.connected) syncRow(Res.string.livetv_drive_sign_out, Res.string.livetv_drive_sign_out_description)
    if (sharing) {
        syncRow(Res.string.livetv_ui_sync_turn_on)
        syncRow(Res.string.livetv_ui_sync_now, Res.string.livetv_ui_sync_now_desc)
    }
    return entries
}
