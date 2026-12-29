package com.sahalikhon.shirabe.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** True while MainActivity is started; floating overlays hide then
 *  so in-app and overlay visualizer/mini-player never duplicate.
 *  A flow (not a plain flag) so overlay services react the instant
 *  the app comes to / leaves the foreground — no polling delay. */
object AppForeground {
    private val _isForeground = MutableStateFlow(false)
    val flow: StateFlow<Boolean> = _isForeground.asStateFlow()
    var isForeground: Boolean
        get() = _isForeground.value
        set(value) { _isForeground.value = value }
}

/** Single decision point for both floating overlays. */
object OverlayVisibility {
    fun shouldShow(
        enabled: Boolean,
        appForeground: Boolean,
        hasContent: Boolean,
        canDrawOverlays: Boolean,
    ): Boolean = enabled && !appForeground && hasContent && canDrawOverlays
}
