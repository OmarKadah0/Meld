package com.meld.android.network

import android.net.TrafficStats
import android.os.Process
import android.os.SystemClock
import com.metrolist.shared.settings.Settings
import java.util.Calendar
import kotlin.math.abs

/**
 * Omar Music: the data this app used this month, counted by the app itself, split between metered networks (mobile
 * data) and the others (Wi-Fi). Android keeps a running total of the app's traffic since the phone started; each
 * sample adds what was used since the one before to the kind of network in use. Runs on the main thread.
 */
internal object DataUsage {
    private var lastTotal = -1L

    fun sample(metered: Boolean) {
        val uid = Process.myUid()
        val received = TrafficStats.getUidRxBytes(uid)
        val sent = TrafficStats.getUidTxBytes(uid)
        if (received == TrafficStats.UNSUPPORTED.toLong() || sent == TrafficStats.UNSUPPORTED.toLong()) return
        val total = received + sent
        val settings = Settings.shared
        val month = currentMonth()
        if (settings.meldDataUsageMonth != month) {
            settings.meldDataUsageMonth = month
            settings.meldDataUsageMobile = 0L
            settings.meldDataUsageWifi = 0L
        }
        if (lastTotal < 0) {
            // A new run of the app: if the phone has not restarted since the last count, the total goes on from it.
            val boot = bootMinute()
            val sameBoot = abs(settings.meldDataUsageBoot - boot) <= 1
            val saved = settings.meldDataUsageLastTotal
            lastTotal = if (sameBoot && saved in 0..total) saved else total
            settings.meldDataUsageBoot = boot
        }
        val used = total - lastTotal
        lastTotal = total
        if (used > 0) {
            if (metered) settings.meldDataUsageMobile += used else settings.meldDataUsageWifi += used
        }
        settings.meldDataUsageLastTotal = total
    }

    private fun currentMonth(): String {
        val now = Calendar.getInstance()
        return "${now.get(Calendar.YEAR)}-${now.get(Calendar.MONTH) + 1}"
    }

    private fun bootMinute(): Long = (System.currentTimeMillis() - SystemClock.elapsedRealtime()) / 60_000L
}
