package info.pulipuli.app.hotspotlauncher

import android.content.Context
import android.net.TetheringInterface
import android.net.TetheringManager
import android.net.wifi.WifiManager
import android.os.Build
import androidx.annotation.RequiresApi
import org.lsposed.hiddenapibypass.HiddenApiBypass

internal enum class ApState { UNKNOWN, OFF, STARTING, ON, STOPPING }

internal class HotspotStateMonitor(private val context: Context) {
    private val wifi = context.getSystemService(WifiManager::class.java)
    private var tetheringState = ApState.UNKNOWN

    fun start(onStateChanged: (ApState) -> Unit) {
        if (Build.VERSION.SDK_INT >= 36) {
            Api36.observe(context) {
                tetheringState = it
                onStateChanged(it)
            }
        }
    }

    // The radio state also covers transitions and an AP with no upstream network.
    fun queryState(): ApState = wifiState().takeUnless { it == ApState.UNKNOWN } ?: tetheringState

    private fun wifiState(): ApState = runCatching {
        when (HiddenApiBypass.invoke(WifiManager::class.java, wifi, "getWifiApState")) {
            10 -> ApState.STOPPING
            11, 14 -> ApState.OFF
            12 -> ApState.STARTING
            13 -> ApState.ON
            else -> ApState.UNKNOWN
        }
    }.getOrElse {
        runCatching {
            // Some OEM or older framework builds keep the earlier method name.
            when (HiddenApiBypass.invoke(WifiManager::class.java, wifi, "isWifiApEnabled")) {
                true -> ApState.ON
                false -> ApState.OFF
                else -> ApState.UNKNOWN
            }
        }.getOrDefault(ApState.UNKNOWN)
    }

    @RequiresApi(36)
    private object Api36 {
        fun observe(context: Context, changed: (ApState) -> Unit) {
            val tethering = context.getSystemService(TetheringManager::class.java) ?: return
            try {
                tethering.registerTetheringEventCallback(context.mainExecutor,
                    object : TetheringManager.TetheringEventCallback {
                        override fun onTetheredInterfacesChanged(interfaces: Set<TetheringInterface>) {
                            changed(if (interfaces.any { it.type == TetheringManager.TETHERING_WIFI }) {
                                ApState.ON
                            } else {
                                ApState.OFF
                            })
                        }
                    }
                )
            } catch (_: RuntimeException) {
                // Continue with the Wi-Fi radio and tile observations when the callback is unavailable.
            }
        }
    }

    companion object {
        const val WIFI_AP_STATE_CHANGED = "android.net.wifi.WIFI_AP_STATE_CHANGED"
    }
}
