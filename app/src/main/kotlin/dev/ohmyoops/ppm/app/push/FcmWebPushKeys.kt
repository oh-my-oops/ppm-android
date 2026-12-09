package dev.ohmyoops.ppm.app.push

import com.google.crypto.tink.apps.webpush.WebPushHybridDecrypt
import com.google.crypto.tink.subtle.EllipticCurves
import dev.ohmyoops.ppm.client.FcmPushKeys
import dev.ohmyoops.ppm.client.SecretStore
import dev.ohmyoops.ppm.design.PpmLog
import dev.ohmyoops.ppm.protocol.WireJson
import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.protocol.obj
import dev.ohmyoops.ppm.protocol.string
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.math.BigInteger
import java.security.SecureRandom
import java.security.interfaces.ECPrivateKey
import java.util.Base64

/**
 * This install's Web Push keys for FCM: a P-256 key pair and a 16-byte auth secret, made once and
 * kept in [secrets] (on a device [dev.ohmyoops.ppm.app.KeystoreSecrets], sealed by a key that never
 * leaves the Android Keystore). The public half goes to every server with the FCM token, which
 * encrypts `data.ppm` with it as RFC 8291 says, exactly as it does for a browser.
 *
 * Keys the store can no longer read (a restore onto another device, a Keystore wiped) are made
 * again; [FcmPushRegistration.sendKeysIfChanged] then gives every server the new ones.
 */
class FcmWebPushKeys(private val secrets: SecretStore) {

    /** The keys as they are kept: the private scalar, the uncompressed public point, the auth secret. */
    class Material(val privateKey: ByteArray, val publicKey: ByteArray, val authSecret: ByteArray) {
        /** What a server is sent, shaped as a browser subscription's `keys`. */
        val subscriptionKeys: FcmPushKeys
            get() = FcmPushKeys(p256dh = base64Url(publicKey), auth = base64Url(authSecret))
    }

    /** What [getOrCreate] found. */
    sealed interface Loaded {
        /** The keys: the stored ones, or new ones just made and stored. */
        class Ready(val keys: Material) : Loaded

        /**
         * Keys are stored but cannot be opened right now (the Keystore failing for a moment). They
         * are left as they are: making new ones would leave every server with keys this install no
         * longer has.
         */
        data object Unreadable : Loaded

        /** None are stored and new ones could not be stored: the Keystore cannot be used here. */
        data object Unavailable : Loaded
    }

    /** The keys already made, `null` when there are none or they cannot be read. Never makes any. */
    fun current(): Material? = runCatching { secrets.read(ACCOUNT)?.let(::parse) }
        .onFailure { PpmLog.w(TAG, "Could not read the FCM push keys: ${it.message}") }
        .getOrNull()

    /**
     * The keys, made and stored the first time; the same ones on every later call. New keys replace
     * stored ones only when there are none, or when the stored entry opens but is not keys.
     */
    fun getOrCreate(): Loaded = synchronized(LOCK) {
        val raw = runCatching { secrets.read(ACCOUNT) }.getOrNull()
        if (raw != null) {
            parse(raw)?.let { return Loaded.Ready(it) }
            PpmLog.w(TAG, "The stored FCM push keys are not keys; making new ones")
        } else if (runCatching { secrets.contains(ACCOUNT) }.getOrDefault(true)) {
            PpmLog.w(TAG, "The stored FCM push keys cannot be opened now; leaving them as they are")
            return Loaded.Unreadable
        }
        val made = generate()
        runCatching { secrets.write(ACCOUNT, serialize(made)) }
            .onFailure {
                PpmLog.w(TAG, "Could not store FCM push keys: ${it.message}")
                return Loaded.Unavailable
            }
        Loaded.Ready(made)
    }

    /**
     * Decrypts one `aes128gcm` body (RFC 8188 header with the sender's key as key id, one record)
     * with this install's keys. `null` when there are no keys or the body does not decrypt.
     */
    fun decrypt(body: ByteArray): ByteArray? {
        val keys = current() ?: return null
        return decryptWith(keys, body)
    }

    companion object {
        private const val TAG = "FcmPush"
        private const val ACCOUNT = "push.fcm.webpush-keys"
        private const val VERSION = 1
        private const val PRIVATE_KEY_BYTES = 32
        private const val PUBLIC_KEY_BYTES = 65
        private const val AUTH_SECRET_BYTES = 16
        private val LOCK = Any()

        fun generate(random: SecureRandom = SecureRandom()): Material {
            val pair = EllipticCurves.generateKeyPair(EllipticCurves.CurveType.NIST_P256)
            val publicKey = EllipticCurves.pointEncode(
                EllipticCurves.CurveType.NIST_P256,
                EllipticCurves.PointFormatType.UNCOMPRESSED,
                (pair.public as java.security.interfaces.ECPublicKey).w,
            )
            val privateKey = fixedLength((pair.private as ECPrivateKey).s, PRIVATE_KEY_BYTES)
            val auth = ByteArray(AUTH_SECRET_BYTES).also(random::nextBytes)
            return Material(privateKey, publicKey, auth)
        }

        /** RFC 8291 decryption with Tink's `apps-webpush`; `null` for anything that does not decrypt. */
        fun decryptWith(keys: Material, body: ByteArray): ByteArray? = runCatching {
            WebPushHybridDecrypt.Builder()
                .withAuthSecret(keys.authSecret)
                .withRecipientPublicKey(keys.publicKey)
                .withRecipientPrivateKey(keys.privateKey)
                .build()
                .decrypt(body, null)
        }.onFailure { PpmLog.w(TAG, "An FCM payload did not decrypt: ${it.javaClass.simpleName}") }
            .getOrNull()

        private fun serialize(keys: Material): String = buildJsonObject {
            put("v", VERSION)
            put("d", base64Url(keys.privateKey))
            put("p256dh", base64Url(keys.publicKey))
            put("auth", base64Url(keys.authSecret))
        }.toString()

        private fun parse(raw: String): Material? {
            val obj = WireJson.parseOrNull(raw)?.obj ?: return null
            val privateKey = obj["d"].string?.let(::decodeBase64) ?: return null
            val publicKey = obj["p256dh"].string?.let(::decodeBase64) ?: return null
            val auth = obj["auth"].string?.let(::decodeBase64) ?: return null
            if (privateKey.size != PRIVATE_KEY_BYTES || publicKey.size != PUBLIC_KEY_BYTES ||
                publicKey[0] != 0x04.toByte() || auth.size != AUTH_SECRET_BYTES
            ) return null
            return Material(privateKey, publicKey, auth)
        }

        private fun fixedLength(value: BigInteger, size: Int): ByteArray {
            val bytes = value.toByteArray()
            return when {
                bytes.size == size -> bytes
                bytes.size > size -> bytes.copyOfRange(bytes.size - size, bytes.size)
                else -> ByteArray(size - bytes.size) + bytes
            }
        }

        fun base64Url(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

        /** base64url or standard base64, padded or not; `null` when it is neither. */
        fun decodeBase64(text: String): ByteArray? = runCatching {
            val normalized = text.trim().replace('+', '-').replace('/', '_').trimEnd('=')
            Base64.getUrlDecoder().decode(normalized)
        }.getOrNull()
    }
}
