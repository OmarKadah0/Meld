package com.meld.ui

/**
 * Omar Music: evidence for a sheet that will not close. A collapse that has not reached the collapsed position
 * after [STUCK_AFTER_MS] is reported here with the sheet's numbers and the stack of whatever last asked it to
 * expand; the Android app saves that as a report the user can share. Reported once per process.
 */
object SheetDiagnostics {
    const val STUCK_AFTER_MS = 1_500L

    /** Set by the platform: receives the report's text and the stack of the last expand request. */
    var onStuck: ((details: String, lastExpand: Throwable?) -> Unit)? = null

    private var reported = false

    fun report(
        details: String,
        lastExpand: Throwable?,
    ) {
        if (reported) return
        reported = true
        runCatching { onStuck?.invoke(details, lastExpand) }
    }
}

/** Where an expand request came from, kept so a sheet that re-opens on its own can be traced. */
class SheetExpandRequest : Throwable("Last expand request of the sheet")

/** Where the last direct move of the sheet came from: a drag, a scroll handed to it, or a resize. */
class SheetMoveRequest(
    what: String,
) : Throwable(what)
