package app.bbmplay

import android.content.*
import android.net.Uri
import app.bbmplay.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

/** Knows from Android itself whether the phone is on a car's screen (Android Auto), or whether this is the car (Android Automotive). */
class Car(private val c: Context) {
    companion object { private val WHERE: Uri = Uri.parse("content://androidx.car.app.connection"); private const val NEWS = "androidx.car.app.connection.action.CAR_CONNECTION_UPDATED" }
    /** 0 no car, 1 the car itself, 2 a phone on the car's screen. */
    val on = MutableStateFlow(0)
    private val ear = object : BroadcastReceiver() { override fun onReceive(x: Context, i: Intent) = look() }
    fun start(app: Bbm) { val f = IntentFilter(NEWS); runCatching { if (android.os.Build.VERSION.SDK_INT >= 33) c.registerReceiver(ear, f, Context.RECEIVER_EXPORTED) else @Suppress("UnspecifiedRegisterReceiverFlag") c.registerReceiver(ear, f) }
        look(); app.scope.launch { on.collect { app.inCar(it > 0) } } }
    fun look() { CoroutineScope(Dispatchers.IO).launch { on.value = if (c.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_AUTOMOTIVE)) 1 else runCatching { c.contentResolver.query(WHERE, arrayOf("CarConnectionState"), null, null, null)?.use { q -> val i = q.getColumnIndex("CarConnectionState"); if (i >= 0 && q.moveToNext()) q.getInt(i) else 0 } }.getOrNull() ?: 0 } }
}
