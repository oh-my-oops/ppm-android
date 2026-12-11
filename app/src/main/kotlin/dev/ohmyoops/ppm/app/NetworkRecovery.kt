package dev.ohmyoops.ppm.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Handler
import android.os.Looper

/**
 * Tells [onChange] when a network with internet comes up or changes, while the app is in front.
 *
 * The request leaves out `NOT_VPN` on purpose: a VPN such as Tailscale is a network of its own,
 * and the default-network callback does not always report it when it comes up beside Wi-Fi. It
 * answers on the main thread, which is the one the app's models are driven from. A callback
 * also fires once for each network already up when it is registered; whoever listens must
 * treat that as a no-op when nothing failed ([AppModel.networkChanged] does).
 */
class NetworkRecovery(context: Context, private val onChange: () -> Unit) {
    private val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private val main = Handler(Looper.getMainLooper())
    private var callback: ConnectivityManager.NetworkCallback? = null

    fun start() {
        if (callback != null) return
        val manager = manager ?: return
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        val next = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = onChange()

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) = onChange()
        }
        if (runCatching { manager.registerNetworkCallback(request, next, main) }.isSuccess) callback = next
    }

    fun stop() {
        val current = callback ?: return
        callback = null
        runCatching { manager?.unregisterNetworkCallback(current) }
    }
}
