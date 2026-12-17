package com.meld.android.diagnostics

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.metrolist.android.BuildConfig
import com.metrolist.android.utils.CrashHandler
import com.metrolist.shared.crash.CrashReport

/**
 * Omar Music: catches the app hanging. A background thread posts a heartbeat to the main thread every second;
 * when none has run for [FREEZE_MS], it saves what the main thread is doing as a report and opens the crash screen,
 * which runs in its own process and so still works while the app is stuck. From there the report can be shared.
 * The report is not marked as a crash, so the next start is a normal one. Time the whole process spends paused
 * (Android freezes apps in the background) does not count: only silence the watchdog itself was awake to see.
 */
object FreezeWatchdog {
    @Volatile private var lastBeat = SystemClock.uptimeMillis()

    fun start(context: Context) {
        val appContext = context.applicationContext
        val main = Handler(Looper.getMainLooper())
        val beat = Runnable { lastBeat = SystemClock.uptimeMillis() }
        Thread(
            {
                var reported = false
                // How long the main thread has been silent while this thread was itself running on time.
                var stuckFor = 0L
                while (true) {
                    main.post(beat)
                    val before = SystemClock.uptimeMillis()
                    Thread.sleep(CHECK_MS)
                    val now = SystemClock.uptimeMillis()
                    when {
                        // The whole process was paused, as Android's freezer does to apps in the background:
                        // the main thread was not stuck, it just had no chance to run either.
                        now - before > CHECK_MS + PAUSE_SLACK_MS -> stuckFor = 0L
                        now - lastBeat < CHECK_MS + PAUSE_SLACK_MS -> stuckFor = 0L
                        else -> stuckFor += now - before
                    }
                    if (stuckFor == 0L) {
                        reported = false
                    } else if (stuckFor >= FREEZE_MS && !reported) {
                        reported = true
                        runCatching { report(appContext, stuckFor) }
                    }
                }
            },
            "OmarMusicFreezeWatchdog",
        ).apply {
            isDaemon = true
            priority = Thread.MIN_PRIORITY
            start()
        }
    }

    private fun report(
        context: Context,
        stuckForMs: Long,
    ) {
        val mainThread = Looper.getMainLooper().thread
        val error = MainThreadFrozen(stuckForMs / 1000).apply { stackTrace = mainThread.stackTrace }
        val report =
            CrashReport.create(
                "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                "Android ${Build.VERSION.RELEASE} (${Build.VERSION.SDK_INT}) / ${Build.MANUFACTURER} ${Build.MODEL} / ${mainThread.name}",
                error,
            )
        CrashHandler.store(context).save(report, markPending = false)
        CrashHandler.launch(context, report.id)
    }

    private class MainThreadFrozen(
        seconds: Long,
    ) : Exception("The app froze: its main thread has not responded for $seconds s. The stack below is where it is stuck.")

    private const val CHECK_MS = 1_000L
    private const val FREEZE_MS = 8_000L
    private const val PAUSE_SLACK_MS = 2_000L
}
