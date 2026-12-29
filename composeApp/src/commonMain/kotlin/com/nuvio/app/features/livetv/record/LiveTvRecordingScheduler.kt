package com.nuvio.app.features.livetv.record

import com.nuvio.app.features.livetv.data.CatchupUrlBuilder
import com.nuvio.app.features.livetv.data.LiveTvDirs
import com.nuvio.app.features.livetv.data.LiveTvFiles
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.data.LiveTvRepository
import com.nuvio.app.features.livetv.data.ServerZones
import com.nuvio.app.features.livetv.data.optJSONArray
import com.nuvio.app.features.livetv.data.parseObject
import com.nuvio.app.features.livetv.model.ChannelPlacement
import com.nuvio.app.features.livetv.model.EpgProgram
import com.nuvio.app.features.livetv.model.LiveChannel
import com.nuvio.app.features.livetv.model.LiveTvClock
import com.nuvio.app.features.livetv.player.LiveTvCatchup
import com.nuvio.app.features.livetv.stalker.StalkerGateway
import com.nuvio.stalker.StalkerContentKind
import com.nuvio.app.features.livetv.calendar.CalendarGuideSessions
import com.nuvio.app.features.livetv.calendar.CalendarPlanCommitResult
import com.nuvio.app.features.livetv.calendar.CalendarPlanRejection
import com.nuvio.app.features.livetv.data.optString
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.livetv_rec_schedule_already_on
import nuvio.composeapp.generated.resources.livetv_rec_schedule_catchup_unavailable
import nuvio.composeapp.generated.resources.livetv_rec_schedule_couldnt_record
import nuvio.composeapp.generated.resources.livetv_rec_schedule_couldnt_save_catchup
import nuvio.composeapp.generated.resources.livetv_rec_schedule_every_day
import nuvio.composeapp.generated.resources.livetv_rec_schedule_manual
import nuvio.composeapp.generated.resources.livetv_rec_schedule_on_days
import nuvio.composeapp.generated.resources.livetv_rec_schedule_weekdays
import nuvio.composeapp.generated.resources.livetv_rec_schedule_weekends
import nuvio.composeapp.generated.resources.livetv_rec_schedule_missed
import nuvio.composeapp.generated.resources.livetv_rec_schedule_missed_off
import nuvio.composeapp.generated.resources.livetv_rec_schedule_recorded
import nuvio.composeapp.generated.resources.livetv_rec_schedule_recording_now
import nuvio.composeapp.generated.resources.livetv_rec_schedule_recording_on
import nuvio.composeapp.generated.resources.livetv_rec_schedule_save_failed
import nuvio.composeapp.generated.resources.livetv_rec_schedule_saved_catchup
import nuvio.composeapp.generated.resources.livetv_rec_schedule_series_all
import nuvio.composeapp.generated.resources.livetv_rec_schedule_series_already
import nuvio.composeapp.generated.resources.livetv_rec_schedule_series_new
import nuvio.composeapp.generated.resources.livetv_rec_schedule_set
import nuvio.composeapp.generated.resources.livetv_rec_schedule_set_catchup
import nuvio.composeapp.generated.resources.livetv_rec_schedule_set_clash
import nuvio.composeapp.generated.resources.livetv_rec_schedule_saving_catchup
import nuvio.composeapp.generated.resources.livetv_rec_unknown_problem
import org.jetbrains.compose.resources.getString
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import nuvio.composeapp.generated.resources.livetv_series_backup_switching

internal enum class KeywordRecordingResult { ADDED, ALREADY_EXISTS, INVALID, NOT_SAVED }

/**
 * Scheduled recordings: shows set to record from the guide, recordings set by hand, and series
 * rules. Each one gets an alarm that wakes the app at the right time:
 *  - Channels with catch-up: after the show ends, the whole show is downloaded from the
 *    provider's catch-up (the phone doesn't have to be on at air time, and nothing's lost to a
 *    dropped connection). Tried again later if the provider hasn't got it yet.
 *  - Other channels: recorded live, from a little before the show until a little after.
 * Series rules add each new airing they find in the guide.
 */
@OptIn(FlowPreview::class, ExperimentalUuidApi::class)
internal object LiveTvRecordingScheduler {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutex = Mutex()
    private const val FILE = "recording_schedules.json"

    private val _schedules = MutableStateFlow<List<RecordingSchedule>>(emptyList())
    val schedules: StateFlow<List<RecordingSchedule>> = _schedules.asStateFlow()
    private val _series = MutableStateFlow<List<SeriesRule>>(emptyList())
    val series: StateFlow<List<SeriesRule>> = _series.asStateFlow()
    private val _repeats = MutableStateFlow<List<RepeatRule>>(emptyList())
    val repeats: StateFlow<List<RepeatRule>> = _repeats.asStateFlow()
    /** One pass over the series rules at a time (two at once could each set the same episode). */
    private val expandLock = Mutex()
    private val immediateStartLock = Mutex()

    private var started = false
    private var loadedOnce = false
    private data class CalendarReceipt(val tag: String, val scheduleId: String)
    private var calendarReceipts = emptyList<CalendarReceipt>()
    private var calendarStateReadable = true

    /** Loads the schedules and sets their alarms (called when the app starts, or by an alarm). */
    fun start() {
        if (started) return
        started = true
        LiveTvRecorder.ensureLoaded()
        scope.launch {
            load()
            // Before the alarms: a show cut off part way goes on ahead of the one after it.
            runCatching { resumeInterrupted() }
                .onFailure { com.nuvio.app.features.livetv.model.LiveTvLoadReport.add("Couldn't carry on a cut off recording: ${it.message}") }
            armAll()
            expandRepeats()
            scope.launch { forgetDeletedPlaylists() }
            if (_series.value.any(SeriesRule::matchKeyword)) scope.launch { expandSeries() }
            // New guide listings: look for new airings of series.
            LiveTvRepository.guideGeneration.drop(1).debounce(10_000).collect { if (_series.value.isNotEmpty()) expandSeries() }
        }
    }

    /** Anything set to record, or already recorded: the Recordings page is worth showing. */
    fun hasAnything(): Boolean = _schedules.value.isNotEmpty() || _series.value.isNotEmpty() || _repeats.value.isNotEmpty() ||
        LiveTvRecorder.recordings.value.isNotEmpty()

    // ------------------------------------------------------------------ after a restart

    /**
     * Recordings cut off by the app closing or the phone turning off (the TV app's rule). A live
     * one still in its time carries on as a second recording; what was saved stays as it is. A
     * catch-up save is set to download again while the provider still keeps the show.
     */
    internal suspend fun resumeInterrupted() {
        load()
        for (cut in RecordingResumeNotes.takeInterrupted()) {
            val rec = cut.recording
            val now = LiveTvClock.nowMs()
            if (rec.fromCatchup) saveAgain(cut.schedule ?: continue, now)
            else if (rec.stopAtMs - now > MIN_RESUME_MS) {
                // Before the channels have loaded, the group comes from the cut off recording.
                val channel = freshChannel(cut.channel).let {
                    if (it.groupId.isBlank()) it.copy(groupId = rec.groupId.orEmpty(), group = rec.group.orEmpty()) else it
                }
                LiveTvRecorder.start(channel, channel.url, rec.title, rec.episode, rec.description,
                    rec.programStartMs, rec.programStopMs, rec.stopAtMs,
                    onFinished = { rec.seriesId?.let { keepOnlyNewest(it) } }, seriesId = rec.seriesId)
            }
        }
    }

    private suspend fun saveAgain(s: RecordingSchedule, now: Long) {
        // Cut off counts as a try, so a download that brings the app down doesn't go round for good.
        if (s.attempts >= RecordingRules.MAX_TRIES) return
        val days = (s.channel.catchup?.days ?: 1).coerceAtLeast(1)
        if (s.stopMs + days * 24 * 60 * 60_000L <= now) return
        val again = s.copy(attempts = s.attempts + 1, nextTryMs = now)
        mutex.withLock {
            if (_schedules.value.any { it.channel.key == again.channel.key && it.startMs == again.startMs }) return@withLock
            _schedules.value = (_schedules.value + again).sortedBy { it.startMs }
            save()
        }
    }

    /** With less than this left, a cut off live recording isn't started again. */
    private const val MIN_RESUME_MS = 60_000L

    // ------------------------------------------------------------------ setting recordings

    /** Extra time before and after recordings (Settings → Live TV → Recordings), in ms. */
    fun padding(): Pair<Long, Long> {
        val s = LiveTvPreferences.currentSettings()
        return s.recordPreMinutes.coerceAtLeast(0) * 60_000L to s.recordPostMinutes.coerceAtLeast(0) * 60_000L
    }

    /**
     * [running] is an earlier show that holds [next]'s channel. If it only holds it for the extra
     * time after its own end, it ends when [next] needs the channel, and never before its own
     * show is over. Any other stop time is left alone. Returns the new stop time, or null if
     * nothing changed.
     */
    private fun giveWay(running: LiveTvRecording, next: RecordingSchedule): Long? {
        if (running.fromCatchup || running.programStopMs <= 0L || running.programStartMs >= next.startMs) return null
        val extra = running.stopAtMs - running.programStopMs
        if (extra != paddingFor(running.seriesId).second && extra != next.post) return null
        val needed = maxOf(running.programStopMs, next.startMs, LiveTvClock.nowMs())
        if (needed >= running.stopAtMs) return null
        LiveTvRecorder.extend(running.id, needed)
        return needed
    }

    /** Extra time for an episode of series [seriesId]: its own times, else the Recordings setting. */
    private fun paddingFor(seriesId: String?): Pair<Long, Long> {
        val (defPre, defPost) = padding()
        val rule = seriesId?.let { id -> _series.value.firstOrNull { it.id == id } }
        val pre = rule?.preMin?.takeIf { it >= 0 }?.let { it * 60_000L } ?: defPre
        val post = rule?.postMin?.takeIf { it >= 0 }?.let { it * 60_000L } ?: defPost
        return pre to post
    }

    fun isScheduled(channelKey: String, program: EpgProgram): Boolean = RecordingRules.isScheduled(_schedules.value, channelKey, program)

    fun seriesFor(channelKey: String, title: String): SeriesRule? {
        val n = RecordingRules.normalizeTitle(title)
        return _series.value.firstOrNull { !it.matchKeyword && it.channel.key == ChannelPlacement.baseKeyOf(channelKey) && it.norm == n }
    }

    /** A recording set by hand: [title] from [startMs] to [stopMs] on [channel]. Recorded like a show from the guide. */
    fun addManual(channel: LiveChannel, title: String, startMs: Long, stopMs: Long, days: Set<Int> = emptySet(), onResult: (String) -> Unit = {}) {
        if (days.isEmpty()) {
            add(channel, EpgProgram(startMs = startMs, stopMs = stopMs, title = title.ifBlank { channel.name }), guideStartMs = null, onResult = onResult)
            return
        }
        val at = com.nuvio.app.features.livetv.data.CivilTime.at(startMs, com.nuvio.app.features.livetv.data.LiveTvTimeZones.SYSTEM)
        val rule = RepeatRule(
            id = "m${LiveTvClock.nowMs()}",
            channel = ChannelSnapshot.of(channel),
            title = title.ifBlank { channel.name },
            minuteOfDay = at.hour * 60 + at.minute,
            lengthMin = ((stopMs - startMs) / 60_000L).toInt().coerceAtLeast(1),
            days = days,
        )
        val daysTextEn = when (RecordingRules.daysKind(days)) {
            RecordingRules.RepeatDaysKind.EVERY_DAY -> "every day"
            RecordingRules.RepeatDaysKind.WEEKDAYS -> "weekdays"
            RecordingRules.RepeatDaysKind.WEEKENDS -> "weekends"
            RecordingRules.RepeatDaysKind.CUSTOM -> "on ${RecordingRules.daysLabel(days)}"
        }
        val message = LiveTvRecorder.text("Recording \"${rule.title}\" $daysTextEn at ${com.nuvio.app.core.format.formatLocalTime(startMs)}") {
            val daysText = when (RecordingRules.daysKind(days)) {
                RecordingRules.RepeatDaysKind.EVERY_DAY -> getString(Res.string.livetv_rec_schedule_every_day)
                RecordingRules.RepeatDaysKind.WEEKDAYS -> getString(Res.string.livetv_rec_schedule_weekdays)
                RecordingRules.RepeatDaysKind.WEEKENDS -> getString(Res.string.livetv_rec_schedule_weekends)
                RecordingRules.RepeatDaysKind.CUSTOM -> getString(Res.string.livetv_rec_schedule_on_days, RecordingRules.daysLabel(days))
            }
            getString(Res.string.livetv_rec_schedule_manual, rule.title, daysText, com.nuvio.app.core.format.formatLocalTime(startMs))
        }
        scope.launch {
            val saved = mutex.withLock { changed { _repeats.value = _repeats.value + rule } }
            onResult(if (saved) message else saveFailedText())
            if (saved) expandRepeats()
        }
    }

    /**
     * Shows, series and repeating recordings set on a playlist that has been deleted can never
     * record: they go when it's deleted (or at start, for ones deleted before). Not while there
     * are no playlists at all at start (a fresh install or a restore on its way), only when the
     * last one is deleted while the app is open.
     */
    private suspend fun forgetDeletedPlaylists() {
        var hadAny = false
        LiveTvPreferences.playlists.map { list -> list.mapTo(HashSet()) { it.id } }.distinctUntilChanged().collect { ids ->
            if (ids.isEmpty() && !hadAny) return@collect
            hadAny = ids.isNotEmpty()
            mutex.withLock {
                fun gone(c: ChannelSnapshot) = c.sourceId.isNotEmpty() && c.sourceId !in ids
                val deadSchedules = _schedules.value.filter { gone(it.channel) }
                val deadSeries = _series.value.filter { gone(it.channel) }
                val deadRepeats = _repeats.value.filter { gone(it.channel) }
                if (deadSchedules.isEmpty() && deadSeries.isEmpty() && deadRepeats.isEmpty()) return@withLock
                deadSchedules.forEach { RecordingPlatform.cancelAlarm(it.id) }
                _schedules.value = _schedules.value - deadSchedules.toSet()
                _series.value = _series.value - deadSeries.toSet()
                _repeats.value = _repeats.value - deadRepeats.toSet()
                save()
            }
        }
    }

    /** Stops a repeating recording (and cancels the airings it set that haven't started). */
    fun removeRepeat(id: String) {
        scope.launch {
            mutex.withLock {
                val gone = _schedules.value.filter { it.seriesId == id }
                if (changedOrNotice {
                        _repeats.value = _repeats.value.filterNot { it.id == id }
                        _schedules.value = _schedules.value - gone.toSet()
                    }) gone.forEach { RecordingPlatform.cancelAlarm(it.id) }
            }
        }
    }

    /**
     * Sets [program] on [channel] to record. A show on now on a channel without catch-up starts
     * recording straight away. [onResult] gets the message to show, once it's really saved.
     */
    fun add(channel: LiveChannel, program: EpgProgram, seriesId: String? = null, guideStartMs: Long? = program.startMs, onResult: (String) -> Unit = {}) {
        val (s, message) = prepare(channel, program, seriesId, guideStartMs)
        if (s == null) { onResult(message); return }
        scope.launch { onResult(if (insert(s)) message else saveFailedText()) }
    }

    /** No immediate capture or provider resolution: only an admitted future airing can commit. */
    internal suspend fun ensureCalendarPlan(expectedProfile: Int, owner: String, tag: String,
        channel: LiveChannel, program: EpgProgram, guideStartMs: Long,
        current: () -> Boolean): CalendarPlanCommitResult = withContext(Dispatchers.Default) {
        val context = currentCoroutineContext()
        fun admitted(): Boolean = context.isActive && current() && expectedProfile > 0 &&
            expectedProfile == LiveTvPreferences.activeProfile.value && expectedProfile == ProfileRepository.activeProfileId &&
            RecordingPlatform.available && RecordingPlatform.canScheduleExact() &&
            program.startMs > LiveTvClock.nowMs() && program.stopMs > program.startMs && guideStartMs > 0 &&
            CalendarGuideSessions.currentChannel(channel.key) == channel
        if (owner.isBlank() || owner.length > 256 || tag.isBlank() || tag.length > 512)
            return@withContext CalendarPlanCommitResult.Rejected(CalendarPlanRejection.LIMIT)
        if (!RecordingPlatform.available) return@withContext CalendarPlanCommitResult.Rejected(CalendarPlanRejection.UNAVAILABLE)
        if (!RecordingPlatform.canScheduleExact()) return@withContext CalendarPlanCommitResult.Rejected(CalendarPlanRejection.PERMISSION)
        mutex.withLock {
            loadLocked()
            if (!calendarStateReadable) return@withLock CalendarPlanCommitResult.Rejected(CalendarPlanRejection.WRITE_FAILED)
            if (program.startMs <= LiveTvClock.nowMs()) return@withLock CalendarPlanCommitResult.Rejected(CalendarPlanRejection.PAST)
            if (!admitted()) return@withLock CalendarPlanCommitResult.Rejected(CalendarPlanRejection.STALE)
            calendarReceipts.firstOrNull { it.tag == tag }?.let { receipt ->
                val queued = _schedules.value.firstOrNull { it.id == receipt.scheduleId }
                if (queued != null) {
                    if (queued.calendarPlanOwner != owner || queued.calendarPlanTag != tag)
                        return@withLock CalendarPlanCommitResult.Rejected(CalendarPlanRejection.STALE)
                    calendarArmFailure(queued, ::admitted)?.let { return@withLock it }
                }
                return@withLock CalendarPlanCommitResult.AlreadyPresent(receipt.scheduleId)
            }
            _schedules.value.firstOrNull { it.calendarPlanTag == tag ||
                it.channel.key == ChannelPlacement.baseKeyOf(channel.key) && (it.startMs == program.startMs || it.guideStartMs == guideStartMs) }?.let {
                if (it.calendarPlanTag == tag && it.calendarPlanOwner != owner)
                    return@withLock CalendarPlanCommitResult.Rejected(CalendarPlanRejection.STALE)
                if (it.calendarPlanOwner == owner && it.calendarPlanTag == tag)
                    calendarArmFailure(it, ::admitted)?.let { failure -> return@withLock failure }
                return@withLock CalendarPlanCommitResult.AlreadyPresent(it.id)
            }
            if (_schedules.value.size >= 4096) return@withLock CalendarPlanCommitResult.Rejected(CalendarPlanRejection.LIMIT)
            val prepared = prepare(channel, program, null, guideStartMs, startImmediately = false).first
                ?: return@withLock CalendarPlanCommitResult.Rejected(CalendarPlanRejection.PAST)
            val futurePre = (program.startMs - LiveTvClock.nowMs() - 1_000L).coerceAtLeast(0L)
            val queued = prepared.copy(preMs = minOf(prepared.preMs, futurePre), calendarPlanOwner = owner, calendarPlanTag = tag)
            val schedules = (_schedules.value + queued).sortedBy { it.startMs }
            val receipts = (calendarReceipts + CalendarReceipt(tag, queued.id)).takeLast(100)
            if (!LiveTvFiles.writeSmallAtomic(LiveTvDirs.STATE, FILE, encodedState(schedules, receipts), ::admitted)) {
                val reason = when {
                    program.startMs <= LiveTvClock.nowMs() -> CalendarPlanRejection.PAST
                    !RecordingPlatform.canScheduleExact() -> CalendarPlanRejection.PERMISSION
                    !current() -> CalendarPlanRejection.STALE
                    else -> CalendarPlanRejection.WRITE_FAILED
                }
                return@withLock CalendarPlanCommitResult.Rejected(reason)
            }
            calendarReceipts = receipts
            _schedules.value = schedules
            // Unlike arm(), this path can never open the provider inline if the clock passes
            // the clamped lead point during persistence. The normal alarm owns that work.
            calendarArmFailure(queued, ::admitted)?.let { return@withLock it }
            CalendarPlanCommitResult.Created(queued.id)
        }
    }

    private fun calendarArmFailure(schedule: RecordingSchedule, current: () -> Boolean): CalendarPlanCommitResult.Rejected? {
        if (!RecordingPlatform.canScheduleExact()) return CalendarPlanCommitResult.Rejected(CalendarPlanRejection.PERMISSION)
        if (!current()) return CalendarPlanCommitResult.Rejected(CalendarPlanRejection.STALE)
        val at = maxOf(RecordingRules.fireTime(schedule), LiveTvClock.nowMs() + 1_000L)
        val armed = runCatching { RecordingPlatform.scheduleCalendarAlarm(schedule.id, at, current) }.getOrDefault(false)
        return if (armed) null else CalendarPlanCommitResult.Rejected(
            if (RecordingPlatform.canScheduleExact()) CalendarPlanRejection.UNAVAILABLE else CalendarPlanRejection.PERMISSION)
    }

    /** Removing a Calendar series plan cannot cancel a user's unrelated or already-started job. */
    internal suspend fun cancelCalendarPlan(owner: String, current: () -> Boolean): Boolean = withContext(Dispatchers.Default) {
        val context = currentCoroutineContext()
        mutex.withLock {
            loadLocked()
            if (!calendarStateReadable) return@withLock false
            if (!context.isActive || !current()) return@withLock false
            val now = LiveTvClock.nowMs()
            val gone = _schedules.value.filter { it.calendarPlanOwner == owner && it.startMs > now &&
                RecordingRules.fireTime(it) > now && LiveTvRecorder.activeFor(it.channel.key) == null }
            if (gone.isEmpty()) return@withLock true
            val remaining = _schedules.value - gone.toSet()
            if (!LiveTvFiles.writeSmallAtomic(LiveTvDirs.STATE, FILE, encodedState(remaining),
                    { context.isActive && current() && gone.all {
                        it in _schedules.value && it.startMs > LiveTvClock.nowMs() &&
                            RecordingRules.fireTime(it) > LiveTvClock.nowMs() && LiveTvRecorder.activeFor(it.channel.key) == null
                    } })) return@withLock false
            _schedules.value = remaining
            gone.forEach { RecordingPlatform.cancelAlarm(it.id) }
            true
        }
    }

    private suspend fun resolveGuide(s: RecordingSchedule): RecordingSchedule =
        optionalGuideDetails {
            val offset = if (s.guideStartMs == null) LiveTvPreferences.currentSettings().epgOffsetMinutes * 60_000L else 0L
            s.withGuideDetails(offset, LiveTvRepository::programDetails)
        } ?: s

    /** Puts a show in the list (unless that airing is already in it) and sets its alarm. */
    /** Returns false only when it couldn't be saved. */
    private suspend fun insert(schedule: RecordingSchedule, matchKeyword: Boolean = false): Boolean {
        val s = resolveGuide(schedule)
        mutex.withLock {
            if (_schedules.value.any {
                    it.channel.key == s.channel.key && (it.startMs == s.startMs ||
                        matchKeyword && s.guideStartMs != null && it.guideStartMs == s.guideStartMs)
                }) return true
            val queued = if (matchKeyword) {
                val rule = _series.value.firstOrNull { it.id == s.seriesId && it.matchKeyword } ?: return true
                if (s.startMs <= LiveTvClock.nowMs() || s.guideStartMs in rule.skippedStarts ||
                    LiveTvRecorder.recordings.value.any { it.channelKey == s.channel.key && it.programStartMs == s.startMs }
                ) return true
                val (pre, post) = paddingFor(rule.id)
                s.copy(preMs = pre, postMs = post)
            } else s
            if (!changed { _schedules.value = (_schedules.value + queued).sortedBy { it.startMs } }) return false
            arm(queued)
            return true
        }
    }

    /**
     * The recording for [program] and the message to show; null when it records straight away
     * (on now, no catch-up) or can't record.
     */
    private fun prepare(
        channel: LiveChannel,
        program: EpgProgram,
        seriesId: String?,
        guideStartMs: Long? = program.startMs,
        startImmediately: Boolean = true,
    ): Pair<RecordingSchedule?, String> {
        val now = LiveTvClock.nowMs()
        val (preMs, postMs) = paddingFor(seriesId)
        val useCatchup = channel.catchup != null && channel.catchup.days > 0 &&
            (channel.stalker == null || (!program.stalkerProgramId.isNullOrBlank() && program.stalkerSourceIdentity != null &&
                program.stalkerSourceIdentity == channel.stalker.sourceIdentity))
        val title = RecordingRules.cleanTitle(program.title)
        if (program.stopMs <= now && !useCatchup) return null to LiveTvRecorder.text("That show has already been on") { getString(Res.string.livetv_rec_schedule_already_on) }
        val s = RecordingSchedule(
            id = if (startImmediately) "s${now}_${program.startMs.hashCode()}" else "s${Uuid.random()}",
            channel = ChannelSnapshot.of(channel),
            title = title,
            episode = program.episode,
            description = program.description,
            startMs = program.startMs,
            stopMs = program.stopMs,
            useCatchup = useCatchup,
            seriesId = seriesId,
            preMs = preMs,
            postMs = postMs,
            stalkerProgramId = program.stalkerProgramId,
            stalkerSourceIdentity = program.stalkerSourceIdentity,
            isNew = RecordingRules.isNewTitle(program.title),
            guideStartMs = guideStartMs ?: 0L,
        )
        if (startImmediately && !useCatchup && now >= program.startMs) {
            // An earlier show's extra time can still be using the channel: wait for it, as a
            // scheduled recording does.
            val active = LiveTvRecorder.activeFor(channel.key)
            if (active != null && active.programStartMs != program.startMs) {
                val shortened = giveWay(active, s)
                val retryAt = minOf(program.stopMs,
                    if (shortened != null) maxOf(shortened, now) + AFTER_STOP_MS
                    else maxOf(active.stopAtMs, now + QUEUE_WAIT_MS))
                val whenText = com.nuvio.app.core.format.formatLocalDateTime(program.startMs)
                return s.copy(nextTryMs = retryAt) to LiveTvRecorder.text("Set to record \"$title\" ($whenText)") {
                    getString(Res.string.livetv_rec_schedule_set, title, whenText)
                }
            }
            scope.launch {
                immediateStartLock.withLock {
                    if (LiveTvRecorder.activeFor(channel.key) != null) return@withLock
                    val full = resolveGuide(s)
                    LiveTvRecorder.start(channel, channel.url, title, full.episode, full.description,
                        program.startMs, program.stopMs, RecordingRules.recordNowStop(program.stopMs, postMs),
                        onFinished = { seriesId?.let { keepOnlyNewest(it) } }, seriesId = seriesId)
                }
            }
            return null to LiveTvRecorder.text("Recording \"$title\" now") { getString(Res.string.livetv_rec_schedule_recording_now, title) }
        }
        val clash = RecordingRules.clashWith(s, _schedules.value)
        val whenText = com.nuvio.app.core.format.formatLocalDateTime(program.startMs)
        return s to when {
            clash != null -> LiveTvRecorder.text("Set to record \"$title\" ($whenText). It overlaps \"${clash.title}\"; your account may only allow one at a time.") {
                getString(Res.string.livetv_rec_schedule_set_clash, title, whenText, clash.title)
            }
            useCatchup && program.stopMs <= now -> LiveTvRecorder.text("Saving \"$title\" from catch-up") { getString(Res.string.livetv_rec_schedule_saving_catchup, title) }
            useCatchup -> LiveTvRecorder.text("Set to record \"$title\" ($whenText). It's saved from catch-up after it ends.") {
                getString(Res.string.livetv_rec_schedule_set_catchup, title, whenText)
            }
            else -> LiveTvRecorder.text("Set to record \"$title\" ($whenText)") { getString(Res.string.livetv_rec_schedule_set, title, whenText) }
        }
    }

    /** Cancels a scheduled show. */
    fun cancel(channelKey: String, startMs: Long) {
        scope.launch {
            mutex.withLock {
                val gone = _schedules.value.filter { it.channel.key == ChannelPlacement.baseKeyOf(channelKey) && it.startMs == startMs }
                if (changedOrNotice {
                        gone.forEach { markSeenLocked(it) }
                        _schedules.value = _schedules.value - gone.toSet()
                    }) gone.forEach { RecordingPlatform.cancelAlarm(it.id) }
            }
        }
    }

    fun cancel(id: String) {
        scope.launch {
            mutex.withLock {
                val gone = _schedules.value.firstOrNull { it.id == id } ?: return@withLock
                if (changedOrNotice {
                        markSeenLocked(gone)
                        _schedules.value = _schedules.value.filterNot { it.id == id }
                    }) RecordingPlatform.cancelAlarm(gone.id)
            }
        }
    }

    /**
     * Record series: every episode of this show's title on this channel ([newOnly]: only the
     * airings the guide marks as new). The airing it was picked from is recorded too when it
     * counts (it may be on now), so a later repeat of that episode isn't recorded instead.
     */
    fun addSeries(channel: LiveChannel, program: EpgProgram, newOnly: Boolean = false, onResult: (String) -> Unit = {}) {
        val title = RecordingRules.cleanTitle(program.title)
        seriesFor(channel.key, title)?.let {
            onResult(LiveTvRecorder.text("\"$title\" is already set to record") { getString(Res.string.livetv_rec_schedule_series_already, title) })
            return
        }
        val keep = LiveTvPreferences.currentSettings().recordSeriesKeep.coerceAtLeast(0)
        val rule = SeriesRule("r${LiveTvClock.nowMs()}", ChannelSnapshot.of(channel), title, keepLast = keep, newOnly = newOnly)
        val takePicked = program.stopMs > LiveTvClock.nowMs() && (!newOnly || RecordingRules.isNewTitle(program.title))
        val message = if (newOnly) LiveTvRecorder.text("Recording new episodes of \"$title\" on ${channel.name}") {
            getString(Res.string.livetv_rec_schedule_series_new, title, channel.name)
        } else LiveTvRecorder.text("Recording every \"$title\" on ${channel.name}") {
            getString(Res.string.livetv_rec_schedule_series_all, title, channel.name)
        }
        scope.launch {
            val saved = mutex.withLock { changed { _series.value = _series.value + rule } }
            onResult(if (saved) message else saveFailedText())
            if (!saved) return@launch
            if (takePicked) {
                val (s, _) = prepare(channel, program, rule.id)
                s?.let { insert(it) }
                if (s == null) RecordingRules.episodeKey(program.episode)?.let { ep ->
                    // Recording now: remember the episode, so its repeats are skipped.
                    mutex.withLock {
                        _series.value = _series.value.map { r -> if (r.id == rule.id) r.copy(seen = r.seen + ep) else r }
                        save()
                    }
                }
            }
            expandSeries()
        }
    }

    /** Schedules future guide titles containing [keyword] on this channel. */
    suspend fun addKeyword(channel: LiveChannel, keyword: String): KeywordRecordingResult = withContext(Dispatchers.Default) {
        val rule = SeriesRule("r${Uuid.random()}", ChannelSnapshot.of(channel), RecordingRules.keywordPhrase(keyword), matchKeyword = true)
        if (rule.keyword.isEmpty()) return@withContext KeywordRecordingResult.INVALID
        mutex.withLock {
            loadLocked()
            if (_series.value.any { it.matchKeyword && it.channel.key == ChannelPlacement.baseKeyOf(channel.key) && it.keyword == rule.keyword }) {
                return@withContext KeywordRecordingResult.ALREADY_EXISTS
            }
            if (!changed { _series.value = _series.value + rule }) return@withContext KeywordRecordingResult.NOT_SAVED
        }
        scope.launch { expandSeries() }
        KeywordRecordingResult.ADDED
    }

    /** New episodes only, or every episode, for a series. */
    fun setNewOnly(seriesId: String, newOnly: Boolean) {
        scope.launch {
            mutex.withLock {
                if (_series.value.any { it.id == seriesId && it.matchKeyword }) return@launch
                // New only: repeats it already set that haven't started go.
                val now = LiveTvClock.nowMs()
                val gone = if (!newOnly) emptyList()
                    else _schedules.value.filter { it.seriesId == seriesId && it.startMs > now && it.isNew == false }
                if (!changedOrNotice {
                        _series.value = _series.value.map { if (it.id == seriesId) it.copy(newOnly = newOnly) else it }
                        _schedules.value = _schedules.value - gone.toSet()
                    }) return@launch
                gone.forEach { RecordingPlatform.cancelAlarm(it.id) }
            }
            if (!newOnly) expandSeries()
        }
    }

    /**
     * A series' own extra time before / after each episode, in minutes (-1 = the Recordings
     * setting). Episodes it has already set that haven't started yet move to the new times.
     */
    fun setPadding(seriesId: String, preMin: Int, postMin: Int) {
        scope.launch {
            val moved = mutex.withLock {
                var updated = emptyMap<String, RecordingSchedule>()
                val saved = changedOrNotice {
                    _series.value = _series.value.map { if (it.id == seriesId) it.copy(preMin = preMin, postMin = postMin) else it }
                    val (pre, post) = paddingFor(seriesId)
                    updated = _schedules.value
                        .filter { it.seriesId == seriesId && (it.preMs != pre || it.postMs != post) }
                        .associate { it.id to it.copy(preMs = pre, postMs = post) }
                    if (updated.isNotEmpty()) _schedules.value = _schedules.value.map { updated[it.id] ?: it }
                }
                if (saved) updated.values.toList() else emptyList()
            }
            moved.forEach { RecordingPlatform.cancelAlarm(it.id); arm(it) }
        }
    }

    // ------------------------------------------------------------------ backup channels

    /** Turns a series' backup channels off (or back to automatic). */
    fun setBackupsOff(seriesId: String, off: Boolean) {
        scope.launch {
            mutex.withLock {
                changedOrNotice { _series.value = _series.value.map { if (it.id == seriesId) it.copy(backupsOff = off) else it } }
            }
        }
    }

    /** Ticks ([use]) or unticks one copy in a series' Backup channels; ticking one also turns backups on. */
    fun setBackupUsed(seriesId: String, channelKey: String, use: Boolean) {
        scope.launch {
            mutex.withLock {
                changedOrNotice {
                    _series.value = _series.value.map { r ->
                        if (r.id != seriesId) r
                        else if (use) r.copy(backupsOff = false, backupSkip = r.backupSkip - channelKey)
                        else r.copy(backupSkip = (r.backupSkip + channelKey).distinct())
                    }
                }
            }
        }
    }

    /**
     * The same channel in your other playlists, for a series' Backup channels: found by name the way
     * the Backups list finds them (quality tags ignored, other local stations, locked groups and
     * playlists this profile doesn't show left out), in your Channel order. Only copies with catch-up can be used.
     */
    suspend fun backupCopies(rule: SeriesRule): List<SeriesBackupCopy> = withContext(Dispatchers.Default) {
        val channels = LiveTvRepository.channels.value
        val main = channels.firstOrNull { it.key == rule.channel.key } ?: freshChannel(rule.channel)
        // Another country or language airs differently, so only copies like this channel record for it.
        val stations = com.nuvio.app.features.livetv.model.LiveStationIndex.forChannels(channels)
        val copies = stations.copiesFor(main.key).toHashSet()
        if (copies.isEmpty()) return@withContext emptyList()
        val settings = LiveTvPreferences.currentSettings()
        val user = LiveTvPreferences.currentUserState()
        val locked = user.lockedGroups
        val names = LiveTvPreferences.currentPlaylists().associate { it.id to it.name }
        val found = channels.asSequence()
            .filter { it.sourceId != main.sourceId && !com.nuvio.app.features.livetv.model.BackupOrder.isAddon(it) }
            .filter { !user.hidesPlaylistOf(it) }
            .filter { ChannelPlacement.baseKeyOf(it.key) in copies && stations.sameAirings(main.key, it.key) }
            .filter { !com.nuvio.app.features.livetv.parental.ParentalControls.isLocked(it.groupId, it.group, settings, locked) }
            .distinctBy { ChannelPlacement.baseKeyOf(it.key) }
            .toList()
        com.nuvio.app.features.livetv.model.BackupOrder.organize(found, settings, names) { it }.flatMap { it.channels }.map { c ->
            val days = c.catchup?.days ?: 0
            SeriesBackupCopy(
                channel = c,
                playlistName = names[c.sourceId] ?: c.sourceName,
                catchupDays = days,
                usable = days > 0,
                skipped = ChannelPlacement.baseKeyOf(c.key) in rule.backupSkip,
            )
        }
    }

    /**
     * A series episode whose catch-up failed on its channel (out of tries, or no catch-up there any
     * more): sets it again on the series' next backup copy, with a fresh set of tries. False when
     * there's none left to try (backups off, none found, none with catch-up that still keeps it).
     */
    private suspend fun tryBackup(s: RecordingSchedule): Boolean {
        if (!s.useCatchup) return false
        val rule = _series.value.firstOrNull { it.id == s.seriesId } ?: return false
        if (rule.matchKeyword || rule.backupsOff) return false
        val now = LiveTvClock.nowMs()
        val tried = (s.tried + s.channel.key).distinct()
        val copies = runCatching { backupCopies(rule) }.getOrDefault(emptyList())
            .filter { it.usable && !it.skipped && ChannelPlacement.baseKeyOf(it.channel.key) !in tried }
        for (copy in copies) {
            val ch = copy.channel
            // The provider has to still keep the show.
            if (s.stopMs + copy.catchupDays * 24L * 60 * 60_000L - 60 * 60_000L <= now) continue
            // The same airing in this copy's own guide (its times can be a few minutes off).
            val listing = runCatching { LiveTvRepository.channelSchedule(ch.key, s.startMs - 45 * 60_000L, s.stopMs + 45 * 60_000L) }
                .getOrDefault(emptyList())
                .filter { RecordingRules.normalizeTitle(it.title) == rule.norm }
                .minByOrNull { kotlin.math.abs(it.startMs - s.startMs) }
                ?.takeIf { kotlin.math.abs(it.startMs - s.startMs) <= 30 * 60_000L }
            val next = s.copy(
                id = "s${Uuid.random()}",
                channel = ChannelSnapshot.of(ch),
                startMs = listing?.startMs ?: s.startMs,
                stopMs = listing?.stopMs ?: s.stopMs,
                attempts = 0,
                nextTryMs = now,
                stalkerProgramId = listing?.stalkerProgramId,
                stalkerSourceIdentity = listing?.stalkerSourceIdentity,
                tried = tried,
            )
            val added = mutex.withLock {
                val rest = _schedules.value.filterNot { it.id == s.id }
                if (rest.any { it.channel.key == next.channel.key && it.startMs == next.startMs }) return@withLock false
                _schedules.value = (rest + next).sortedBy { it.startMs }
                save()
                arm(next)
                true
            }
            if (!added) continue
            val from = LiveTvPreferences.currentPlaylists().firstOrNull { it.id == s.channel.sourceId }?.name ?: s.channel.name
            val message = runCatching {
                org.jetbrains.compose.resources.getString(Res.string.livetv_series_backup_switching, s.title, from, copy.playlistName)
            }.getOrDefault("\"${s.title}\": saving it from ${copy.playlistName}")
            RecordingNotices.show(message)
            com.nuvio.app.features.livetv.model.LiveTvLoadReport.add("Scheduled recording: $message")
            return true
        }
        return false
    }

    /** Stops a series rule (and cancels the airings it set that haven't started). */
    fun removeSeries(id: String) {
        scope.launch {
            mutex.withLock {
                val gone = _schedules.value.filter { it.seriesId == id }
                if (changedOrNotice {
                        _series.value = _series.value.filterNot { it.id == id }
                        _schedules.value = _schedules.value - gone.toSet()
                    }) gone.forEach { RecordingPlatform.cancelAlarm(it.id) }
            }
        }
    }

    /** "Keep the last N" for a series. */
    fun setKeep(seriesId: String, keepLast: Int) {
        scope.launch {
            // Not saved: nothing is deleted either.
            val saved = mutex.withLock {
                changedOrNotice { _series.value = _series.value.map { if (it.id == seriesId) it.copy(keepLast = keepLast) else it } }
            }
            if (saved) keepOnlyNewest(seriesId)
        }
    }

    /** Deletes a series' older recordings past its "keep the last N". */
    private fun keepOnlyNewest(seriesId: String) {
        val keep = _series.value.firstOrNull { it.id == seriesId }?.keepLast ?: return
        if (keep <= 0) return
        LiveTvRecorder.recordings.value
            // Only finished recordings count: a failed one must not push out a good one.
            .filter { it.seriesId == seriesId && it.status == RecordingStatus.DONE }
            .sortedByDescending { it.programStartMs.takeIf { s -> s > 0 } ?: it.startedAtMs }
            .drop(keep)
            .filterNot { it.keepForever }
            .forEach { LiveTvRecorder.delete(it.id) }
    }

    // ------------------------------------------------------------------ series

    private suspend fun expandSeries() = expandLock.withLock {
        val rules = _series.value
        if (rules.isEmpty()) return@withLock
        val now = LiveTvClock.nowMs()
        val guideOffset = LiveTvPreferences.currentSettings().epgOffsetMinutes * 60_000L
        for (rule in rules) {
            val channel = freshChannel(rule.channel)
            if (rule.matchKeyword) {
                expandKeyword(rule, channel, now, guideOffset)
                continue
            }
            // Episodes set in this pass (each one is in the list before the next airing is looked at).
            val setNow = mutableSetOf<String>()
            val listings = runCatching { LiveTvRepository.channelSchedule(rule.channel.key, now, now + 7L * 24 * 3_600_000L) }.getOrDefault(emptyList())
            val airings = listings.filter { RecordingRules.normalizeTitle(it.title) == rule.norm && it.stopMs > now }
            // An episode that moved in the guide: drop the old time, and the loop sets the new one.
            mutex.withLock {
                val moved = movedAirings(_schedules.value, rule, listings, airings, now)
                if (moved.isNotEmpty()) {
                    if (changedOrNotice { _schedules.value = _schedules.value - moved.toSet() }) moved.forEach { RecordingPlatform.cancelAlarm(it.id) }
                }
            }
            airings.forEach { p ->
                // New episodes only: repeats (airings without the guide's NEW mark) are left out.
                if (rule.newOnly && !RecordingRules.isNewTitle(p.title)) return@forEach
                // The episode by its number from the guide: a repeat of one recorded before (even
                // one deleted since) or already set is skipped. Airings without a number are all recorded.
                val ep = RecordingRules.episodeKey(p.episode)
                val current = _series.value.firstOrNull { it.id == rule.id } ?: return@forEach
                val recordings = LiveTvRecorder.recordings.value
                val already = _schedules.value.any { it.channel.key == rule.channel.key && it.startMs == p.startMs } ||
                    recordings.any { it.channelKey == rule.channel.key && it.programStartMs == p.startMs } ||
                    (ep != null && (ep in current.seen || ep in setNow ||
                        _schedules.value.any { it.seriesId == rule.id && RecordingRules.episodeKey(it.episode) == ep } ||
                        recordings.any {
                            (it.seriesId == rule.id || it.channelKey == rule.channel.key) && RecordingRules.episodeKey(it.episode) == ep &&
                                RecordingRules.normalizeTitle(it.title) == rule.norm
                        }))
                if (already || p.startMs <= now) return@forEach
                ep?.let { setNow.add(it) }
                prepare(channel, p, rule.id).first?.let { insert(it) }
            }
        }
    }

    /**
     * Series episodes still waiting whose time now holds something else in the guide, while the
     * same episode is listed at another time (the TV app's rule), or whose time now holds a
     * different episode of the show, so that one can be set there. An old time with no listing at
     * all is left alone: the guide may be incomplete.
     */
    internal fun movedAirings(
        schedules: List<RecordingSchedule>, rule: SeriesRule, listings: List<EpgProgram>, airings: List<EpgProgram>, now: Long,
    ): List<RecordingSchedule> = schedules.filter { s ->
        val ep = RecordingRules.episodeKey(s.episode)
        s.seriesId == rule.id && ep != null && s.channel.key == rule.channel.key && s.startMs > now &&
            s.attempts == 0 && s.nextTryMs == 0L && run {
                val here = airings.filter { it.startMs == s.startMs }
                if (here.isNotEmpty()) here.all { airing -> RecordingRules.episodeKey(airing.episode).let { it != null && it != ep } }
                else listings.any { it.startMs <= s.startMs && s.startMs < it.stopMs } &&
                    airings.any {
                        it.startMs > now && RecordingRules.episodeKey(it.episode) == ep &&
                            (!rule.newOnly || RecordingRules.isNewTitle(it.title))
                    }
            }
    }

    private suspend fun expandKeyword(rule: SeriesRule, channel: LiveChannel, now: Long, guideOffset: Long) {
        val from = now - guideOffset
        val listings = runCatching {
            LiveTvRepository.programsIn(listOf(channel.key), from, from + RecordingRules.KEYWORD_LOOKAHEAD_MS)[channel.key].orEmpty()
        }.getOrDefault(emptyList())
        for (listing in listings) {
            val program = RecordingRules.keywordAiring(rule, listing, now, guideOffset) ?: continue
            if (isScheduled(channel.key, program) || LiveTvRecorder.recordings.value.any {
                    it.channelKey == channel.key && it.programStartMs == program.startMs
                }) continue
            // Keep the stored guide time for details and cancellation, even when the display is shifted.
            val schedule = prepare(channel, program, rule.id, guideStartMs = listing.startMs, startImmediately = false).first ?: continue
            insert(schedule, matchKeyword = true)
        }
    }

    /** Sets the next week of airings of each repeating recording. */
    private suspend fun expandRepeats() {
        val rules = _repeats.value
        if (rules.isEmpty()) return
        val now = LiveTvClock.nowMs()
        val zone = com.nuvio.app.features.livetv.data.LiveTvTimeZones.SYSTEM
        val today = com.nuvio.app.features.livetv.data.CivilTime.at(now, zone)
        val todayDays = com.nuvio.app.features.livetv.data.CivilTime.daysFromCivil(today.year, today.month, today.day)
        for (rule in rules) {
            val channel = freshChannel(rule.channel)
            for (ahead in 0..7) {
                val epochDay = todayDays + ahead
                if (RecordingRules.weekday(epochDay) !in rule.days) continue
                val date = com.nuvio.app.features.livetv.data.CivilTime.atUtc(epochDay * 86_400_000L)
                val start = com.nuvio.app.features.livetv.data.CivilTime.toEpochMs(
                    date.year, date.month, date.day, rule.minuteOfDay / 60, rule.minuteOfDay % 60, 0, zone)
                // Only airings still to come (one on now is recorded by the alarm already set).
                if (start <= now || start in rule.skipped) continue
                if (_schedules.value.any { it.channel.key == rule.channel.key && it.startMs == start }) continue
                if (LiveTvRecorder.recordings.value.any { it.channelKey == rule.channel.key && it.programStartMs == start }) continue
                val program = EpgProgram(startMs = start, stopMs = start + rule.lengthMin * 60_000L, title = rule.title)
                prepare(channel, program, rule.id, guideStartMs = null).first?.let { insert(it) }
            }
        }
    }

    // ------------------------------------------------------------------ alarms

    /** When a schedule will start: recording, or saving from catch-up (for the Recordings screen). */
    fun startsAt(s: RecordingSchedule): Long = RecordingRules.fireTime(s)

    private fun armAll() {
        val now = LiveTvClock.nowMs()
        _schedules.value.forEach { s ->
            if (!s.useCatchup && s.stopMs < now) {
                // Missed while the phone was off.
                scope.launch { drop(s, LiveTvRecorder.text("\"${s.title}\" was missed (the phone was off or asleep)") { getString(Res.string.livetv_rec_schedule_missed_off, s.title) }) }
            } else arm(s)
        }
    }

    /**
     * Anything whose time has already passed but is still waiting (its alarm came late or not at
     * all) starts now. Called when the Recordings screen opens.
     */
    fun fireOverdue() {
        val now = LiveTvClock.nowMs()
        _schedules.value.filter { RecordingRules.fireTime(it) < now - 60_000L }.forEach { fire(it.id) }
    }

    /** Starts [waiting] the moment the recording [earlierId] ends. Its own retry stays set in case. */
    private fun startWhenEnded(earlierId: String, waiting: RecordingSchedule) {
        scope.launch {
            LiveTvRecorder.recordings.first { list -> list.none { it.id == earlierId && it.isRecording } }
            val due = mutex.withLock {
                // Gone or changed since: started by its retry, edited or cancelled.
                if (waiting !in _schedules.value) return@withLock false
                val ready = waiting.copy(nextTryMs = LiveTvClock.nowMs())
                _schedules.value = _schedules.value.map { if (it == waiting) ready else it }
                save()
                true
            }
            if (due) fire(waiting.id)
        }
    }

    private fun arm(s: RecordingSchedule) {
        val at = RecordingRules.fireTime(s)
        if (at <= LiveTvClock.nowMs()) { fire(s.id); return }
        runCatching { RecordingPlatform.scheduleAlarm(s.id, at) }
    }

    /** An alarm went off (or a time already passed): start the recording or the download. */
    fun fire(id: String) {
        scope.launch {
            // Always: it waits for a read of the saved schedules that's still going on.
            load()
            val pending = _schedules.value.firstOrNull { it.id == id } ?: run { LiveTvRecorder.stopServiceIfIdle(); return@launch }
            val s = resolveGuide(pending)
            if (_schedules.value.none { it == pending }) { LiveTvRecorder.stopServiceIfIdle(); return@launch }
            val matchKeyword = _series.value.any { it.id == s.seriesId && it.matchKeyword }
            val now = LiveTvClock.nowMs()
            com.nuvio.app.features.livetv.model.LiveTvLoadReport.add("Scheduled recording \"${s.title}\" on ${s.channel.name} is due" + (if (s.useCatchup) " (saved from catch-up)" else "") +
                (if (now > s.startMs - s.pre + 2 * 60_000L && now < s.stopMs) ", ${(now - (s.startMs - s.pre)) / 60_000} min late" else ""))
            if (!s.useCatchup) {
                if (now >= s.stopMs) { drop(s, LiveTvRecorder.text("\"${s.title}\" was missed") { getString(Res.string.livetv_rec_schedule_missed, s.title) }); return@launch }
                // Too early (the alarm came early): set it again.
                if (now < s.startMs - s.pre - 60_000L || (matchKeyword && now < s.nextTryMs)) {
                    arm(s); LiveTvRecorder.stopServiceIfIdle(); return@launch
                }
                val channel = freshChannel(s.channel)
                val startRecording = {
                    LiveTvRecorder.start(channel, channel.url, s.title, s.episode, s.description, s.startMs, s.stopMs, s.stopMs + s.post,
                        onFinished = { rec ->
                            s.seriesId?.let { keepOnlyNewest(it) }
                            RecordingNotices.show(if (rec.status == RecordingStatus.FAILED) LiveTvRecorder.text("\"${s.title}\" couldn't be recorded: ${rec.problem ?: "unknown problem"}") {
                                getString(Res.string.livetv_rec_schedule_couldnt_record, s.title,
                                    rec.problem ?: LiveTvRecorder.text("unknown problem") { getString(Res.string.livetv_rec_unknown_problem) })
                            } else LiveTvRecorder.text("\"${s.title}\" was recorded") { getString(Res.string.livetv_rec_schedule_recorded, s.title) })
                        }, seriesId = s.seriesId)
                }
                var failed = false
                val started = mutex.withLock {
                    if (pending !in _schedules.value) { LiveTvRecorder.stopServiceIfIdle(); return@launch }
                    val recording = startRecording()
                    failed = recording.status == RecordingStatus.FAILED
                    // One live recording per channel: an earlier show's extra time can still be
                    // using it. Keep this one and try again while it can still be recorded.
                    val retry = if (recording.isRecording && recording.programStartMs != s.startMs) {
                        // Just after it stops, not at that moment: it is still closing then.
                        val stopAt = giveWay(recording, s) ?: recording.stopAtMs
                        val retryAt = minOf(s.stopMs, maxOf(stopAt, LiveTvClock.nowMs()) + AFTER_STOP_MS)
                        s.copy(nextTryMs = retryAt)
                    } else null
                    _schedules.value = _schedules.value.mapNotNull { if (it == pending) retry else it }
                    save()
                    retry?.let {
                        arm(it)
                        // Don't sit out the retry's margin: start this one as the earlier one ends.
                        if (LiveTvRecorder.recordings.value.any { r -> r.id == recording.id && r.isRecording }) {
                            startWhenEnded(recording.id, it)
                        }
                    }
                    retry == null
                }
                if (!started) { LiveTvRecorder.stopServiceIfIdle(); return@launch }
                if (!matchKeyword) markSeen(s)
                // A start that failed has already said so: don't replace that notice, and don't stay
                // on screen as "recording" for it.
                if (failed) LiveTvRecorder.stopServiceIfIdle()
                else RecordingNotices.show(LiveTvRecorder.text("Recording \"${s.title}\" on ${channel.name}") { getString(Res.string.livetv_rec_schedule_recording_on, s.title, channel.name) })
                if (_repeats.value.any { it.id == s.seriesId }) expandRepeats()
                return@launch
            }
            // Catch-up: download the whole show.
            val channel = freshChannel(s.channel)
            val catchup = channel.catchup ?: s.channel.catchup
            val settings = LiveTvPreferences.currentSettings()
            val playlist = LiveTvPreferences.currentPlaylists().firstOrNull { it.id == channel.sourceId }
            // Not known yet: look it up first (as when watching), so the saved show is the right one.
            val zone = playlist?.catchupZone?.takeIf { it.isNotBlank() }
                ?: (if (ServerZones.canLookUp(channel, playlist)) kotlinx.coroutines.withTimeoutOrNull(10_000L) { ServerZones.learn(channel) } else null)
            // As when watching catch-up: the guide's shift off, the playlist's catch-up shift on.
            val guideSettings = if (matchKeyword && s.guideStartMs != null) {
                settings.copy(epgOffsetMinutes = ((s.startMs - s.guideStartMs) / 60_000L).toInt())
            } else settings
            val shift = LiveTvCatchup.shiftMs(guideSettings, channel, playlist)
            val archiveRef = channel.stalker?.takeIf { !s.stalkerProgramId.isNullOrBlank() && s.stalkerSourceIdentity != null &&
                s.stalkerSourceIdentity == it.sourceIdentity &&
                CatchupUrlBuilder.isAvailable(catchup, s.startMs, now) }
                ?.copy(kind = StalkerContentKind.ARCHIVE, command = "", programId = s.stalkerProgramId, sourceIdentity = s.stalkerSourceIdentity)
            val url = if (archiveRef != null) StalkerGateway.locator(channel.sourceId, archiveRef) else catchup?.let {
                // Same kind of link as watching (the catch-up setting): HLS comes as pieces, which
                // providers send at full speed; one long TS stream is often sent at viewing speed
                // or slower. The TS link stays as the fall-back if the HLS one sends nothing.
                CatchupUrlBuilder.build(channel.url, it, s.startMs - s.pre - shift, s.stopMs + s.post - shift, now,
                    preferHls = LiveTvCatchup.preferHls(settings, playlist, now), serverTimezone = zone)
            }
            if (url == null) {
                if (!tryBackup(s)) drop(s, LiveTvRecorder.text("\"${s.title}\" couldn't be saved: this channel's catch-up isn't available") { getString(Res.string.livetv_rec_schedule_catchup_unavailable, s.title) })
                return@launch
            }
            // One catch-up download per provider at a time, oldest show first: most accounts allow
            // one connection, and a second download made the provider close the first part way
            // (back-to-back shows of a series each came out a few minutes short).
            val started = catchupStartLock.withLock {
                val now2 = LiveTvClock.nowMs()
                // An earlier show of this provider that's due, or waiting its turn (a retry after a
                // failure, half an hour away, doesn't hold the others up).
                val earlierWaiting = _schedules.value.any { o ->
                    o.id != s.id && o.useCatchup && o.channel.sourceId == channel.sourceId &&
                        o.startMs < s.startMs && o.stopMs + RecordingRules.CATCHUP_DELAY_MS <= now2 &&
                        RecordingRules.fireTime(o) <= now2 + QUEUE_WAIT_MS
                }
                if (LiveTvRecorder.catchupBusy(channel.sourceId) || earlierWaiting) return@withLock null
                if (!remove(s, required = pending.takeIf { matchKeyword })) return@withLock null
                if (!matchKeyword) markSeen(s)
                if (_repeats.value.any { it.id == s.seriesId }) scope.launch { expandRepeats() }
            val saving = LiveTvRecorder.start(
                channel, url, s.title, s.episode, s.description, s.startMs, s.stopMs,
                stopAtMs = now + (s.stopMs - s.startMs) * 3 + 30 * 60_000L,
                finite = true,
                fallbacks = if (archiveRef == null) CatchupUrlBuilder.alternatives(url, zone) else emptyList(),
                portalRef = archiveRef,
                seriesId = s.seriesId,
                // Cut off part way: the rest of the show, from a little before where it got to
                // (catch-up links often go by the minute, so a few seconds may repeat).
                resumeFrom = if (archiveRef != null) null else { doneMs ->
                    catchup?.let {
                        val from = s.startMs - s.pre - shift + doneMs - 30_000L
                        CatchupUrlBuilder.build(channel.url, it, from, s.stopMs + s.post - shift, LiveTvClock.nowMs(), preferHls = false, serverTimezone = zone)
                            // Carrying on happens in the TS download: an m3u8 channel's link in its TS form.
                            ?.let { link -> CatchupUrlBuilder.tsFallback(link) ?: link }
                    }
                },
                onFinished = { rec ->
                    if (rec.status != RecordingStatus.FAILED) {
                        s.seriesId?.let { keepOnlyNewest(it) }
                        RecordingNotices.show(LiveTvRecorder.text("\"${s.title}\" was saved from catch-up") { getString(Res.string.livetv_rec_schedule_saved_catchup, s.title) })
                        return@start
                    }
                    // No connection: that's not the show's fault, so it doesn't use up a try. It's
                    // tried again while the provider still keeps the show.
                    val offline = !RecordingPlatform.online() || looksOffline(rec)
                    val keptUntil = s.stopMs + (catchup?.days ?: 1).coerceAtLeast(1) * 24 * 60 * 60_000L - 60 * 60_000L
                    // A full drive is still full in half an hour: say why it failed now instead of
                    // quietly going round again.
                    val hopeless = !offline && storageProblem(rec)
                    val retryable = !hopeless && (offline || s.attempts < RecordingRules.MAX_TRIES)
                    if (retryable && LiveTvClock.nowMs() < keptUntil) {
                        LiveTvRecorder.delete(rec.id)
                        val retry = s.copy(attempts = if (offline) s.attempts else s.attempts + 1, nextTryMs = LiveTvClock.nowMs() + RecordingRules.RETRY_MS)
                        scope.launch {
                            mutex.withLock {
                                if (matchKeyword && _series.value.none { it.id == s.seriesId }) return@withLock
                                _schedules.value = (_schedules.value + retry).sortedBy { it.startMs }
                                save()
                                arm(retry)
                            }
                        }
                    } else {
                        // Out of tries here (or the provider no longer keeps it): the series' backup
                        // channels in other playlists, if it has any. The failed try goes once one takes over.
                        scope.launch {
                            if (!hopeless && !matchKeyword && tryBackup(s)) LiveTvRecorder.delete(rec.id)
                            else RecordingNotices.show(LiveTvRecorder.text("\"${s.title}\" couldn't be saved from catch-up: ${rec.problem ?: "unknown problem"}") {
                                getString(Res.string.livetv_rec_schedule_couldnt_save_catchup, s.title,
                                    rec.problem ?: LiveTvRecorder.text("unknown problem") { getString(Res.string.livetv_rec_unknown_problem) })
                            })
                        }
                    }
                }
            )
            RecordingResumeNotes.noteSchedule(saving.id, s)
            saving
            }
            if (started == null) {
                // Another download from this provider first: check again in a minute (not a try used up).
                val wait = s.copy(nextTryMs = LiveTvClock.nowMs() + QUEUE_WAIT_MS)
                mutex.withLock {
                    if (matchKeyword && pending !in _schedules.value) return@withLock
                    _schedules.value = _schedules.value.map { if (it.id == s.id) wait else it }
                    save()
                    arm(wait)
                }
                LiveTvRecorder.stopServiceIfIdle()
            } else if (started.status == RecordingStatus.FAILED) {
                LiveTvRecorder.stopServiceIfIdle()
            }
        }
    }

    /** Checking for and starting a catch-up download happen together (two alarms at once). */
    private val catchupStartLock = Mutex()

    /** A catch-up download waiting for another from the same provider checks again this often. */
    private const val QUEUE_WAIT_MS = 60_000L

    /** A show waiting for the channel's earlier recording tries again this long after it stops. */
    private const val AFTER_STOP_MS = 5_000L

    /** Failures that mean "no connection at all", not "the provider said no". */
    /** Failures a later try can't fix by itself: no room left to save to. */
    private fun storageProblem(rec: LiveTvRecording): Boolean =
        rec.problemCode == RecordingProblemCode.STORAGE || RecordingProblemCode.matchesStorage(rec.problem)

    private fun looksOffline(rec: LiveTvRecording): Boolean =
        rec.problemCode == RecordingProblemCode.OFFLINE || RecordingProblemCode.matchesOffline(rec.problem)

    /** The channel as it is now (its link may have changed), or as saved. */
    private fun freshChannel(saved: ChannelSnapshot): LiveChannel {
        val fresh = LiveTvRepository.channels.value.firstOrNull { it.key == saved.key } ?: return saved.toChannel()
        if (saved.stalker != null && fresh.stalker?.sourceIdentity != saved.stalker.sourceIdentity)
            return saved.toChannel() // Resolve refuses an old recording against a replacement portal.
        return fresh
    }

    /**
     * A series episode you cancelled by hand: remember it, so the next guide refresh doesn't set
     * it again. Call with the lock held.
     */
    private fun markSeenLocked(s: RecordingSchedule) {
        val id = s.seriesId ?: return
        if (_repeats.value.any { it.id == id }) {
            // A repeating recording's airing cancelled by hand: not set again.
            _repeats.value = _repeats.value.map { r ->
                if (r.id == id && s.startMs !in r.skipped) r.copy(skipped = (r.skipped + s.startMs).takeLast(60)) else r
            }
            return
        }
        if (_series.value.any { it.id == id && it.matchKeyword }) {
            val guideStart = s.guideStartMs ?: s.startMs
            val keepSince = LiveTvClock.nowMs() - RecordingRules.KEYWORD_LOOKAHEAD_MS
            // An overlapping keyword rule must also respect cancellation of this airing.
            _series.value = _series.value.map { rule ->
                if (rule.matchKeyword && rule.channel.key == s.channel.key && guideStart !in rule.skippedStarts) {
                    rule.copy(skippedStarts = rule.skippedStarts.filter { it >= keepSince } + guideStart)
                } else rule
            }
            return
        }
        val ep = RecordingRules.episodeKey(s.episode) ?: return
        _series.value = _series.value.map { r -> if (r.id == id && ep !in r.seen) r.copy(seen = (r.seen + ep).takeLast(500)) else r }
    }

    /** A series episode is being recorded: remember it, so its repeats are skipped from now on. */
    private suspend fun markSeen(s: RecordingSchedule) {
        val id = s.seriesId ?: return
        val ep = RecordingRules.episodeKey(s.episode) ?: return
        mutex.withLock {
            _series.value = _series.value.map { r -> if (r.id == id && ep !in r.seen) r.copy(seen = (r.seen + ep).takeLast(500)) else r }
            save()
        }
    }

    private suspend fun remove(s: RecordingSchedule, required: RecordingSchedule? = null): Boolean =
        mutex.withLock {
            if (required != null && required !in _schedules.value) return@withLock false
            _schedules.value = _schedules.value.filterNot { it.id == s.id }
            save()
            true
        }

    private suspend fun drop(s: RecordingSchedule, message: String) {
        com.nuvio.app.features.livetv.model.LiveTvLoadReport.add("Scheduled recording: $message")
        remove(s)
        LiveTvRecorder.stopServiceIfIdle()
        RecordingNotices.show(message)
    }

    // ------------------------------------------------------------------ saving

    /** Saves a change that has already happened (a recording started or ended), and says so when it couldn't. */
    private fun save() {
        if (!written()) RecordingNotices.show(saveFailedText())
    }

    private fun written(): Boolean {
        val saved = runCatching { LiveTvFiles.writeSmallAtomic(LiveTvDirs.STATE, FILE, encodedState()) }.getOrDefault(false)
        // Where recording doesn't exist (iPhone), there is nothing to save to.
        if (!saved && RecordingPlatform.available) {
            com.nuvio.app.features.livetv.model.LiveTvLoadReport.add("Recording schedules couldn't be saved")
            return false
        }
        return true
    }

    private fun saveFailedText(): String =
        LiveTvRecorder.text("Could not save the recording schedule. Check storage and try again.") { getString(Res.string.livetv_rec_schedule_save_failed) }

    /**
     * Makes [change] to the lists and saves them; when they can't be saved, the lists go back to how they were and it
     * returns false. Alarms are set or cancelled only after it returned true. Call with the lock held.
     */
    private inline fun changed(change: () -> Unit): Boolean {
        val schedules = _schedules.value
        val series = _series.value
        val repeats = _repeats.value
        change()
        if (written()) return true
        _schedules.value = schedules
        _series.value = series
        _repeats.value = repeats
        return false
    }

    /** [changed], for a change nobody waits to hear about: a failure shows as a notice. */
    private inline fun changedOrNotice(change: () -> Unit): Boolean =
        changed(change).also { if (!it) RecordingNotices.show(saveFailedText()) }

    private fun encodedState(schedules: List<RecordingSchedule> = _schedules.value,
        receipts: List<CalendarReceipt> = calendarReceipts): String = buildJsonObject {
        put("schedules", buildJsonArray { schedules.forEach { add(it.toJson()) } })
        put("series", buildJsonArray { _series.value.forEach { add(it.toJson()) } })
        put("repeats", buildJsonArray { _repeats.value.forEach { add(it.toJson()) } })
        if (receipts.isNotEmpty()) put("phoneCalendarReceipts", buildJsonArray { receipts.takeLast(100).forEach {
            add(buildJsonObject { put("tag", it.tag); put("id", it.scheduleId) })
        } })
    }.toString()

    private suspend fun load() = mutex.withLock { loadLocked() }

    private fun loadLocked() {
        if (loadedOnce) return
        loadedOnce = true
        val atomic = LiveTvFiles.readSmallAtomic(LiveTvDirs.STATE, FILE)
        calendarStateReadable = atomic != null || listOf(FILE, "$FILE.bak", "$FILE.new").none { LiveTvFiles.exists(LiveTvDirs.STATE, it) }
        // Preserve the legacy scheduler's ordinary read behavior for larger state. The new
        // acknowledged plan path refuses to rewrite state it could not verify atomically.
        val text = atomic ?: LiveTvFiles.readSmall(LiveTvDirs.STATE, FILE) ?: return
        val o = runCatching { parseObject(text) }.getOrNull() ?: run { calendarStateReadable = false; return }
        calendarStateReadable = calendarStateReadable && CalendarScheduleState.readable(o)
        _schedules.value = o.optJSONArray("schedules")?.mapNotNull { e -> (e as? JsonObject)?.let { runCatching { RecordingSchedule.fromJson(it) }.getOrNull() } }
            .orEmpty().sortedBy { it.startMs }
        _series.value = o.optJSONArray("series")?.mapNotNull { e -> (e as? JsonObject)?.let { runCatching { SeriesRule.fromJson(it) }.getOrNull() } }.orEmpty()
        _repeats.value = o.optJSONArray("repeats")?.mapNotNull { e -> (e as? JsonObject)?.let { runCatching { RepeatRule.fromJson(it) }.getOrNull() } }.orEmpty()
        calendarReceipts = o.optJSONArray("phoneCalendarReceipts")?.takeLast(100)?.mapNotNull { element ->
            val receipt = element as? JsonObject ?: return@mapNotNull null
            val tag = receipt.optString("tag").takeIf { it.isNotBlank() && it.length <= 512 } ?: return@mapNotNull null
            val id = receipt.optString("id").takeIf { it.isNotBlank() && it.length <= 160 } ?: return@mapNotNull null
            CalendarReceipt(tag, id)
        }.orEmpty()
    }
}
