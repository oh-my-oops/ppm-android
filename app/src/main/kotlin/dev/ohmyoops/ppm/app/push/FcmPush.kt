package dev.ohmyoops.ppm.app.push

import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.client.FcmAndroidConfig
import dev.ohmyoops.ppm.client.FcmPushKeys
import dev.ohmyoops.ppm.client.FcmServerConfig
import dev.ohmyoops.ppm.client.KeyValueStore
import dev.ohmyoops.ppm.client.subscribeFcmPush
import dev.ohmyoops.ppm.client.unsubscribePush
import dev.ohmyoops.ppm.design.PpmLog
import dev.ohmyoops.ppm.protocol.WireJson
import kotlinx.coroutines.CancellationException

/** Why a server's push goes through UnifiedPush rather than Firebase. */
enum class FcmFallbackReason {
    /** The server has no Firebase project set up (or is older than `GET /api/notifications/fcm`). */
    NOT_CONFIGURED,

    /** Google Play services are missing or unusable on this device. */
    NO_PLAY_SERVICES,

    /** This process already runs Firebase for another server's project: one project per app process. */
    OTHER_PROJECT,
}

/** How this device's push reaches it from one server. */
sealed interface PushTransport {
    data class Firebase(val config: FcmAndroidConfig) : PushTransport
    data class UnifiedPush(val reason: FcmFallbackReason) : PushTransport
}

/**
 * Firebase when the server is set up for it, Play services are there and the process's default
 * FirebaseApp (if any) belongs to the same project; UnifiedPush otherwise.
 */
fun choosePushTransport(
    server: FcmServerConfig?,
    playServicesAvailable: Boolean,
    existingProjectId: String?,
): PushTransport {
    val android = server?.android?.takeIf { server.configured }
        ?: return PushTransport.UnifiedPush(FcmFallbackReason.NOT_CONFIGURED)
    if (!playServicesAvailable) return PushTransport.UnifiedPush(FcmFallbackReason.NO_PLAY_SERVICES)
    if (existingProjectId != null && existingProjectId != android.projectId) {
        return PushTransport.UnifiedPush(FcmFallbackReason.OTHER_PROJECT)
    }
    return PushTransport.Firebase(android)
}

/**
 * The PPM payload of an FCM data message. `data["ppm"]` holds the same JSON a Web Push carries,
 * either encrypted for this install (RFC 8291 `aes128gcm`, the body in base64url) and opened with
 * [decrypt], or as plain JSON from a server that does not encrypt (ppm-rs, and TS before the
 * change). `null` when there is nothing readable: no `ppm`, a body that does not decrypt, or JSON
 * that is no payload. Never throws.
 */
fun fcmPushPayload(data: Map<String, String>, decrypt: (ByteArray) -> ByteArray? = { null }): WebPushPayload? =
    runCatching {
        val raw = data[FCM_PAYLOAD_KEY]?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (raw.startsWith("{")) return WebPushPayload.fromJson(raw)
        val body = FcmWebPushKeys.decodeBase64(raw) ?: return null
        decrypt(body)?.let { WebPushPayload.fromBytes(it) }
    }.getOrNull()

/**
 * What is shown for a PPM message with nothing readable in it: the generic push a server sends a
 * token without keys, or a payload that did not decrypt. One at a time (its own tag); a tap opens PPM.
 */
val GENERIC_FCM_PAYLOAD = WebPushPayload(
    title = "PPM",
    body = "New notification. Open PPM to see it.",
    tag = "ppm-generic",
)

const val FCM_PAYLOAD_KEY = "ppm"

/** What the app needs from Firebase and Play services; [AndroidFirebaseGateway] is the real one. */
interface FirebaseGateway {
    fun playServicesAvailable(): Boolean

    /** Project of the process's default FirebaseApp, `null` when none is running. */
    fun existingProjectId(): String?

    /** Starts the default FirebaseApp with [config]; `true` when it now runs [config]'s project. */
    fun initialize(config: FcmAndroidConfig): Boolean

    /** This device's FCM registration token (also keeps it refreshed from now on). */
    suspend fun token(): String

    /** Drops the token and stops refreshing it: no server has this device through FCM any more. */
    suspend fun deleteToken()
}

/**
 * Which servers have this device through FCM, kept beside [PushDeviceManager]'s per-server keys
 * (enabled, device id, server URL), plus the Firebase client config the app starts with.
 */
object FcmEnrollment {
    private const val KEY_INSTANCES = "push.fcm.instances"
    private const val KEY_OPTIONS = "push.fcm.options"
    private fun keySentKey(instance: String) = "push.fcm.p256dh.$instance"

    fun instances(store: KeyValueStore): List<String> =
        store.get(KEY_INSTANCES)?.split('\n')?.filter { it.isNotBlank() }.orEmpty()

    fun isFcm(store: KeyValueStore, instance: String): Boolean =
        PushDeviceManager.normalizeInstance(instance) in instances(store)

    /** The config the default FirebaseApp is started with at launch, so a push can wake the app. */
    fun savedConfig(store: KeyValueStore): FcmAndroidConfig? =
        store.get(KEY_OPTIONS)?.let { FcmAndroidConfig.from(WireJson.parseOrNull(it)) }

    fun record(store: KeyValueStore, instance: String, deviceId: String, serverUrl: String?, config: FcmAndroidConfig) {
        val norm = PushDeviceManager.normalizeInstance(instance)
        PushDeviceManager.recordServerUrl(store, norm, serverUrl)
        PushDeviceManager.setEnabled(store, true, norm)
        PushDeviceManager.recordDeviceId(store, norm, deviceId)
        store.put(KEY_INSTANCES, (instances(store) - norm + norm).joinToString("\n"))
        store.put(KEY_OPTIONS, config.toJson().toString())
    }

    /** The public key (`p256dh`) [instance]'s server was last sent with the token, `null` for none. */
    fun sentKey(store: KeyValueStore, instance: String): String? =
        store.get(keySentKey(PushDeviceManager.normalizeInstance(instance)))?.takeIf { it.isNotBlank() }

    fun recordSentKey(store: KeyValueStore, instance: String, p256dh: String?) =
        store.put(keySentKey(PushDeviceManager.normalizeInstance(instance)), p256dh)

    /** Forgets [instance]; answers whether any server still has this device through FCM. */
    fun remove(store: KeyValueStore, instance: String): Boolean {
        val norm = PushDeviceManager.normalizeInstance(instance)
        PushDeviceManager.clearRegistration(store, norm)
        recordSentKey(store, norm, null)
        val left = instances(store) - norm
        store.put(KEY_INSTANCES, left.joinToString("\n").ifEmpty { null })
        if (left.isEmpty()) store.put(KEY_OPTIONS, null)
        return left.isNotEmpty()
    }
}

/**
 * Subscribing this device to servers through FCM, and keeping them current when the token or the
 * Web Push [keys] change. Without [keys] (or when they cannot be made) the token goes alone, and
 * such a server sends only a generic push.
 */
class FcmPushRegistration(
    private val store: KeyValueStore,
    private val gateway: FirebaseGateway,
    private val label: String,
    private val keys: FcmWebPushKeys?,
) {
    /** Initialises Firebase with [config], subscribes the token on [api]; answers the subscription id. */
    suspend fun enroll(instance: String, api: ApiClient, config: FcmAndroidConfig, serverUrl: String?): String {
        if (!gateway.initialize(config)) {
            throw IllegalStateException("Firebase is already set up for another server's project")
        }
        val token = gateway.token()
        // An earlier subscription of this device (UnifiedPush, or an old token) is replaced in place.
        val previous = PushDeviceManager.savedDeviceId(store, instance)
        val sent = when (val choice = subscriptionKeys()) {
            is KeyChoice.Send -> choice.keys
            KeyChoice.Wait -> throw IllegalStateException("This device's push keys cannot be read right now; try again")
        }
        val device = api.subscribeFcmPush(token = token, label = label, deviceId = previous, keys = sent)
        FcmEnrollment.record(store, instance, device.id, serverUrl, config)
        FcmEnrollment.recordSentKey(store, instance, sent?.p256dh)
        return device.id
    }

    /** Removes [instance]'s FCM subscription here and on its server. */
    suspend fun unenroll(instance: String, api: ApiClient?) {
        val deviceId = PushDeviceManager.savedDeviceId(store, instance)
        val anyLeft = FcmEnrollment.remove(store, instance)
        if (api != null && !deviceId.isNullOrBlank()) {
            try {
                api.unsubscribePush(id = deviceId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                PpmLog.w(TAG, "Failed to remove the FCM subscription from the PPM server: ${e.message}")
            }
        }
        if (!anyLeft) runCatching { gateway.deleteToken() }
    }

    /** A new token: every server that has this device through FCM gets it, replacing the old entry. */
    suspend fun refreshToken(token: String, apiFor: (String) -> ApiClient?) {
        val instances = FcmEnrollment.instances(store)
        when (val choice = subscriptionKeys()) {
            is KeyChoice.Send -> for (instance in instances) resubscribe(instance, token, choice.keys, apiFor)
            // Sending the token without the keys would leave each server with none. Nothing goes
            // now; forgetting what each server was sent makes the next launch send token and keys.
            KeyChoice.Wait -> for (instance in instances) FcmEnrollment.recordSentKey(store, instance, null)
        }
    }

    /**
     * Gives the Web Push keys to every enrolled server that does not have the current ones: one
     * enrolled before the app had keys, or before they were made again. Sends nothing otherwise.
     */
    suspend fun sendKeysIfChanged(apiFor: (String) -> ApiClient?) {
        val enrolled = FcmEnrollment.instances(store).takeIf { it.isNotEmpty() } ?: return
        val sent = (subscriptionKeys() as? KeyChoice.Send)?.keys ?: return
        val behind = enrolled.filter { FcmEnrollment.sentKey(store, it) != sent.p256dh }
        if (behind.isEmpty()) return
        val token = gateway.token()
        for (instance in behind) resubscribe(instance, token, sent, apiFor)
    }

    private suspend fun resubscribe(instance: String, token: String, sent: FcmPushKeys?, apiFor: (String) -> ApiClient?) {
        val api = apiFor(instance) ?: return
        try {
            val previous = PushDeviceManager.savedDeviceId(store, instance)
            val device = api.subscribeFcmPush(token = token, label = label, deviceId = previous, keys = sent)
            PushDeviceManager.recordDeviceId(store, instance, device.id)
            FcmEnrollment.recordSentKey(store, instance, sent?.p256dh)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            PpmLog.w(TAG, "Failed to send the FCM token to a PPM server: ${e.message}")
        }
    }

    /** What goes to a server with the token. */
    private sealed interface KeyChoice {
        /** The token with these [keys]; `null` (the token alone) when this install can keep none. */
        class Send(val keys: FcmPushKeys?) : KeyChoice

        /** Keys are stored but cannot be read now: send nothing rather than the token without them. */
        data object Wait : KeyChoice
    }

    private fun subscriptionKeys(): KeyChoice {
        val held = keys ?: return KeyChoice.Send(null)
        return when (val loaded = held.getOrCreate()) {
            is FcmWebPushKeys.Loaded.Ready -> KeyChoice.Send(loaded.keys.subscriptionKeys)
            FcmWebPushKeys.Loaded.Unavailable -> {
                PpmLog.w(TAG, "No Web Push keys for FCM; the token goes without them")
                KeyChoice.Send(null)
            }
            FcmWebPushKeys.Loaded.Unreadable -> KeyChoice.Wait
        }
    }

    private companion object {
        const val TAG = "FcmPush"
    }
}
