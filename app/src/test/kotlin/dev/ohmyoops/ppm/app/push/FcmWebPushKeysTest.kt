package dev.ohmyoops.ppm.app.push

import com.google.crypto.tink.apps.webpush.WebPushHybridEncrypt
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.client.FcmAndroidConfig
import dev.ohmyoops.ppm.client.FeedKind
import dev.ohmyoops.ppm.client.KeyValueStore
import dev.ohmyoops.ppm.client.SecretStore
import dev.ohmyoops.ppm.protocol.WireJson
import dev.ohmyoops.ppm.protocol.array
import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.protocol.obj
import dev.ohmyoops.ppm.protocol.string
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * FCM end-to-end encryption: this install's Web Push keys, opening `data.ppm` (RFC 8291) as the
 * TS server's encryptor writes it, the plain and empty payloads older servers send, and the keys
 * going to the server with the token.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FcmWebPushKeysTest {

    /** As [dev.ohmyoops.ppm.app.KeystoreSecrets]: [failReads] is the Keystore failing for a moment. */
    private class Secrets : SecretStore {
        val values = mutableMapOf<String, String>()
        var writes = 0
        var failReads = false
        override fun read(account: String): String? = if (failReads) null else values[account]
        override fun write(account: String, secret: String) {
            writes++
            values[account] = secret
        }
        override fun delete(account: String) {
            values.remove(account)
        }
        override fun contains(account: String) = account in values
    }

    /** As [dev.ohmyoops.ppm.app.KeystoreSecrets] where the Keystore cannot be used: nothing can be stored. */
    private class BrokenSecrets : SecretStore {
        override fun read(account: String): String? = null
        override fun write(account: String, secret: String) = throw IllegalStateException("no keystore")
        override fun delete(account: String) = Unit
        override fun contains(account: String) = false
    }

    private fun FcmWebPushKeys.ready(): FcmWebPushKeys.Material =
        (getOrCreate() as FcmWebPushKeys.Loaded.Ready).keys

    private class Memory : KeyValueStore {
        val values = mutableMapOf<String, String>()
        override fun get(key: String): String? = values[key]
        override fun put(key: String, value: String?) {
            if (value == null) values.remove(key) else values[key] = value
        }
    }

    private class FakeGateway : FirebaseGateway {
        var tokenCalls = 0
        override fun playServicesAvailable() = true
        override fun existingProjectId(): String? = null
        override fun initialize(config: FcmAndroidConfig) = true
        override suspend fun token(): String {
            tokenCalls++
            return "tok-1"
        }
        override suspend fun deleteToken() = Unit
    }

    private val config = FcmAndroidConfig("AIzaKey", "1:123:android:abc", "123", "ppm-home")
    private val server = MockWebServer()

    @After fun tearDown() {
        runCatching { server.close() }
    }

    private fun b64(text: String): ByteArray = Base64.getUrlDecoder().decode(text)

    private fun keysOf(privateKey: String, p256dh: String, auth: String) =
        FcmWebPushKeys.Material(b64(privateKey), b64(p256dh), b64(auth))

    private fun ok(id: String) = MockResponse.Builder().code(200).addHeader("Content-Type", "application/json")
        .body("""{"ok":true,"data":{"id":"$id","kind":"fcm","label":"L"}}""").build()

    private fun api(): ApiClient {
        server.start()
        return ApiClient(server.url("/"), "token")
    }

    // --- decryption -------------------------------------------------------------------------------

    @Test fun `the worked example of RFC 8291 Appendix A decrypts`() {
        val keys = keysOf(
            privateKey = "q1dXpw3UpT5VOmu_cf_v6ih07Aems3njxI-JWgLcM94",
            p256dh = "BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4",
            auth = "BTBZMqHH6r4Tts7J_aSIgg",
        )
        val body = "DGv6ra1nlYgDCS1FRnbzlwAAEABBBP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A_yl95bQpu6cVPTpK4Mqgkf1CXztLVBSt2Ks3oZwbuwXPXLWyouBWLVWGNWQexSgSxsj_Qulcy4a-fN"
        val plain = FcmWebPushKeys.decryptWith(keys, b64(body))
        assertEquals("When I grow up, I want to be a watermelon", plain?.toString(Charsets.UTF_8))
    }

    @Test fun `what PPM's TS encryptor writes decrypts to the payload it was given`() {
        val fixture = WireJson.parseOrNull(javaClass.getResource("/push/ts-web-push-fixtures.json")!!.readText())!!.obj!!
        val keys = keysOf(fixture["privateKey"].string!!, fixture["p256dh"].string!!, fixture["auth"].string!!)
        val cases = fixture["cases"].array!!
        assertEquals(3, cases.size)
        for (case in cases) {
            val name = case.obj!!["name"].string
            val plaintext = case.obj!!["plaintext"].string!!
            val body = case.obj!!["body"].string!!
            assertEquals(name, plaintext, FcmWebPushKeys.decryptWith(keys, b64(body))?.toString(Charsets.UTF_8))
            // As data.ppm, in base64url (as sent) and in standard base64 with padding.
            val standard = Base64.getEncoder().encodeToString(b64(body))
            for (encoded in listOf(body, standard)) {
                val payload = fcmPushPayload(mapOf("ppm" to encoded)) { FcmWebPushKeys.decryptWith(keys, it) }
                assertEquals(name, WebPushPayload.fromJson(plaintext), payload)
            }
        }
        val chat = fcmPushPayload(mapOf("ppm" to cases[0].obj!!["body"].string!!)) { FcmWebPushKeys.decryptWith(keys, it) }!!
        assertEquals("Chat completed · Pixel 7", chat.title)
        assertEquals(FeedKind.DONE, chat.kind)
        assertEquals("chat-abc", chat.tag)
        assertEquals("ppm://ppm.example/project/ppm?openChat=abc", buildPpmDeepLink(chat))
        assertEquals("Cần duyệt", fcmPushPayload(mapOf("ppm" to cases[1].obj!!["body"].string!!)) { FcmWebPushKeys.decryptWith(keys, it) }!!.title)
    }

    @Test fun `a body for other keys, a cut body or a changed byte does not decrypt, and nothing throws`() {
        val fixture = WireJson.parseOrNull(javaClass.getResource("/push/ts-web-push-fixtures.json")!!.readText())!!.obj!!
        val body = b64(fixture["cases"].array!![0].obj!!["body"].string!!)
        val right = keysOf(fixture["privateKey"].string!!, fixture["p256dh"].string!!, fixture["auth"].string!!)
        val other = FcmWebPushKeys.generate()
        assertNull(FcmWebPushKeys.decryptWith(other, body))
        assertNull(FcmWebPushKeys.decryptWith(right, body.copyOf(body.size - 1)))
        assertNull(FcmWebPushKeys.decryptWith(right, body.copyOf().also { it[it.size - 3] = (it[it.size - 3] + 1).toByte() }))
        assertNull(FcmWebPushKeys.decryptWith(right, ByteArray(0)))
        assertNull(FcmWebPushKeys.decryptWith(right, ByteArray(5000)))
    }

    // --- data.ppm, whatever the server sends ------------------------------------------------------

    @Test fun `plain JSON from a server that does not encrypt is used as it is, never decrypted`() {
        var asked = 0
        val payload = fcmPushPayload(mapOf("ppm" to """ {"title":"Chat finished","body":"Done","kind":"done"}""")) { asked++; null }
        assertEquals("Chat finished", payload!!.title)
        assertEquals(FeedKind.DONE, payload.kind)
        assertEquals(0, asked)
    }

    @Test fun `no content, garbage or an undecryptable body has no payload and does not throw`() {
        val throws: (ByteArray) -> ByteArray? = { throw IllegalStateException("boom") }
        assertNull(fcmPushPayload(emptyMap(), throws))
        assertNull(fcmPushPayload(mapOf("ppm" to ""), throws))
        assertNull(fcmPushPayload(mapOf("ppm" to "   "), throws))
        assertNull(fcmPushPayload(mapOf("ppm" to "not base64 at all!"), throws))
        assertNull(fcmPushPayload(mapOf("ppm" to "AAAA"), throws))
        assertNull(fcmPushPayload(mapOf("ppm" to "AAAA")) { null })
        assertNull(fcmPushPayload(mapOf("ppm" to "AAAA")) { "not json".toByteArray() })
        assertNull(fcmPushPayload(mapOf("ppm" to "{broken")) { null })
        // Decrypted JSON that is no payload (no title).
        assertNull(fcmPushPayload(mapOf("ppm" to "AAAA")) { """{"body":"x"}""".toByteArray() })
    }

    @Test fun `the generic notification opens PPM, one at a time`() {
        assertEquals("PPM", GENERIC_FCM_PAYLOAD.title)
        assertEquals("/", GENERIC_FCM_PAYLOAD.url)
        assertEquals("ppm-generic", GENERIC_FCM_PAYLOAD.tag)
        assertEquals(PushChannel.forKind(FeedKind.OTHER), GENERIC_FCM_PAYLOAD.channel)
    }

    // --- the keys ---------------------------------------------------------------------------------

    @Test fun `keys are made once, kept, and the same on every later call and after a restart`() {
        val secrets = Secrets()
        val keys = FcmWebPushKeys(secrets)
        assertNull(keys.current())
        val first = keys.ready()
        val again = keys.ready()
        val restarted = FcmWebPushKeys(secrets).ready()
        assertEquals(1, secrets.writes)
        for (k in listOf(again, restarted, keys.current()!!)) {
            assertArrayEquals(first.privateKey, k.privateKey)
            assertArrayEquals(first.publicKey, k.publicKey)
            assertArrayEquals(first.authSecret, k.authSecret)
        }
        assertEquals(32, first.privateKey.size)
        assertEquals(65, first.publicKey.size)
        assertEquals(0x04.toByte(), first.publicKey[0])
        assertEquals(16, first.authSecret.size)
        // As a browser's PushSubscription: base64url, no padding.
        val sent = first.subscriptionKeys
        assertTrue(Regex("^[A-Za-z0-9_-]{87}$").matches(sent.p256dh))
        assertTrue(Regex("^[A-Za-z0-9_-]{22}$").matches(sent.auth))
        assertArrayEquals(first.publicKey, b64(sent.p256dh))
    }

    @Test fun `keys made here open what a server encrypts for them`() {
        val secrets = Secrets()
        val keys = FcmWebPushKeys(secrets)
        val made = keys.ready()
        val plaintext = """{"title":"Hello","body":"From a server"}""".toByteArray()
        val body = WebPushHybridEncrypt.Builder()
            .withAuthSecret(made.authSecret)
            .withRecipientPublicKey(made.publicKey)
            .build()
            .encrypt(plaintext, null)
        assertArrayEquals(plaintext, keys.decrypt(body))
        assertEquals("Hello", fcmPushPayload(mapOf("ppm" to FcmWebPushKeys.base64Url(body)), keys::decrypt)!!.title)
        // A fresh install has nothing to decrypt with.
        assertNull(FcmWebPushKeys(Secrets()).decrypt(body))
    }

    @Test fun `a stored entry that opens but is not keys is replaced by new keys`() {
        val secrets = Secrets()
        secrets.values["push.fcm.webpush-keys"] = """{"v":1,"d":"short","p256dh":"x","auth":"y"}"""
        val keys = FcmWebPushKeys(secrets)
        assertNull(keys.current())
        val made = keys.ready()
        assertEquals(1, secrets.writes)
        assertArrayEquals(made.publicKey, keys.current()!!.publicKey)
    }

    @Test fun `stored keys that cannot be opened for now are left as they are, never replaced`() {
        val secrets = Secrets()
        val keys = FcmWebPushKeys(secrets)
        val original = keys.ready()
        val stored = secrets.values.getValue("push.fcm.webpush-keys")
        secrets.failReads = true

        assertEquals(FcmWebPushKeys.Loaded.Unreadable, keys.getOrCreate())
        assertEquals(FcmWebPushKeys.Loaded.Unreadable, FcmWebPushKeys(secrets).getOrCreate())
        assertEquals(1, secrets.writes)
        assertEquals(stored, secrets.values["push.fcm.webpush-keys"])

        secrets.failReads = false
        assertArrayEquals(original.privateKey, keys.ready().privateKey)
    }

    @Test fun `with no Keystore nothing is stored and nothing is read as stored`() {
        assertEquals(FcmWebPushKeys.Loaded.Unavailable, FcmWebPushKeys(BrokenSecrets()).getOrCreate())
    }

    // --- the keys go to the server with the token -------------------------------------------------

    @Test fun `enrolling sends the keys with the token and remembers which were sent`() = runBlocking {
        val api = api()
        server.enqueue(ok("dev-1"))
        val store = Memory()
        val keys = FcmWebPushKeys(Secrets())
        FcmPushRegistration(store, FakeGateway(), "L", keys).enroll("srv-1", api, config, null)

        val sent = keys.current()!!.subscriptionKeys
        val body = WireJson.parseOrNull(server.takeRequest(2, TimeUnit.SECONDS)!!.body!!.utf8())!!.obj!!
        assertEquals("fcm", body["kind"].string)
        assertEquals("tok-1", body["token"].string)
        assertEquals(sent.p256dh, body["keys"]["p256dh"].string)
        assertEquals(sent.auth, body["keys"]["auth"].string)
        assertEquals(sent.p256dh, FcmEnrollment.sentKey(store, "srv-1"))
    }

    @Test fun `a new token goes with the same keys`() = runBlocking {
        val api = api()
        server.enqueue(ok("dev-1"))
        val store = Memory()
        val keys = FcmWebPushKeys(Secrets())
        val made = keys.ready().subscriptionKeys
        FcmEnrollment.record(store, "srv-1", "dev-1", null, config)
        FcmPushRegistration(store, FakeGateway(), "L", keys).refreshToken("tok-2") { api }
        val body = WireJson.parseOrNull(server.takeRequest(2, TimeUnit.SECONDS)!!.body!!.utf8())!!.obj!!
        assertEquals("tok-2", body["token"].string)
        assertEquals(made.p256dh, body["keys"]["p256dh"].string)
        assertEquals(made.p256dh, FcmEnrollment.sentKey(store, "srv-1"))
    }

    @Test fun `at launch only a server without the current keys is sent them, once`() = runBlocking {
        val api = api()
        server.enqueue(ok("dev-1"))
        val store = Memory()
        val keys = FcmWebPushKeys(Secrets())
        val current = keys.ready().subscriptionKeys
        FcmEnrollment.record(store, "srv-old", "dev-1", null, config) // enrolled before the app had keys
        FcmEnrollment.record(store, "srv-new", "dev-2", null, config)
        FcmEnrollment.recordSentKey(store, "srv-new", current.p256dh)
        val gateway = FakeGateway()
        val asked = mutableListOf<String>()
        val registration = FcmPushRegistration(store, gateway, "L", keys)

        registration.sendKeysIfChanged { asked += it; api }
        assertEquals(listOf("srv-old"), asked)
        val body = WireJson.parseOrNull(server.takeRequest(2, TimeUnit.SECONDS)!!.body!!.utf8())!!.obj!!
        assertEquals("dev-1", body["deviceId"].string)
        assertEquals(current.p256dh, body["keys"]["p256dh"].string)
        assertEquals(current.p256dh, FcmEnrollment.sentKey(store, "srv-old"))

        registration.sendKeysIfChanged { asked += it; api }
        assertEquals(1, server.requestCount)
        assertEquals(1, gateway.tokenCalls)
    }

    @Test fun `keys made again after a restore are sent to every server`() = runBlocking {
        val api = api()
        server.enqueue(ok("dev-1"))
        val store = Memory()
        FcmEnrollment.record(store, "srv-1", "dev-1", null, config)
        FcmEnrollment.recordSentKey(store, "srv-1", FcmWebPushKeys(Secrets()).ready().subscriptionKeys.p256dh)
        val keys = FcmWebPushKeys(Secrets()) // the old keys are gone
        FcmPushRegistration(store, FakeGateway(), "L", keys).sendKeysIfChanged { api }
        val sent = keys.current()!!.subscriptionKeys.p256dh
        assertNotNull(server.takeRequest(2, TimeUnit.SECONDS))
        assertEquals(sent, FcmEnrollment.sentKey(store, "srv-1"))
    }

    @Test fun `without usable keys the token still goes, alone`() = runBlocking {
        val api = api()
        server.enqueue(ok("dev-1"))
        val store = Memory()
        FcmPushRegistration(store, FakeGateway(), "L", FcmWebPushKeys(BrokenSecrets())).enroll("srv-1", api, config, null)
        val body = WireJson.parseOrNull(server.takeRequest(2, TimeUnit.SECONDS)!!.body!!.utf8())!!.obj!!
        assertEquals("tok-1", body["token"].string)
        assertNull(body["keys"])
        assertNull(FcmEnrollment.sentKey(store, "srv-1"))
        // Nor is anything sent at launch while there are none.
        FcmPushRegistration(store, FakeGateway(), "L", FcmWebPushKeys(BrokenSecrets())).sendKeysIfChanged { api }
        assertEquals(1, server.requestCount)
    }

    @Test fun `while stored keys cannot be opened no server is sent the token without them`() = runBlocking {
        val api = api()
        val store = Memory()
        val secrets = Secrets()
        val keys = FcmWebPushKeys(secrets)
        val original = keys.ready().subscriptionKeys
        FcmEnrollment.record(store, "srv-1", "dev-1", null, config)
        FcmEnrollment.recordSentKey(store, "srv-1", original.p256dh)
        val registration = FcmPushRegistration(store, FakeGateway(), "L", keys)
        secrets.failReads = true

        // Switching push on fails before any request, so the user can try again.
        try {
            registration.enroll("srv-2", api, config, null)
            fail("expected a refusal")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("cannot be read"))
        }
        // A new token waits; the launch check is told this server is behind.
        registration.refreshToken("tok-2") { api }
        assertNull(FcmEnrollment.sentKey(store, "srv-1"))
        registration.sendKeysIfChanged { api }
        assertEquals(0, server.requestCount)
        assertEquals(1, secrets.writes)

        // Once the keys open again, the next launch sends the current token with the same keys.
        secrets.failReads = false
        server.enqueue(ok("dev-1"))
        registration.sendKeysIfChanged { api }
        val body = WireJson.parseOrNull(server.takeRequest(2, TimeUnit.SECONDS)!!.body!!.utf8())!!.obj!!
        assertEquals("tok-1", body["token"].string)
        assertEquals(original.p256dh, body["keys"]["p256dh"].string)
        assertEquals(original.auth, body["keys"]["auth"].string)
        assertEquals(original.p256dh, FcmEnrollment.sentKey(store, "srv-1"))
    }

    @Test fun `forgetting a server forgets which keys it had`() {
        val store = Memory()
        FcmEnrollment.record(store, "srv-1", "dev-1", null, config)
        FcmEnrollment.recordSentKey(store, "srv-1", "BPub")
        FcmEnrollment.remove(store, "srv-1")
        assertNull(FcmEnrollment.sentKey(store, "srv-1"))
        assertNotEquals("BPub", FcmEnrollment.sentKey(store, "srv-1"))
    }
}
