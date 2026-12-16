package com.meld.android.diagnostics

import android.content.Context
import android.os.Build
import com.meld.ui.SheetDiagnostics
import com.metrolist.android.BuildConfig
import com.metrolist.android.utils.CrashHandler
import com.metrolist.shared.crash.CrashReport

/** Omar Music: turns a sheet that would not close into a report on the crash screen, which can be shared. */
object SheetReports {
    fun install(context: Context) {
        val appContext = context.applicationContext
        SheetDiagnostics.onStuck = { details, lastExpand ->
            val error = IllegalStateException(details, lastExpand)
            val report =
                CrashReport.create(
                    "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                    "Android ${Build.VERSION.RELEASE} (${Build.VERSION.SDK_INT}) / ${Build.MANUFACTURER} ${Build.MODEL} / sheet",
                    error,
                )
            CrashHandler.store(appContext).save(report, markPending = false)
            CrashHandler.launch(appContext, report.id)
        }
    }
}
