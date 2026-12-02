package dev.ohmyoops.ppm.app.update

import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.Signature
import android.content.pm.SigningInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowSigningInfo

/** What the updater checks before and while Android installs an update, as measured on Android 10. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class UpdateInstallChecksTest {
    private val app = "dev.ohmyoops.ppm"
    private val ours = Signature("0102030405")
    private val theirs = Signature("0a0b0c0d0e")

    private fun signingInfo(vararg signers: Signature): SigningInfo =
        Shadow.newInstanceOf(SigningInfo::class.java).also {
            Shadow.extract<ShadowSigningInfo>(it).setSignatures(arrayOf(*signers))
        }

    @Suppress("DEPRECATION")
    private fun info(
        version: Int,
        signingInfo: SigningInfo? = null,
        signatures: Array<Signature>? = null,
        packageName: String = app,
    ) = PackageInfo().apply {
        this.packageName = packageName
        versionCode = version
        this.signingInfo = signingInfo
        this.signatures = signatures
    }

    private val installed = info(1009, signingInfo = signingInfo(ours))

    @Test
    fun `an archive Android 10 reads with no signing info is checked by its old signatures`() {
        val update = info(2000, signingInfo = null, signatures = arrayOf(ours))
        assertNull(updateRefusal(app, update, installed))
    }

    @Test
    fun `an update signed with another key is refused, whichever field holds its signer`() {
        val reason = "The update is signed with another key than this app. Uninstall this app, then install the update."
        assertEquals(reason, updateRefusal(app, info(2000, signatures = arrayOf(theirs)), installed))
        assertEquals(reason, updateRefusal(app, info(2000, signingInfo = signingInfo(theirs)), installed))
    }

    @Test
    fun `an update signed with this app's key is taken`() {
        assertNull(updateRefusal(app, info(2000, signingInfo = signingInfo(ours)), installed))
    }

    @Test
    fun `another app or a version that is not newer is refused`() {
        assertEquals(
            "The download is not PPM for Android.",
            updateRefusal(app, info(2000, signatures = arrayOf(ours), packageName = "other.app"), installed),
        )
        assertEquals(
            "The download is not newer than this app.",
            updateRefusal(app, info(1009, signatures = arrayOf(ours)), installed),
        )
    }

    private fun answer(session: Int) = Intent().putExtra(PackageInstaller.EXTRA_SESSION_ID, session)

    @Test
    fun `only the session the app waits on is heard, not the one it abandoned`() {
        // Android 10 answers "aborted" for the abandoned session 7 before "confirm" for the new session 8.
        assertFalse(isCurrentInstallSession(answer(7), 8))
        assertTrue(isCurrentInstallSession(answer(8), 8))
        assertFalse(isCurrentInstallSession(answer(8), null))
        assertFalse(isCurrentInstallSession(Intent(), 8))
    }
}
