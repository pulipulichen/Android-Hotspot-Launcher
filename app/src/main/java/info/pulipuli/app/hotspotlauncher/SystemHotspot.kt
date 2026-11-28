package info.pulipuli.app.hotspotlauncher

import android.content.Context
import android.content.ContextWrapper
import android.net.wifi.SoftApConfiguration
import android.net.wifi.WifiManager
import android.os.IBinder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.lsposed.hiddenapibypass.HiddenApiBypass
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper
import java.lang.reflect.Proxy
import java.util.concurrent.Executor
import java.util.function.Supplier
import kotlin.coroutines.resume

internal enum class ApState { UNKNOWN, OFF, STARTING, ON, STOPPING }

internal class SystemHotspot(private val context: Context) {
    private val wifi = context.getSystemService(WifiManager::class.java)
    private val managerClass by lazy { Class.forName("android.net.TetheringManager") }
    private var manager: Any? = null
    private var managerUid: Int? = null

    fun state(): ApState = runCatching {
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
            if (HiddenApiBypass.invoke(WifiManager::class.java, wifi, "isWifiApEnabled") == true) {
                ApState.ON
            } else {
                ApState.OFF
            }
        }.getOrDefault(ApState.UNKNOWN)
    }

    suspend fun ssid(): String? = withContext(Dispatchers.IO) {
        runCatching {
            val wifiStub = Class.forName("android.net.wifi.IWifiManager\$Stub")
            val wifiInterface = Class.forName("android.net.wifi.IWifiManager")
            val original = checkNotNull(SystemServiceHelper.getSystemService(Context.WIFI_SERVICE))
            val service = HiddenApiBypass.invoke(wifiStub, null, "asInterface", ShizukuBinderWrapper(original))
            val config = HiddenApiBypass.invoke(wifiInterface, service, "getSoftApConfiguration")
                as? SoftApConfiguration
            @Suppress("DEPRECATION")
            config?.ssid?.takeUnless { it.isBlank() || it == "<unknown ssid>" }
        }.getOrNull()
    }

    suspend fun start(): Int? = withContext(Dispatchers.IO) {
        withTimeoutOrNull(6_000) {
            suspendCancellableCoroutine { continuation ->
                val callbackType = Class.forName("android.net.TetheringManager\$StartTetheringCallback")
                val callback = Proxy.newProxyInstance(callbackType.classLoader, arrayOf(callbackType)) { proxy, method, args ->
                    when (method.name) {
                        "onTetheringStarted" -> if (continuation.isActive) continuation.resume(0)
                        "onTetheringFailed" -> if (continuation.isActive) continuation.resume((args?.getOrNull(0) as? Int) ?: -1)
                        "hashCode" -> return@newProxyInstance System.identityHashCode(proxy)
                        "equals" -> return@newProxyInstance proxy === args?.getOrNull(0)
                        "toString" -> return@newProxyInstance "Hotspot start callback"
                    }
                    null
                }
                HiddenApiBypass.invoke(
                    managerClass, tetheringManager(), "startTethering",
                    WIFI_TETHERING, Executor { it.run() }, callback
                )
            }
        }
    }

    suspend fun stop() = withContext(Dispatchers.IO) {
        // Stop by Wi-Fi type so sessions started from Android Quick Settings are also covered.
        HiddenApiBypass.invoke(managerClass, tetheringManager(), "stopTethering", WIFI_TETHERING)
    }

    private fun tetheringManager(): Any {
        val uid = Shizuku.getUid()
        manager?.takeIf { managerUid == uid }?.let { return it }
        val binder = checkNotNull(SystemServiceHelper.getSystemService("tethering"))
        val wrapped = ShizukuBinderWrapper(binder)
        val callingContext = object : ContextWrapper(context) {
            override fun getOpPackageName(): String = if (uid == 0) "root" else "com.android.shell"
            override fun getAttributionTag(): String? = null
        }
        return HiddenApiBypass.newInstance(managerClass, callingContext, Supplier<IBinder> { wrapped })
            .also {
                manager = it
                managerUid = uid
            }
    }

    companion object {
        const val WIFI_AP_STATE_CHANGED = "android.net.wifi.WIFI_AP_STATE_CHANGED"
        private const val WIFI_TETHERING = 0
    }
}
