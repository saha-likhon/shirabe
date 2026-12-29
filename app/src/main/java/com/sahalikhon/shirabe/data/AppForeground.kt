package com.sahalikhon.shirabe.data

/** True while MainActivity is started; floating overlays hide then
 *  so in-app and overlay visualizer/mini-player never duplicate. */
object AppForeground {
    @Volatile var isForeground: Boolean = false
}
