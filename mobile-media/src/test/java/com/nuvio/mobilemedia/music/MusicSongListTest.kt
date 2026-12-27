package com.nuvio.mobilemedia.music

import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicSongListTest {
    private fun song(id: String, status: String) = """{"song":{"videoId":"$id"},"status":"$status"}"""

    @Test fun `each profile's list joins the shared one`() {
        val dir = Files.createTempDirectory("songs").toFile()
        dir.resolve("music_song_files_p1.json").writeText("[${song("a", "FAILED")},${song("b", "COMPLETE")}]")
        dir.resolve("music_song_files_p2.json").writeText("[${song("a", "COMPLETE")},${song("c", "QUEUED")}]")

        val text = songListFile(dir).readText()

        assertEquals("[${song("a", "COMPLETE")},${song("b", "COMPLETE")},${song("c", "QUEUED")}]", text)
        assertFalse(dir.resolve("music_song_files_p1.json").exists())
        assertFalse(dir.resolve("music_song_files_p2.json").exists())
        dir.deleteRecursively()
    }

    @Test fun `the same album from two profiles becomes one`() {
        fun list(track: String) =
            """[{"folders":"[{\"id\":\"al\",\"title\":\"Album\",\"album\":true,\"directory\":\"Album\",\"ids\":[\"$track\"]}]"}]"""
        val merged = mergeSongLists(listOf(list("a"), list("b")))
        assertTrue(merged.contains("""\"ids\":[\"a\",\"b\"]"""))
        assertEquals(1, Regex("""\\"id\\":""").findAll(merged).count())
    }

    @Test fun `an unreadable list is skipped`() {
        assertEquals("[${song("a", "COMPLETE")}]", mergeSongLists(listOf("not json", "[${song("a", "COMPLETE")}]")))
    }
}
