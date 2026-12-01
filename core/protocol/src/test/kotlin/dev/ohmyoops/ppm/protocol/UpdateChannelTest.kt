package dev.ohmyoops.ppm.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `semver.test.ts`, `update-channel.test.ts` and `changelog-channels.test.ts`, as far as the app reads them. */
class UpdateChannelTest {
    @Test
    fun `a beta sorts below the release it leads to and above the previous stable`() {
        assertEquals(-1, compareSemver("0.27.0-beta.2", "0.27.0"))
        assertEquals(1, compareSemver("0.27.0", "0.27.0-beta.2"))
        assertEquals(1, compareSemver("0.27.0-beta.1", "0.26.51"))
        assertEquals(1, compareSemver("0.27.0-beta.1", "0.26.53"))
    }

    @Test
    fun `beta numbers compare as numbers, and the spec's own order holds`() {
        assertEquals(-1, compareSemver("0.27.0-beta.2", "0.27.0-beta.10"))
        assertEquals(1, compareSemver("0.27.0-beta.10", "0.27.0-beta.9"))
        assertEquals(0, compareSemver("0.27.0-beta.3", "0.27.0-beta.3"))
        val ordered = listOf(
            "1.0.0-alpha", "1.0.0-alpha.1", "1.0.0-alpha.beta", "1.0.0-beta",
            "1.0.0-beta.2", "1.0.0-beta.11", "1.0.0-rc.1", "1.0.0",
        )
        for (i in 0 until ordered.size - 1) {
            assertEquals(-1, compareSemver(ordered[i], ordered[i + 1]))
            assertEquals(1, compareSemver(ordered[i + 1], ordered[i]))
        }
        assertEquals(ordered, ordered.reversed().sortedWith(::compareSemver))
    }

    @Test
    fun `release parts are numbers, and odd versions never throw`() {
        assertEquals(-1, compareSemver("0.9.9", "0.17.0"))
        assertEquals(-1, compareSemver("0.26.9", "0.26.51"))
        assertEquals(1, compareSemver("1.0.0", "0.99.99"))
        assertEquals(0, compareSemver("v0.27.0", "0.27.0"))
        assertEquals(0, compareSemver("1.0", "1.0.0"))
        assertEquals(1, compareSemver("2", "1.9.9"))
        assertEquals(0, compareSemver("1.0.0+build.5", "1.0.0"))
        assertEquals(0, compareSemver("1.0.0-beta.1+sha.1", "1.0.0-beta.1"))
        assertEquals(0, compareSemver("abc", "0.0.0"))
        assertEquals(-1, compareSemver("", "0.0.1"))
        assertTrue(isPrerelease("0.27.0-beta.1"))
        assertFalse(isPrerelease("0.27.0"))
        assertFalse(isPrerelease("0.27.0+build"))
        assertEquals(ParsedSemver(0, 27, 0, listOf("beta", "3")), parseSemver("0.27.0-beta.3"))
    }

    @Test
    fun `a stable machine is never allowed a prerelease, and anything unknown is stable`() {
        assertTrue(UpdateChannel.STABLE.allows("0.26.52"))
        assertFalse(UpdateChannel.STABLE.allows("0.27.0-beta.1"))
        assertTrue(UpdateChannel.BETA.allows("0.27.0-beta.1"))
        assertTrue(UpdateChannel.BETA.allows("0.26.52"))
        assertEquals(UpdateChannel.BETA, UpdateChannel.parse("beta"))
        assertEquals(UpdateChannel.STABLE, UpdateChannel.parse("nightly"))
        assertEquals(UpdateChannel.STABLE, UpdateChannel.parse(null))
        assertNull(UpdateChannel.of("Beta"))
    }

    @Test
    fun `beta sections are read, shown only on beta machines, and in one line`() {
        val sections = parseChangelog(
            "## [0.27.0-beta.2] - 2026-12-02\n- **Chat**: a quicker composer\n- more\n\n" +
                "## [0.27.0-beta.1] - 2026-12-01\n### Added\n\n* Update channels\n\n" +
                "## [0.27.0-beta.0] - 2026-11-30\n\n" +
                "## [0.26.52] - 2026-11-29\n### Fixed\n- a fix\n",
        )
        assertEquals(listOf("0.27.0-beta.2", "0.27.0-beta.1", "0.27.0-beta.0", "0.26.52"), sections.map { it.version })
        assertEquals(listOf("0.26.52"), notesForChannel(sections, UpdateChannel.STABLE).map { it.version })
        assertEquals(sections, notesForChannel(sections, UpdateChannel.BETA))
        assertEquals("0.27.0-beta.2", newestSectionVersion(sections))
        assertTrue(sections[0].isBeta())
        assertFalse(sections[3].isBeta())
        assertEquals("**Chat**: a quicker composer", sections[0].betaNoticeLine())
        assertEquals("Update channels", sections[1].betaNoticeLine())
        assertEquals("Beta 0.27.0-beta.0 is out.", sections[2].betaNoticeLine())
    }

    @Test
    fun `the status carries the channel, and a channel change answers what it offers`() {
        val status = UpgradeStatus.from(WireJson.parse("""{"currentVersion":"0.26.51","availableVersion":"0.27.0-beta.1","installMethod":"bun","channel":"beta"}"""))
        assertEquals(UpgradeStatus("0.26.51", "0.27.0-beta.1", "bun", "beta"), status)
        assertNull(UpgradeStatus.from(WireJson.parse("""{"currentVersion":"0.26.51","availableVersion":null,"installMethod":"bun"}"""))!!.channel)
        assertEquals(
            UpdateChannelChange(UpdateChannel.STABLE, null),
            UpdateChannelChange.from(WireJson.parse("""{"channel":"stable","availableVersion":null}""")),
        )
        assertNull(UpdateChannelChange.from(WireJson.parse("""{}""")))
    }
}
