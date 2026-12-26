package com.nuvio.app.features.livetv.ondemand

import android.app.Application
import com.nuvio.app.features.downloads.DownloadItem
import com.nuvio.app.features.downloads.DownloadStatus
import com.nuvio.app.features.livetv.data.LiveTvDirs
import com.nuvio.app.features.livetv.data.LiveTvFiles
import com.nuvio.app.features.livetv.model.LiveUserState
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AdultDownloadsTest {
    @Before fun setUp() {
        LiveTvFiles.initialize(RuntimeEnvironment.getApplication())
        LiveTvFiles.delete(LiveTvDirs.STATE, "adult_downloads.json")
        AdultDownloads.forget()
    }

    private fun download(videoId: String) = DownloadItem(
        id = "d", contentType = "movie", parentMetaId = videoId, parentMetaType = "movie", videoId = videoId,
        title = "A film", streamTitle = "A film", providerName = "List", sourceUrl = "http://x.test/a.mp4",
        fileName = "a.mp4", status = DownloadStatus.Completed, createdAtEpochMs = 1, updatedAtEpochMs = 1,
        vodCategory = "movie:list:7",
    )

    @Test fun aDownloadTheListDoesNotHaveIsLookedUpInTheCatalog() {
        mockkObject(OnDemandStore)
        try {
            val found = mockk<VodItem>()
            every { OnDemandStore.item(any(), any(), any()) } returns null
            every { OnDemandStore.item("list", VodKind.MOVIE, "1") } returns found
            every { OnDemandStore.item("list", VodKind.SERIES, "3") } returns found
            every { OnDemandStore.isAdult(found) } returns true
            fun shown(item: DownloadItem) = downloadShownTo(item, LiveUserState(), pinEnabled = true, lockAdult = true)
            assertFalse(shown(download("${OnDemandPlayback.PROVIDER_ID}:movie:list:1")))
            assertFalse(shown(download("${OnDemandPlayback.PROVIDER_ID}:series:list:3:1:2").copy(seasonNumber = 1, episodeNumber = 2)))
            assertTrue(shown(download("${OnDemandPlayback.PROVIDER_ID}:movie:list:2")))
        } finally {
            unmockkObject(OnDemandStore)
        }
    }

    @Test fun anAdultDownloadIsOnlyHiddenWhereAdultContentIsLocked() {
        AdultDownloads.note("${OnDemandPlayback.PROVIDER_ID}:movie:list:1", adult = true)
        AdultDownloads.forget() // as after a restart
        val adult = download("${OnDemandPlayback.PROVIDER_ID}:movie:list:1")
        assertFalse(downloadShownTo(adult, LiveUserState(), pinEnabled = true, lockAdult = true))
        assertTrue(downloadShownTo(adult, LiveUserState(), pinEnabled = false, lockAdult = false))
        assertTrue(downloadShownTo(download("${OnDemandPlayback.PROVIDER_ID}:movie:list:2"), LiveUserState(), pinEnabled = true, lockAdult = true))
    }
}
