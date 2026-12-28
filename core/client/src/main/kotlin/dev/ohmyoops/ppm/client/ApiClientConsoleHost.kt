package dev.ohmyoops.ppm.client

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/*
 * `/api/console-host` (`src/server/routes/console-host.ts`): what PPM knows about the Console Host
 * service. No `Origin` header is sent, so the routes' cross-origin guard lets the app through.
 * `POST /restart-machine` is not here: the server offers it only to PPM's own page (a call with no
 * `Origin` is refused), and the app does not pretend to be that page.
 */

/** The service's state and how recent openings went (`GET /api/console-host/status`). */
suspend fun ApiClient.consoleHostStatus(): JsonElement = call("GET", "/api/console-host/status")

/** The emergency off any user may ask for (`POST /api/console-host/off`); switching back on needs an admin. */
suspend fun ApiClient.consoleHostOff(): JsonElement = call("POST", "/api/console-host/off")

/** Whether admin screens need a passkey or open for the owner's own Tailscale devices (`PUT /api/console-host/admin-unlock`). */
suspend fun ApiClient.putConsoleHostAdminUnlock(mode: String): JsonElement =
    call("PUT", "/api/console-host/admin-unlock", body = buildJsonObject { put("mode", mode) })

/** Which way an opening went, so Settings can count how often the old path was needed (`POST /api/console-host/path-used`). */
suspend fun ApiClient.consoleHostPathUsed(path: String, reason: String, fallback: Boolean): JsonElement =
    call(
        "POST",
        "/api/console-host/path-used",
        body = buildJsonObject {
            put("path", path)
            put("reason", reason)
            put("fallback", fallback)
        },
    )

/** A client of its own: nothing of PPM's (token, user agent, settings id) ever goes to the service's address. */
private val consoleHostProbeClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .callTimeout(10, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()
}

/**
 * Whether the service's own page answers from this device, within [timeoutMs] — the app's stand-in for the
 * web's frame saying `ready`: the service serves its page only to devices on the tailnet, so an answer means
 * this device can reach it. Any failure (no tailnet, a name that does not resolve, a timeout) is false.
 */
suspend fun probeConsoleHostPage(origin: String, timeoutMs: Long): Boolean {
    val url = origin.toHttpUrlOrNull() ?: return false
    val client = consoleHostProbeClient.newBuilder().callTimeout(timeoutMs, TimeUnit.MILLISECONDS).build()
    val call = client.newCall(Request.Builder().url(url).get().build())
    return try {
        call.await().use { it.isSuccessful }
    } catch (_: IOException) {
        false
    }
}
