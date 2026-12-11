package dev.ohmyoops.ppm.app

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The real activity, started and stopped: 6f40590a built its network listener as a field, which
 * asked for a system service before `onCreate` and crashed the app on every launch.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = PpmApplication::class)
class MainActivityNetworkRecoveryTest {
    /** [NetworkRecovery]'s own callbacks: other parts of the app listen to the network too. */
    private fun callbacks(): Int {
        val manager = ApplicationProvider.getApplicationContext<Context>().getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        return shadowOf(manager).networkCallbacks.count { it.javaClass.name.startsWith(NetworkRecovery::class.java.name) }
    }

    @Test
    fun `the activity starts, listens for networks while in front, and stops listening when it goes`() {
        // The merged manifest declares it; this module's unit tests have none.
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).grantPermissions(app.packageName + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
        val before = callbacks()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        assertEquals(before + 1, callbacks())
        controller.pause().stop()
        assertEquals(before, callbacks())
        controller.restart()
        assertEquals(before + 1, callbacks())
        controller.stop().destroy()
        assertEquals(before, callbacks())
    }
}
