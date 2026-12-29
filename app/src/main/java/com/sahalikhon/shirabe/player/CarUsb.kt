package com.sahalikhon.shirabe.player

import android.Manifest
import android.annotation.SuppressLint
import android.app.UiModeManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Car + USB-DAC detection and exact-output routing.
 *
 * Car: Android Auto projection is announced by the Car App library
 * broadcast (androidx.car.app.connection.action.CAR_CONNECTION_UPDATED,
 * extra "CarConnectionState": 0 none, 1 native/AAOS, 2 projection);
 * car Bluetooth is inferred from the connected A2DP/SCO device name;
 * UiModeManager car mode covers AAOS head units. Reading a Bluetooth
 * device name needs BLUETOOTH_CONNECT on Android 12+ — without it the
 * name is simply unavailable and detection degrades gracefully.
 *
 * USB exact output: the USB device is set as the player's preferred
 * device, and on Android 14+ (API 34) a bit-perfect
 * [AudioMixerAttributes] profile is requested when the phone exposes
 * one for that device. Support is OEM-optional, so the status text
 * always says honestly what was actually applied.
 */
object CarUsb {

    data class Status(
        val androidAuto: Boolean = false,
        val carMode: Boolean = false,
        val bluetoothCarName: String? = null,
        val bluetoothNameKnown: Boolean = true,
        val usbName: String? = null,
        val usbExactMessage: String = "",
    ) {
        val carDetected: Boolean
            get() = androidAuto || carMode || bluetoothCarName != null

        val carStatusText: String
            get() = when {
                androidAuto -> "Android Auto connected"
                carMode -> "Car mode (Android Automotive)"
                bluetoothCarName != null -> "Car Bluetooth: $bluetoothCarName"
                !bluetoothNameKnown ->
                    "No car detected (allow Nearby devices to name Bluetooth cars)"
                else -> "No car detected"
            }

        val usbStatusText: String
            get() = when {
                usbName == null -> "No USB DAC detected"
                usbExactMessage.isNotBlank() -> usbExactMessage
                else -> "USB audio connected: $usbName"
            }
    }

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status.asStateFlow()

    @Volatile private var androidAutoConnected = false
    @Volatile private var registered = false
    @Volatile private var usbExactMessage = ""
    private var appContext: Context? = null
    private var onDevicesChanged: (() -> Unit)? = null

    private val carKeywords = listOf(
        "car", "auto", "vehicle", "handsfree", "hands-free", "toyota",
        "honda", "hyundai", "kia", "ford", "chevrolet", "nissan",
        "mazda", "subaru", "volkswagen", "vw ", "bmw", "mercedes",
        "audi", "tesla", "suzuki", "mitsubishi", "renault", "peugeot",
        "skoda", "tata", "mahindra", "maruti", "mg ", "byd", "jeep",
        "dodge", "ram ", "gmc", "lexus", "acura", "infiniti", "volvo",
        "porsche", "land rover", "jaguar", "mini ", "fiat", "opel",
        "carplay", "android auto", "head unit", "headunit", "stereo",
    )

    private val carReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // CarConnection state: 0 = not connected, 1 = native
            // (AAOS), 2 = projection (Android Auto).
            val state = intent.getIntExtra("CarConnectionState", 0)
            androidAutoConnected = state == 2 || state == 1
            refresh(context)
            onDevicesChanged?.invoke()
        }
    }

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            appContext?.let { refresh(it) }
            onDevicesChanged?.invoke()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            appContext?.let { refresh(it) }
            onDevicesChanged?.invoke()
        }
    }

    /**
     * Start listening (idempotent). [onChanged] fires on the main
     * thread whenever car/USB routing may need re-applying.
     */
    @Synchronized
    fun register(context: Context, onChanged: () -> Unit) {
        appContext = context.applicationContext
        onDevicesChanged = onChanged
        if (!registered) {
            registered = true
            runCatching {
                ContextCompat.registerReceiver(
                    context.applicationContext,
                    carReceiver,
                    IntentFilter(
                        "androidx.car.app.connection.action.CAR_CONNECTION_UPDATED",
                    ),
                    ContextCompat.RECEIVER_EXPORTED,
                )
            }
            runCatching {
                val audioManager = context.getSystemService(AudioManager::class.java)
                audioManager?.registerAudioDeviceCallback(
                    deviceCallback,
                    Handler(Looper.getMainLooper()),
                )
            }
        }
        refresh(context)
    }

    fun hasBluetoothPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < 31 ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT,
            ) == PackageManager.PERMISSION_GRANTED

    /** Re-read output devices and publish a fresh [Status]. */
    fun refresh(context: Context) {
        val audioManager = context.getSystemService(AudioManager::class.java)
        val devices = runCatching {
            audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.toList()
        }.getOrNull().orEmpty()
        val nameKnown = hasBluetoothPermission(context)
        var bluetoothCar: String? = null
        var usbName: String? = null
        for (device in devices) {
            val name = runCatching { device.productName?.toString() }
                .getOrNull()?.trim().orEmpty()
            when (device.type) {
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                -> {
                    if (name.isNotBlank() &&
                        carKeywords.any { name.lowercase().contains(it) }
                    ) {
                        bluetoothCar = name
                    }
                }
                AudioDeviceInfo.TYPE_USB_DEVICE,
                22 /* TYPE_USB_HEADSET, API 26 */ ,
                AudioDeviceInfo.TYPE_USB_ACCESSORY,
                -> usbName = name.ifBlank { "USB audio device" }
            }
        }
        val uiMode = context.getSystemService(UiModeManager::class.java)
        val carMode = runCatching {
            uiMode?.currentModeType == Configuration.UI_MODE_TYPE_CAR
        }.getOrDefault(false)
        _status.value = Status(
            androidAuto = androidAutoConnected,
            carMode = carMode,
            bluetoothCarName = bluetoothCar,
            bluetoothNameKnown = nameKnown,
            usbName = usbName,
            usbExactMessage = usbExactMessage,
        )
    }

    private fun usbDevice(context: Context): AudioDeviceInfo? {
        val audioManager = context.getSystemService(AudioManager::class.java)
        return runCatching {
            audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                ?.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                        it.type == 22 /* TYPE_USB_HEADSET */ ||
                        it.type == AudioDeviceInfo.TYPE_USB_ACCESSORY
                }
        }.getOrNull()
    }

    /**
     * Apply (or clear) USB exact output on [player]. Returns the
     * honest status message, also published in [status].
     * [trackSampleRate] prefers a bit-perfect profile matching the
     * current track when the phone offers several.
     */
    // App-internal Media3 unstable API use (ExoPlayer.setPreferredAudioDevice);
    // opt-in declared below, lint detector does not accept it.
    @SuppressLint("UnsafeOptInUsageError")
    @OptIn(androidx.media3.common.util.UnstableApi::class)
    fun applyUsbExact(
        context: Context,
        player: ExoPlayer,
        enabled: Boolean,
        trackSampleRate: Int,
    ): String {
        val device = usbDevice(context)
        val message = when {
            !enabled -> {
                runCatching { player.setPreferredAudioDevice(null) }
                if (Build.VERSION.SDK_INT >= 34 && device != null) {
                    runCatching { clearMixerAttributes(context, device) }
                }
                ""
            }
            device == null -> "USB exact output on, but no USB DAC is connected"
            else -> {
                runCatching { player.setPreferredAudioDevice(device) }
                val name = runCatching { device.productName?.toString() }
                    .getOrNull()?.takeIf { it.isNotBlank() } ?: "USB DAC"
                if (Build.VERSION.SDK_INT >= 34) {
                    applyBitPerfect(context, device, name, trackSampleRate)
                } else {
                    "USB DAC preferred: $name (bit-perfect mixer needs Android 14+)"
                }
            }
        }
        usbExactMessage = message
        refresh(context)
        return message
    }

    @RequiresApi(34)
    private fun clearMixerAttributes(context: Context, device: AudioDeviceInfo) {
        val audioManager = context.getSystemService(AudioManager::class.java) ?: return
        audioManager.clearPreferredMixerAttributes(mediaAttributes(), device)
    }

    @RequiresApi(34)
    private fun applyBitPerfect(
        context: Context,
        device: AudioDeviceInfo,
        name: String,
        trackSampleRate: Int,
    ): String {
        val audioManager = context.getSystemService(AudioManager::class.java)
            ?: return "USB DAC preferred: $name"
        val supported = runCatching {
            audioManager.getSupportedMixerAttributes(device)
        }.getOrDefault(emptyList())
        val bitPerfect = supported.filter {
            it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT
        }
        if (bitPerfect.isEmpty()) {
            return "USB DAC preferred: $name " +
                "(this phone exposes no bit-perfect USB profile)"
        }
        val chosen = bitPerfect.firstOrNull {
            it.format.sampleRate == trackSampleRate
        } ?: bitPerfect.first()
        val applied = runCatching {
            audioManager.setPreferredMixerAttributes(
                mediaAttributes(),
                device,
                chosen,
            )
        }.getOrDefault(false)
        return if (applied) {
            val rate = chosen.format.sampleRate
            val bits = when (chosen.format.encoding) {
                AudioFormat.ENCODING_PCM_16BIT -> "16-bit"
                AudioFormat.ENCODING_PCM_24BIT_PACKED -> "24-bit"
                AudioFormat.ENCODING_PCM_32BIT -> "32-bit"
                AudioFormat.ENCODING_PCM_FLOAT -> "float"
                else -> "PCM"
            }
            "Bit-perfect USB output requested: $name · $rate Hz · $bits " +
                "(no mixing or software volume; use the DAC volume)"
        } else {
            "USB DAC preferred: $name (bit-perfect request was refused)"
        }
    }

    private fun mediaAttributes(): AudioAttributes =
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
}
