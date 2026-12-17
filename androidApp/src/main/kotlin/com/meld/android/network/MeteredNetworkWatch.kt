package com.meld.android.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.meld.network.DataSaver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Omar Music: follows whether the network in use is paid for by use, publishes it to [DataSaver] and counts the
 * app's data per kind of network. When an unmetered network comes back while the app is open, [onUnmetered] runs,
 * so that downloads waiting for Wi-Fi start.
 */
internal object MeteredNetworkWatch {
    fun start(
        context: Context,
        scope: CoroutineScope,
        onUnmetered: () -> Unit,
    ) {
        val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return
        val main = Handler(Looper.getMainLooper())
        DataSaver.publish(connectivity.isActiveNetworkMetered)

        fun update(metered: Boolean) {
            val was = DataSaver.metered.value
            if (metered == was) return
            // The data used so far belongs to the network that is being left.
            DataUsage.sample(was)
            DataSaver.publish(metered)
            if (!metered && ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) onUnmetered()
        }
        connectivity.registerDefaultNetworkCallback(
            object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(
                    network: Network,
                    capabilities: NetworkCapabilities,
                ) {
                    val metered = !capabilities.isUnmetered()
                    main.post { update(metered) }
                }
            },
        )
        // Opening the app is the moment a download that waited can start: a service may not be started from the
        // background.
        main.post {
            ProcessLifecycleOwner.get().lifecycle.addObserver(
                object : DefaultLifecycleObserver {
                    override fun onStart(owner: LifecycleOwner) {
                        if (!DataSaver.metered.value) onUnmetered()
                    }
                },
            )
        }
        scope.launch(Dispatchers.Main) {
            while (true) {
                DataUsage.sample(DataSaver.metered.value)
                delay(SAMPLE_MS)
            }
        }
    }

    private fun NetworkCapabilities.isUnmetered(): Boolean =
        hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) ||
            (
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                    hasCapability(NetworkCapabilities.NET_CAPABILITY_TEMPORARILY_NOT_METERED)
            )

    private const val SAMPLE_MS = 30_000L
}
