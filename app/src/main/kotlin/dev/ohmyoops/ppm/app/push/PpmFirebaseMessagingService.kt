package dev.ohmyoops.ppm.app.push

import android.content.Context
import android.os.Build
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import dev.ohmyoops.ppm.app.KeystoreSecrets
import dev.ohmyoops.ppm.app.PrefsStore
import dev.ohmyoops.ppm.client.defaultAndroidPushLabel
import dev.ohmyoops.ppm.design.PpmLog
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * PPM's FCM messages: data-only, `data["ppm"]` is the Web Push payload (encrypted for this install,
 * or plain JSON from a server that does not encrypt), drawn on the same channels and with the same
 * tap target as a UnifiedPush message. A message with nothing readable shows a generic notification.
 */
class PpmFirebaseMessagingService : FirebaseMessagingService() {

    override fun onMessageReceived(message: RemoteMessage) {
        val appContext = applicationContext ?: this
        val keys = FcmWebPushKeys(KeystoreSecrets(appContext))
        val payload = fcmPushPayload(message.data, keys::decrypt) ?: run {
            PpmLog.w(TAG, "An FCM message had no readable PPM payload; showing a generic notification")
            GENERIC_FCM_PAYLOAD
        }
        val prefs = PrefsStore(appContext)
        // A relative url opens on the server that sent it; FCM does not say which, so the first
        // server enrolled through FCM (with one Firebase project per app, usually the only one).
        val fallbackUrl = FcmEnrollment.instances(prefs).firstNotNullOfOrNull {
            PushDeviceManager.resolveServerUrl(appContext, prefs, it)
        }
        NotificationChannels.showPushNotification(appContext, payload, fallbackUrl)
    }

    @Deprecated("Messaging 26 also reports a token through onRegistered; both are handled.")
    override fun onNewToken(token: String) = resubscribe(token)

    override fun onRegistered(token: String) = resubscribe(token)

    /** Sends a new token to every server enrolled through FCM; the same token twice only updates. */
    private fun resubscribe(token: String) {
        val appContext = applicationContext ?: this
        val prefs = PrefsStore(appContext)
        if (FcmEnrollment.instances(prefs).isEmpty()) return
        // Runs on Firebase's worker thread; blocking keeps the process alive until the servers have it.
        runBlocking {
            withTimeoutOrNull(TOKEN_REFRESH_TIMEOUT_MS) {
                registration(appContext, prefs).refreshToken(token) { PushDeviceManager.resolveApiClient(appContext, prefs, it) }
            } ?: PpmLog.w(TAG, "Sending the new FCM token to the PPM servers timed out")
        }
    }

    companion object {
        private const val TAG = "FcmPush"
        private const val TOKEN_REFRESH_TIMEOUT_MS = 30_000L

        private fun registration(context: Context, prefs: PrefsStore) = FcmPushRegistration(
            prefs,
            AndroidFirebaseGateway(context),
            defaultAndroidPushLabel(Build.MODEL),
            FcmWebPushKeys(KeystoreSecrets(context)),
        )

        /**
         * At launch, once Firebase runs: a server enrolled before this install had Web Push keys
         * (or before they were made again) is sent them, so it can encrypt from then on. Runs off
         * the main thread; a server that cannot be reached is tried again at the next launch.
         */
        suspend fun sendKeysIfChanged(context: Context) {
            val prefs = PrefsStore(context)
            if (FcmEnrollment.instances(prefs).isEmpty()) return
            runCatching {
                registration(context, prefs).sendKeysIfChanged { PushDeviceManager.resolveApiClient(context, prefs, it) }
            }.onFailure { PpmLog.w(TAG, "Could not send the FCM push keys at launch: ${it.message}") }
        }
    }
}
