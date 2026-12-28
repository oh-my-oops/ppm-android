package dev.ohmyoops.ppm.state.remotedesktop

import dev.ohmyoops.ppm.protocol.WireJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class ConsoleHostTest {
    private val utc = ZoneId.of("UTC")
    private fun json(text: String) = WireJson.parseOrNull(text)

    private val full = """{"supported":true,"service":"on","coreVersion":"0.4.1","uiVersion":"0.4.0","protocolVersion":1,
        "relayEnabled":true,"directOrigin":"https://hien-pc.t.ts.net:8444","directListening":true,"mode":"test",
        "expiresAt":1764633600000,"session":{"path":"relay","since":1764630000000},
        "tunnel":{"hostname":"rd.example.com","rights":"user"},"lockout":{"direct":true,"relay":false,"tunnel":true},
        "paths":{"counts":{"direct":2,"direct-window":1,"relay":4,"legacy":3,"blocked":1},"fallbacks":1,
        "last":{"path":"relay","at":"2026-12-01T10:00:00.000Z","reason":"relay"}}}"""

    @Test
    fun `the overview parses every field, and an older or odd answer still reads`() {
        val s = ConsoleHostOverview.from(json(full))!!
        assertTrue(s.supported)
        assertEquals("on", s.service)
        assertEquals("0.4.1", s.coreVersion)
        assertEquals(1, s.protocolVersion)
        assertEquals(true, s.relayEnabled)
        assertEquals("https://hien-pc.t.ts.net:8444", s.directOrigin)
        assertEquals(ConsoleHostSession("relay", 1764630000000.0), s.session)
        assertEquals(ConsoleHostTunnel("rd.example.com", "user"), s.tunnel)
        assertEquals(ConsoleHostLockout(direct = true, relay = false, tunnel = true), s.lockout)
        assertEquals(4, s.paths.count("relay"))
        assertEquals(1, s.paths.fallbacks)
        assertEquals(ConsoleHostLastOpening("relay", "2026-12-01T10:00:00.000Z", "relay"), s.paths.last)

        // A service from before the tunnel door: no `tunnel` key in its lockout, no tunnel at all.
        val old = ConsoleHostOverview.from(json("""{"supported":true,"service":"weird","lockout":{"direct":false,"relay":true},"paths":{"counts":{}}}"""))!!
        assertEquals("error", old.service)
        assertNull(old.tunnel)
        assertEquals(ConsoleHostLockout(direct = false, relay = true, tunnel = false), old.lockout)
        assertEquals(0, old.paths.count("direct"))
        assertNull(ConsoleHostOverview.from(json("[]")))
        assertFalse(ConsoleHostOverview.from(json("{}"))!!.supported)
    }

    @Test
    fun `the state line follows the web's labels`() {
        fun label(supported: Boolean, service: String) = consoleHostServiceLabel(ConsoleHostOverview(supported, service))
        assertEquals("Not available on this platform yet" to false, label(false, "on"))
        assertEquals("Running" to true, label(true, "on"))
        assertEquals("Installed, switched off" to false, label(true, "off"))
        assertEquals("Not installed or switched off" to false, label(true, "absent"))
        assertEquals("Not answering" to false, label(true, "error"))
    }

    @Test
    fun `the facts list the web's rows in its order`() {
        val facts = consoleHostFacts(ConsoleHostOverview.from(json(full))!!, utc)
        assertEquals(
            listOf("Through PPM", "Mode", "Tailscale page", "Session now", "Own address", "Locked out", "Last opened", "Openings", "Old path needed"),
            facts.map { it.first },
        )
        val m = facts.toMap()
        assertEquals("Allowed", m["Through PPM"])
        assertTrue(m["Mode"]!!.startsWith("Test, stops working "))
        assertEquals("https://hien-pc.t.ts.net:8444", m["Tailscale page"])
        assertTrue(m["Session now"]!!.startsWith("Through PPM, since "))
        assertEquals("https://rd.example.com · your account's rights", m["Own address"])
        assertEquals("Tailscale and own address after too many failed attempts", m["Locked out"])
        assertTrue(m["Last opened"]!!.endsWith(" · Through PPM"))
        assertEquals("Tailscale 3 · through PPM 4 · old path 3 · could not open 1", m["Openings"])
        assertEquals("1 time", m["Old path needed"])

        val bare = consoleHostFacts(
            ConsoleHostOverview(
                supported = true, service = "on", relayEnabled = false, mode = "real",
                directOrigin = "https://x.ts.net:8444", directListening = false,
                tunnel = ConsoleHostTunnel("rd.example.com", "full"), lockout = ConsoleHostLockout(false, false, false),
                paths = ConsoleHostPathStats(fallbacks = 2),
            ),
            utc,
        ).toMap()
        assertEquals("Switched off at install", bare["Through PPM"])
        assertEquals("Permanent", bare["Mode"])
        assertEquals("https://x.ts.net:8444 (not listening)", bare["Tailscale page"])
        assertEquals("https://rd.example.com · full rights", bare["Own address"])
        assertNull(bare["Locked out"])
        assertNull(bare["Last opened"])
        assertEquals("Tailscale 0 · through PPM 0 · old path 0", bare["Openings"])
        assertEquals("2 times", bare["Old path needed"])
    }

    @Test
    fun `a time reads as toLocaleString would, and text it cannot read stays as it is`() {
        assertTrue(consoleHostWhen(0, utc).contains("1970"))
        assertTrue(consoleHostWhen("2026-12-01T10:00:00.000Z", utc).contains("2026"))
        assertEquals("yesterday", consoleHostWhen("yesterday", utc))
    }

    private fun input(
        supported: Boolean = true,
        service: String = "on",
        ready: Boolean? = null,
        secure: Boolean = true,
        stable: Boolean = true,
        relay: Boolean? = true,
        admin: Boolean = true,
        unavailable: Boolean = false,
        capped: Boolean = false,
    ) = AppPathInput(supported, service, ready, secure, stable, relay, admin, unavailable, capped)

    @Test
    fun `the ordinary door is PPM's own viewer unless it cannot work`() {
        assertEquals(AppPathChoice("legacy", "ordinary", false), chooseAppPath(input(admin = false, ready = true)))
        // It cannot work: the service's paths take over, counted as that.
        assertEquals(
            AppPathChoice("direct-window", "tailscale-browser", false, "ordinary-unavailable"),
            chooseAppPath(input(admin = false, unavailable = true, ready = true)),
        )
        // A cap on relayed sessions is about admin screens only.
        assertEquals(
            AppPathChoice("blocked", "relay-needs-browser", false, "ordinary-unavailable"),
            chooseAppPath(input(admin = false, unavailable = true, ready = false, capped = true)),
        )
        assertEquals(AppPathChoice("blocked", "tailscale-only", false), chooseAppPath(input(ready = false, capped = true)))
        assertEquals(AppPathChoice("direct-window", "tailscale-browser", false), chooseAppPath(input(ready = true, capped = true)))
        // No service: no door, whatever was asked.
        assertEquals(AppPathChoice("legacy", "switched-off", true), chooseAppPath(input(service = "off", admin = false, unavailable = true)))
        assertTrue(consoleHostBlockedText("tailscale-only").startsWith("Admin screens open only from a device on your Tailscale"))
    }

    @Test
    fun `the viewer cannot work when the screen cannot be shown and nothing can be pressed`() {
        fun need(gates: String, actions: List<RequirementAction> = emptyList(), ok: Boolean = false) =
            RemoteDesktopRequirement(id = "r", ok = ok, gates = gates, title = "t", detail = "d", actions = actions)
        fun caps(vararg needs: RemoteDesktopRequirement, video: Boolean = false, platform: Boolean = true) =
            RemoteDesktopCapabilities(platform = "windows", platformSupported = platform, requirements = needs.toList(), videoReady = video, inputReady = false)
        assertTrue(ordinaryViewerCannotWork(null, failed = true))
        assertFalse(ordinaryViewerCannotWork(null, failed = false))
        assertTrue(ordinaryViewerCannotWork(caps(video = true, platform = false), failed = false))
        assertFalse(ordinaryViewerCannotWork(caps(need("input"), video = true), failed = false))
        assertTrue(ordinaryViewerCannotWork(caps(need("video"), need("input")), failed = false))
        assertFalse(ordinaryViewerCannotWork(caps(need("video", listOf(RequirementAction.Install("Install")))), failed = false))
    }

    @Test
    fun `the way in, case by case`() {
        assertEquals(AppPathChoice("legacy", "no-service-here", false), chooseAppPath(input(supported = false)))
        assertEquals(AppPathChoice("legacy", "not-installed", true), chooseAppPath(input(service = "absent")))
        assertEquals(AppPathChoice("legacy", "switched-off", true), chooseAppPath(input(service = "off")))
        assertEquals(AppPathChoice("legacy", "status-unknown", true), chooseAppPath(input(service = "error")))
        // The service's page answered: the browser, whatever PPM's own address is.
        assertEquals(AppPathChoice("direct-window", "tailscale-browser", false), chooseAppPath(input(ready = true, secure = false, relay = false)))
        // Never the old path while the service runs.
        assertEquals(AppPathChoice("blocked", "relay-off", false), chooseAppPath(input(ready = false, relay = false)))
        assertEquals(AppPathChoice("blocked", "insecure-page", false), chooseAppPath(input(ready = false, secure = false)))
        assertEquals(AppPathChoice("blocked", "temporary-address", false), chooseAppPath(input(ready = null, stable = false)))
        assertEquals(AppPathChoice("blocked", "relay-needs-browser", false), chooseAppPath(input(ready = false)))
        assertEquals(AppPathChoice("blocked", "relay-needs-browser", false), chooseAppPath(input(ready = false, relay = null)))
    }

    @Test
    fun `a passkey host is a stable dotted name`() {
        assertTrue(isStablePasskeyHost("ppm.example.com"))
        assertTrue(isStablePasskeyHost("Hien-PC.tail1234.TS.NET"))
        assertFalse(isStablePasskeyHost("abc-def.trycloudflare.com"))
        assertFalse(isStablePasskeyHost("192.168.1.10"))
        assertFalse(isStablePasskeyHost("::1"))
        assertFalse(isStablePasskeyHost("localhost"))
        assertFalse(isStablePasskeyHost("myhost"))
        assertFalse(isStablePasskeyHost(""))
    }

    @Test
    fun `only a running service's https page that is listening is tried`() {
        val on = ConsoleHostOverview(supported = true, service = "on", directOrigin = "https://x.ts.net:8444/")
        assertEquals("https://x.ts.net:8444", consoleHostProbeOrigin(on))
        assertNull(consoleHostProbeOrigin(on.copy(directListening = false)))
        assertNull(consoleHostProbeOrigin(on.copy(service = "off")))
        assertNull(consoleHostProbeOrigin(on.copy(directOrigin = null)))
        assertNull(consoleHostProbeOrigin(on.copy(directOrigin = "http://x.ts.net:8444")))
    }

    @Test
    fun `blocked lines keep the web's words and name the app's own reasons`() {
        assertTrue(consoleHostBlockedText("relay-off").startsWith("This device cannot reach the service over Tailscale, and the service was installed to accept Tailscale only."))
        assertTrue(consoleHostBlockedText("temporary-address").contains("Settings → Remote Access"))
        assertTrue(consoleHostBlockedText("relay-needs-browser").contains("Open PPM in your browser"))
        assertEquals("Remote Desktop cannot open from here.", consoleHostBlockedText("?"))
        assertEquals("Connecting…", consoleHostStripLabel(null))
        assertEquals("Remote Desktop", consoleHostStripLabel(AppPathChoice("blocked", "relay-off", false)))
    }
}
