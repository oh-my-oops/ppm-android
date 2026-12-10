package dev.ohmyoops.ppm.app.push

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.firebase.messaging.RemoteMessage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * An FCM message through the app's own [PpmFirebaseMessagingService], meant to run on the code a
 * release ships (`-PppmTestBuildType=release`): R8 inlines the decryption and the payload parsing
 * into the service, so this reaches them only through the service, the one name R8 keeps. The
 * keys are a TS fixture's, stored as KeystoreSecrets stores them; the body is the TS encryptor's.
 */
@RunWith(AndroidJUnit4::class)
class FcmMinifiedPushTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val manager = context.getSystemService(NotificationManager::class.java)

    @Before
    fun setUp() {
        if (Build.VERSION.SDK_INT >= 33) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        manager.cancelAll()
        storeSecret(KEYS_ACCOUNT, """{"v":1,"d":"$PRIVATE_KEY","p256dh":"$P256DH","auth":"$AUTH"}""")
    }

    @After
    fun tearDown() {
        manager.cancelAll()
        secretPrefs().edit().remove(KEYS_ACCOUNT).commit()
    }

    @Test
    fun anEncryptedPayloadIsDecryptedAndShown() {
        deliver(mapOf("ppm" to ENCRYPTED_BODY))
        val shown = awaitNotification()
        assertEquals("Cần duyệt", shown.title())
        assertEquals("ppm — Bash cần quyền 🔐 “rm -rf build”", shown.text())
    }

    @Test
    fun aPlainPayloadFromAnOlderServerIsShown() {
        deliver(mapOf("ppm" to """{"title":"Test · plain","body":"Push notifications from PPM are working.","url":"/","tag":"ppm-test"}"""))
        val shown = awaitNotification()
        assertEquals("Test · plain", shown.title())
        assertEquals("Push notifications from PPM are working.", shown.text())
    }

    @Test
    fun aGenericPushIsShownAsGeneric() {
        deliver(mapOf("generic" to "1"))
        val shown = awaitNotification()
        assertEquals("PPM", shown.title())
        assertEquals("New notification. Open PPM to see it.", shown.text())
    }

    @Test
    fun aBodyThatDoesNotDecryptIsShownAsGeneric() {
        deliver(mapOf("ppm" to ENCRYPTED_BODY.reversed()))
        assertEquals("PPM", awaitNotification().title())
    }

    private fun deliver(data: Map<String, String>) {
        val service = PpmFirebaseMessagingService()
        ContextWrapper::class.java.getDeclaredMethod("attachBaseContext", Context::class.java)
            .apply { isAccessible = true }
            .invoke(service, context)
        val bundle = Bundle().apply { data.forEach { (k, v) -> putString(k, v) } }
        service.onMessageReceived(RemoteMessage(bundle))
    }

    private fun awaitNotification(): Notification {
        val deadline = SystemClock.uptimeMillis() + 5_000
        while (SystemClock.uptimeMillis() < deadline) {
            manager.activeNotifications.firstOrNull()?.let { return it.notification }
            SystemClock.sleep(100)
        }
        throw AssertionError("no notification was shown")
    }

    private fun Notification.title() = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
    private fun Notification.text() = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()

    private fun secretPrefs() = context.getSharedPreferences("ppm_secrets", Context.MODE_PRIVATE)

    /** What KeystoreSecrets.write stores: AES-GCM under its Keystore alias, IV first, base64. */
    private fun storeSecret(account: String, secret: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, keystoreKey())
        val sealed = cipher.iv + cipher.doFinal(secret.toByteArray(Charsets.UTF_8))
        secretPrefs().edit().putString(account, Base64.encodeToString(sealed, Base64.NO_WRAP)).commit()
    }

    private fun keystoreKey(): SecretKey {
        val keystore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keystore.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val ALIAS = "ppm-server-passwords"
        const val KEYS_ACCOUNT = "push.fcm.webpush-keys"

        // app/src/test/resources/push/ts-web-push-fixtures.json, case "vietnamese".
        const val PRIVATE_KEY = "QyW1z826S2jQKZxTOZTG6qiVc4bsIwOOJuB2F5mCDhY"
        const val P256DH = "BHcaYvpN1_2ANHghWz8RAQHQXDp15dnJWL0ir7QvMYdoGEWdr51k6kqVGGMhow83NZX2NmLjKtIUQ6331JSMuIM"
        const val AUTH = "WdDI4rxcbfBZv1NOF_B2Ug"
        const val ENCRYPTED_BODY = "u5WKJEWPHYn2rARTN7xM6AAAEABBBMU59OS-m1kbkR-3IBtOl9b4F9Mc_QQ00INyWSIU5Yr462mGEvvUK_9beuvDhCZf6KNxxcImwLPDHDuXTQTG0_x0XqoLwRiQ_GUY5a-dUI23WyWAhtBUY7WAqwxWnme_pZNF5sGU0-jk_vlCGyF4MNI6CuMISTx3FpoCysyTDfPI16wSK7DS7w9jGaDlaGZCW5Dp5I3U7SLsB_AUAS1s0JG0ReomOTwZQR1S4hz9EyoP6zRsAg_Q0Jj2OsPiFlHbq8yerZnjiX5ftmzwEI1uKLTgaLhMzJgnJQ"
    }
}
