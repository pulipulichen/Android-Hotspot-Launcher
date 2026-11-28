package info.pulipuli.app.hotspotlauncher

import android.app.AlarmManager
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku

class HotspotApplication : Application() {
    internal val controller by lazy { HotspotController(this) }
}

internal enum class ControlMode { ACCESSIBILITY, SHIZUKU }
internal enum class HotspotError { ACCESSIBILITY, UNLOCK, SHIZUKU, PERMISSION, START, STOP }

internal data class HotspotUiState(
    val hotspot: ApState = ApState.UNKNOWN,
    val minutes: Int = DEFAULT_MINUTES,
    val deadline: Long = 0,
    val customDuration: Boolean = false,
    val ssid: String? = null,
    val busy: ApState? = null,
    val error: HotspotError? = null,
    val errorCode: Int? = null,
    val exactAlarm: Boolean = true,
    val mode: ControlMode = ControlMode.ACCESSIBILITY,
    val accessConsent: Boolean = false,
    val accessConnected: Boolean = false,
    val setupComplete: Boolean = false
)

internal class HotspotController(context: Context) {
    private val prefs = context.getSharedPreferences("hotspot", Context.MODE_PRIVATE)
    private val bootCount = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
    private val monitor = HotspotStateMonitor(context)
    private val shizuku = ShizukuBackend(context)
    private val alarm = ShutdownAlarm(context)
    private val mutableState = MutableStateFlow(
        HotspotUiState(
            minutes = prefs.getInt("minutes", DEFAULT_MINUTES).coerceIn(0, MAX_MINUTES),
            deadline = prefs.getLong("deadline", 0).takeIf { bootCount >= 0 && prefs.getInt("bootCount", -2) == bootCount } ?: 0,
            customDuration = prefs.getBoolean("customDuration", false),
            exactAlarm = alarm.canScheduleExactly(),
            mode = initialMode(context),
            accessConsent = prefs.getBoolean("accessConsent", false),
            accessConnected = AccessibilityBackend.service != null,
            setupComplete = prefs.getBoolean("setupComplete", false)
        )
    )
    val state = mutableState.asStateFlow()
    val scope = MainScope()
    private var action: Job? = null
    private var inProcessTimer: Job? = null
    private var ssidRead: Job? = null
    private var pendingPermissionTarget: ApState? = null
    private var observedDeadline = 0L
    private var tetheredWifi = false
    private var attemptedDeadline = 0L
    private var requestedTarget = ApState.ON

    init {
        ContextCompat.registerReceiver(context, object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = refresh()
        }, IntentFilter().apply {
            addAction(HotspotStateMonitor.WIFI_AP_STATE_CHANGED)
            addAction(AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED)
        }, ContextCompat.RECEIVER_EXPORTED)
        monitor.start { changed ->
            val wasTethered = tetheredWifi
            tetheredWifi = changed == ApState.ON
            if (wasTethered && !tetheredWifi && state.value.deadline != 0L) saveDeadline(0)
            refresh()
        }
        Shizuku.addBinderReceivedListener { refresh() }
        Shizuku.addBinderDeadListener {
            ssidRead?.cancel()
            mutableState.update { it.copy(ssid = null) }
        }
        Shizuku.addRequestPermissionResultListener { requestCode, result ->
            val target = pendingPermissionTarget
            if (requestCode == PERMISSION_REQUEST && target != null) {
                pendingPermissionTarget = null
                if (result == PackageManager.PERMISSION_GRANTED) requestPower(target == ApState.ON)
                else showError(HotspotError.PERMISSION)
            }
        }
        refresh()
    }

    @Suppress("DEPRECATION")
    private fun initialMode(context: Context): ControlMode {
        val stored = prefs.getString("controlMode", null)
        if (stored != null) return ControlMode.entries.firstOrNull { it.name == stored } ?: ControlMode.ACCESSIBILITY
        val existingInstall = context.packageManager.getPackageInfo(context.packageName, 0).let {
            it.firstInstallTime < it.lastUpdateTime
        }
        val mode = if (existingInstall || prefs.contains("minutes") || prefs.contains("deadline")) {
            ControlMode.SHIZUKU
        } else {
            ControlMode.ACCESSIBILITY
        }
        prefs.edit().putString("controlMode", mode.name).apply()
        return mode
    }

    fun refresh() = updateObservation(monitor.queryState())

    private fun updateObservation(hotspot: ApState) {
        val previous = state.value
        val exact = alarm.canScheduleExactly()
        val connected = AccessibilityBackend.service != null
        if (previous.accessConnected && !connected || hotspot == ApState.STOPPING) observedDeadline = 0L
        mutableState.update {
            it.copy(
                hotspot = hotspot,
                exactAlarm = exact,
                accessConnected = connected,
                ssid = it.ssid.takeIf { hotspot == ApState.ON }
            )
        }
        if (hotspot == ApState.OFF) {
            if (previous.deadline != 0L) saveDeadline(0)
            if (requestedTarget == ApState.OFF && previous.error != null && action?.isActive != true) clearError()
        }
        if (hotspot == ApState.ON && previous.mode == ControlMode.SHIZUKU &&
            (previous.hotspot != ApState.ON || previous.ssid == null)
        ) readSsid()
        if (previous.exactAlarm != exact && state.value.deadline > SystemClock.elapsedRealtime()) {
            alarm.schedule(state.value.deadline)
        }
    }

    fun setMode(mode: ControlMode) {
        if (action?.isActive == true || pendingPermissionTarget != null || state.value.mode == mode) return
        prefs.edit().putString("controlMode", mode.name).apply()
        ssidRead?.cancel()
        mutableState.update { it.copy(mode = mode, error = null, errorCode = null, ssid = null) }
        refresh()
    }

    fun acceptAccessibility() {
        prefs.edit().putBoolean("accessConsent", true).apply()
        mutableState.update { it.copy(accessConsent = true) }
    }

    fun finishSetup() {
        if (!state.value.accessConnected || !state.value.accessConsent) return
        prefs.edit().putBoolean("setupComplete", true).apply()
        mutableState.update { it.copy(setupComplete = true) }
    }

    fun launchOrResume() = runAction {
        refresh()
        val current = state.value
        if (current.mode == ControlMode.ACCESSIBILITY && !current.setupComplete) return@runAction
        if (current.deadline > 0 && current.deadline <= SystemClock.elapsedRealtime()) {
            expireCurrent(current.deadline)
            return@runAction
        }
        requestedTarget = ApState.ON
        when (current.hotspot) {
            ApState.ON -> {
                if (current.deadline == 0L) resetCountdown() else arm(current.deadline)
                clearError()
            }
            ApState.STARTING -> {
                if (waitFor(ApState.ON)) {
                    if (current.deadline == 0L) resetCountdown() else arm(current.deadline)
                    clearError()
                } else showError(HotspotError.START)
            }
            ApState.STOPPING -> {
                if (waitFor(ApState.OFF)) start() else showError(HotspotError.START)
            }
            else -> start()
        }
    }

    fun requestPower(on: Boolean) = runAction {
        refresh()
        if (on) start() else stop()
    }

    fun retry() = requestPower(requestedTarget == ApState.ON)

    fun setMinutes(minutes: Int, custom: Boolean) {
        require(minutes in 0..MAX_MINUTES)
        prefs.edit().putInt("minutes", minutes).putBoolean("customDuration", custom).apply()
        mutableState.update { it.copy(minutes = minutes, customDuration = custom) }
        if (state.value.hotspot == ApState.ON && state.value.busy != ApState.STOPPING) resetCountdown()
    }

    suspend fun expire(deadline: Long) {
        if (deadline == 0L || deadline != state.value.deadline) return
        if (action?.isActive == true) action?.join()
        runAction { expireCurrent(deadline) }
        action?.join()
    }

    private suspend fun expireCurrent(deadline: Long) {
        if (deadline != state.value.deadline || deadline > SystemClock.elapsedRealtime() ||
            attemptedDeadline == deadline
        ) return
        refresh()
        if (state.value.deadline != deadline) return
        attemptedDeadline = deadline
        requestedTarget = ApState.OFF
        if (state.value.mode == ControlMode.ACCESSIBILITY &&
            (observedDeadline != deadline || state.value.hotspot != ApState.ON)
        ) {
            showError(HotspotError.STOP)
            return
        }
        stop(expiringDeadline = deadline)
    }

    private fun runAction(block: suspend () -> Unit) {
        if (action?.isActive == true || pendingPermissionTarget != null) return
        action = scope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                showActionError()
            } catch (_: LinkageError) {
                showActionError()
            } finally {
                mutableState.update { it.copy(busy = null) }
            }
        }
    }

    private suspend fun start() {
        requestedTarget = ApState.ON
        clearError()
        if (state.value.hotspot == ApState.ON) {
            if (state.value.deadline == 0L) resetCountdown()
            return
        }
        mutableState.update { it.copy(busy = ApState.STARTING) }
        if (state.value.mode == ControlMode.ACCESSIBILITY) {
            if (setViaAccessibility(ApState.ON)) {
                if (state.value.deadline == 0L) resetCountdown()
            } else if (state.value.error == null) {
                showError(HotspotError.START)
            }
            return
        }
        if (!authorizeShizuku(ApState.ON)) return
        val result = shizuku.start()
        if (((result == 0 || result == null) && waitFor(ApState.ON)) || state.value.hotspot == ApState.ON) {
            resetCountdown()
        } else {
            refresh()
            if (state.value.hotspot == ApState.ON) resetCountdown()
            else showError(HotspotError.START, result?.takeUnless { it == 0 })
        }
    }

    private suspend fun stop(expiringDeadline: Long? = null) {
        requestedTarget = ApState.OFF
        clearError()
        if (state.value.hotspot == ApState.OFF) {
            saveDeadline(0)
            return
        }
        mutableState.update { it.copy(busy = ApState.STOPPING) }
        val stopped = if (state.value.mode == ControlMode.ACCESSIBILITY) {
            setViaAccessibility(ApState.OFF, expiringDeadline)
        } else {
            if (!authorizeShizuku(ApState.OFF, automatic = expiringDeadline != null)) return
            if (expiringDeadline != null && expiringDeadline != state.value.deadline) return
            shizuku.stop()
            waitFor(ApState.OFF)
        }
        if (stopped) saveDeadline(0) else if (state.value.error == null) showError(HotspotError.STOP)
    }

    private suspend fun setViaAccessibility(target: ApState, expiringDeadline: Long? = null): Boolean {
        val service = AccessibilityBackend.service
        if (!state.value.accessConsent || service == null) {
            showError(HotspotError.ACCESSIBILITY)
            return false
        }
        if (!service.canOperate()) {
            showError(HotspotError.UNLOCK)
            return false
        }
        val result = service.setHotspot(target, monitor::queryState) {
            state.value.accessConsent && state.value.mode == ControlMode.ACCESSIBILITY &&
                (expiringDeadline == null || expiringDeadline == state.value.deadline && expiringDeadline == observedDeadline)
        }
        if (result == target) updateObservation(result) else refresh()
        return state.value.hotspot == target
    }

    private suspend fun authorizeShizuku(target: ApState, automatic: Boolean = false): Boolean {
        repeat(10) {
            if (!Shizuku.pingBinder()) delay(150)
        }
        if (!Shizuku.pingBinder()) {
            showError(if (automatic) HotspotError.STOP else HotspotError.SHIZUKU)
            return false
        }
        if (isAuthorized()) return true
        if (automatic || Shizuku.shouldShowRequestPermissionRationale()) {
            showError(if (automatic) HotspotError.STOP else HotspotError.PERMISSION)
            return false
        }
        pendingPermissionTarget = target
        try {
            Shizuku.requestPermission(PERMISSION_REQUEST)
        } catch (failure: RuntimeException) {
            pendingPermissionTarget = null
            throw failure
        }
        return false
    }

    private suspend fun waitFor(expected: ApState): Boolean {
        repeat(24) {
            refresh()
            if (state.value.hotspot == expected) return true
            delay(250)
        }
        return false
    }

    private fun isAuthorized(): Boolean = runCatching {
        Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    private fun readSsid() {
        if (ssidRead?.isActive == true || !isAuthorized()) return
        ssidRead = scope.launch {
            val ssid = shizuku.ssid()
            if (state.value.hotspot == ApState.ON && state.value.mode == ControlMode.SHIZUKU && isAuthorized()) {
                mutableState.update { it.copy(ssid = ssid) }
            }
        }
    }

    private fun resetCountdown() {
        val deadline = countdownDeadline(state.value.minutes, SystemClock.elapsedRealtime())
        observedDeadline = deadline.takeIf { state.value.accessConnected && monitor.queryState() == ApState.ON } ?: 0L
        saveDeadline(deadline)
    }

    private fun saveDeadline(deadline: Long) {
        val previous = state.value.deadline
        if (previous != deadline) alarm.cancel(previous)
        prefs.edit().putLong("deadline", deadline).putInt("bootCount", bootCount).apply()
        mutableState.update { it.copy(deadline = deadline) }
        if (deadline == 0L) {
            observedDeadline = 0L
            inProcessTimer?.cancel()
        } else {
            arm(deadline)
        }
    }

    private fun arm(deadline: Long) {
        alarm.schedule(deadline)
        inProcessTimer?.cancel()
        inProcessTimer = scope.launch {
            delay((deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0))
            expire(deadline)
        }
    }

    private fun clearError() = mutableState.update { it.copy(error = null, errorCode = null) }

    private fun showActionError() =
        showError(if (requestedTarget == ApState.OFF) HotspotError.STOP else HotspotError.START)

    private fun showError(error: HotspotError, code: Int? = null) =
        mutableState.update { it.copy(error = error, errorCode = code) }

    private companion object {
        const val PERMISSION_REQUEST = 101
    }
}
