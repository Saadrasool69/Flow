@file:Suppress("UNUSED_PARAMETER")

package io.github.aedev.flow.utils

import android.content.Context

/**
 * Compatibility shim for legacy call sites.
 *
 * Custom crash capture, persistent crash reports, and in-memory breadcrumbs are disabled.
 * The app keeps Android's default uncaught-exception handling and its on-demand diagnostics.
 */
object FlowCrashHandler {
    /**
     * Kept for source compatibility. No memory snapshot callback is retained.
     */
    var holdingsReader: (() -> String)?
        get() = null
        set(value) = Unit

    /** Custom crash collection is intentionally not installed. */
    fun install(context: Context) = Unit

    /** Legacy breadcrumb calls are intentionally ignored. */
    fun recordPhase(
        phase: String,
        detail: String,
    ) = Unit
}
