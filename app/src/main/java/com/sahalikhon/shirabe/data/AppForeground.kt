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

    /** True while LockScreenActivity is showing: it has its own
     *  visualizer strip, so the floating overlay must hide or the
     *  lock screen shows two visualizers at once. MainActivity
     *  alone cannot signal this (it is stopped then, which reads
     *  as "background, show overlay"). */
    private val _lockScreenVisible = MutableStateFlow(false)
    val lockScreenFlow: StateFlow<Boolean> =
        _lockScreenVisible.asStateFlow()
    var lockScreenVisible: Boolean
        get() = _lockScreenVisible.value
        set(value) { _lockScreenVisible.value = value }
}

/** Single decision point for both floating overlays. */
object OverlayVisibility {
    fun shouldShow(
        enabled: Boolean,
        appForeground: Boolean,
        hasContent: Boolean,
        canDrawOverlays: Boolean,
        lockScreenVisible: Boolean = false,
    ): Boolean = enabled && !appForeground && hasContent &&
        canDrawOverlays && !lockScreenVisible
}
