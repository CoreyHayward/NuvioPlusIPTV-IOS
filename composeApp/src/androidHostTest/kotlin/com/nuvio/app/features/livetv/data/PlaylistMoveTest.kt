package com.nuvio.app.features.livetv.data

import android.app.Application
import com.nuvio.app.features.livetv.model.PlaylistSource
import com.nuvio.app.features.livetv.ui.playlistMoveSteps
import io.mockk.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlaylistMoveTest {
    private var saved: Map<String, PrefValue> = emptyMap()
    private fun store() = LiveTvPreferencesStore().apply { installPersistence(load = { saved }, save = { saved = it }) }
    private lateinit var scope: CoroutineScope
    private var baselineJobs = emptySet<Job>()

    @Before fun setup() {
        mockkObject(LiveTvPreferences)
        mockkObject(LiveTvRepository, recordPrivateCalls = true)
        coEvery { LiveTvRepository["rebuildLocked"](any<Boolean>(), any<Boolean>()) } returns Unit
        coEvery { LiveTvRepository["buildChannels"](any<String>()) } returns Unit
        scope = LiveTvRepository::class.java.getDeclaredField("scope").apply { isAccessible = true }.get(null) as CoroutineScope
        baselineJobs = scope.coroutineContext[Job]!!.children.toSet()
    }

    @After fun cleanup() {
        try {
            runBlocking {
                val owned = scope.coroutineContext[Job]!!.children.filter { it !in baselineJobs }.toList()
                owned.forEach { it.cancel() }
                withTimeout(3_000) { owned.joinAll() }
            }
        } finally { unmockkObject(LiveTvRepository, LiveTvPreferences) }
    }

    @Test fun aMovedPlaylistStaysMovedAfterARestartAndKeepsFavoritesAndHidden() {
        val first = store()
        first.updatePlaylists { listOf("a", "b", "c").map { PlaylistSource(it, it.uppercase(), "http://$it.example.invalid/list") } }
        first.toggleFavorite("a-channel")
        first.setChannelHidden("b-channel", true)
        every { LiveTvPreferences.updatePlaylists(any()) } answers {
            first.updatePlaylists(firstArg<(List<PlaylistSource>) -> List<PlaylistSource>>())
        }

        LiveTvRepository.movePlaylist("c", -1)
        LiveTvRepository.movePlaylist("a", 1)

        val after = store() // as after a restart
        assertEquals(listOf("c", "a", "b"), after.currentPlaylists().map { it.id })
        assertEquals(listOf("a-channel"), after.currentUserState().favorites)
        assertEquals(setOf("b-channel"), after.currentUserState().hiddenChannels)
    }

    @Test fun onlyTheMovesThatDoSomethingAreOffered() {
        val ids = listOf("a", "b", "c")
        assertEquals(listOf(1), playlistMoveSteps(ids, "a"))
        assertEquals(listOf(-1, 1), playlistMoveSteps(ids, "b"))
        assertEquals(listOf(-1), playlistMoveSteps(ids, "c"))
        assertEquals(emptyList(), playlistMoveSteps(listOf("a"), "a"))
        assertEquals(emptyList(), playlistMoveSteps(ids, "gone"))
    }
}
