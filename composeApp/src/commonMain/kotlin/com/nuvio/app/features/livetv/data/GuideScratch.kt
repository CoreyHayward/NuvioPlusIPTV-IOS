package com.nuvio.app.features.livetv.data

import com.nuvio.app.features.livetv.model.EpgAssignment
import com.nuvio.app.features.livetv.model.EpgProgram

// A schedule is valid only during one rebuild. Never publish these handles to UI state.
internal fun interface GuideSchedule {
    fun read(): List<EpgProgram>
}

internal interface GuideScratch {
    fun save(rows: List<EpgProgram>): GuideSchedule
    fun commit(fingerprint: String, schedules: Map<String, GuideSchedule>, auto: Map<String, EpgAssignment>)
    fun close()
}

internal expect fun openGuideScratch(): GuideScratch?

internal class GuideScratchFailure(cause: Throwable) : Exception("Couldn't stage the TV guide", cause)
internal class GuidePlaybackStarted : Exception()
