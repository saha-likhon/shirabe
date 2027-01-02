package app.bbmplay

import org.junit.Assert.assertEquals
import org.junit.Test

/** The exported PlayService: only trusted controllers browse the library. */
class PlayServiceAccessTest {
    private val own = "com.sahalikhon.shirabe"
    private fun access(pkg: String, uid: Int = 10_123, notif: Boolean = false,
                       auto: Boolean = false, automotive: Boolean = false, trusted: Boolean = false) =
        controllerAccess(pkg, own, uid, notif, auto, automotive, trusted)

    @Test fun trustedControllersGetFullAccess() {
        assertEquals(ControllerAccess.Full, access(own))
        assertEquals(ControllerAccess.Full, access("com.android.systemui", notif = true))
        assertEquals(ControllerAccess.Full, access("com.google.android.projection.gearhead", auto = true))
        assertEquals(ControllerAccess.Full, access("com.android.car", automotive = true))
        assertEquals(ControllerAccess.Full, access("android", uid = 1000))
        assertEquals(ControllerAccess.Full, access("com.google.android.googlequicksearchbox"))
        assertEquals(ControllerAccess.Full, access("com.android.bluetooth"))
        assertEquals(ControllerAccess.Full, access("com.example.listener", trusted = true))
    }

    @Test fun anyOtherAppGetsBasicTransportOnly() {
        assertEquals(ControllerAccess.Basic, access("com.example.other"))
        assertEquals(ControllerAccess.Basic, access("com.sahalikhon.shirabe.evil"))
        assertEquals(ControllerAccess.Basic, access(""))
    }
}
