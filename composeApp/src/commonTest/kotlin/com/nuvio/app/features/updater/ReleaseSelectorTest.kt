package com.nuvio.app.features.updater

import kotlin.test.assertEquals
import kotlin.test.Test

class ReleaseSelectorTest {
    @Test
    fun `stable channel excludes GitHub and tag prereleases`() {
        val releases = listOf(
            release("1.1.0-beta.2", prerelease = true),
            release("1.1.0-beta.1"),
            release("1.0.1"),
            release("1.0.0")
        )

        val selected = ReleaseSelector.eligibleReleases(releases, UpdateChannel.STABLE)

        assertEquals(listOf("1.0.1", "1.0.0"), selected.map { it.tagName })
    }

    @Test
    fun `beta channel prefers final promotion over its betas`() {
        val releases = listOf(
            release("1.1.0-beta.10", prerelease = true),
            release("1.1.0"),
            release("1.1.0-beta.9", prerelease = true)
        )

        val selected = ReleaseSelector.eligibleReleases(releases, UpdateChannel.BETA)

        assertEquals(
            listOf("1.1.0", "1.1.0-beta.10", "1.1.0-beta.9"),
            selected.map { it.tagName }
        )
    }

    @Test
    fun `legacy release title marks beta without tag suffix`() {
        val releases = listOf(
            release(tag = "0.7.18", name = "Beta 0.7.18 Hotfix"),
            release(tag = "0.7.17")
        )

        val selected = ReleaseSelector.eligibleReleases(releases, UpdateChannel.STABLE)

        assertEquals(listOf("0.7.17"), selected.map { it.tagName })
    }

    @Test
    fun `drafts and invalid tags are excluded`() {
        val releases = listOf(
            release("1.2.0", draft = true),
            release("nightly"),
            release("1.1.0")
        )

        val selected = ReleaseSelector.eligibleReleases(releases, UpdateChannel.BETA)

        assertEquals(listOf("1.1.0"), selected.map { it.tagName })
    }

    @Test
    fun testTagsRequireBetaAndGiveWayToTheNextStableRelease() {
        val releases = listOf(
            release("test-1.2.1-beta.12", name = "Nuvio + IPTV 1.2.1-beta.12", prerelease = true),
            release("test-1.2.1-beta.2", prerelease = true),
            release("test-2.0.0", prerelease = true),
            release("test-2.0.0-beta.1"),
            release("1.2.0")
        )
        assertEquals(listOf("1.2.0"), ReleaseSelector.eligibleReleases(releases, UpdateChannel.STABLE).map { it.tagName })
        val beta = ReleaseSelector.eligibleReleases(releases, UpdateChannel.BETA)
        assertEquals(listOf("1.2.1-beta.12", "1.2.1-beta.2", "1.2.0"), beta.map { it.tagName })
        val promoted = ReleaseSelector.eligibleReleases(releases + release("1.2.1"), UpdateChannel.BETA)
        assertEquals("1.2.1", promoted.first().tagName)
    }

    private fun release(
        tag: String,
        name: String = tag,
        draft: Boolean = false,
        prerelease: Boolean = false
    ) = GitHubReleaseDto(
        tagName = tag,
        name = name,
        draft = draft,
        prerelease = prerelease
    )
}
