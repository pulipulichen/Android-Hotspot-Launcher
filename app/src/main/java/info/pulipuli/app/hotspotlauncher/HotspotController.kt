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
internal enum class ShizukuStatus { OFFLINE, NEEDS_PERMISSION, READY }
internal enum class HotspotError {
    ACCESSIBILITY, UNLOCK, SHIZUKU, PERMISSION, PANEL_NOT_OPENED, TILE_NOT_FOUND, CONFIRMATION_TIMEOUT, CANCELLED, START, STOP
}

internal data class HotspotUiState(
    val hotspot: ApState = ApState.UNKNOWN,
    val minutes: Int = DEFAULT_MINUTES,
    val deadline: Long = 0,
    val customDuration: Boolean = false,
    val ssid: String? = null,
    val busy: ApState? = null,
    val awaitingWifiConfirmation: Boolean = false,
    val shizukuStatus: ShizukuStatus = ShizukuStatus.OFFLINE,
    val permissionPending: Boolean = false,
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
            mode = ControlMode.entries.firstOrNull { it.name == prefs.getString("controlMode", null) }
                ?: ControlMode.ACCESSIBILITY,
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
    private var attemptedDeadline = 0L
    private var requestedTarget = ApState.ON

    init {
        ContextCompat.registerReceiver(context, object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = refresh()
        }, IntentFilter().apply {
            addAction(HotspotStateMonitor.WIFI_AP_STATE_CHANGED)
            addAction(AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED)
        }, ContextCompat.RECEIVER_EXPORTED)
        monitor.start { refresh() }
        Shizuku.addBinderReceivedListener { refresh() }
        Shizuku.addBinderDeadListener {
            ssidRead?.cancel()
            pendingPermissionTarget = null
            mutableState.update { it.copy(shizukuStatus = ShizukuStatus.OFFLINE, permissionPending = false, ssid = null) }
        }
        Shizuku.addRequestPermissionResultListener { requestCode, result ->
            if (requestCode == PERMISSION_REQUEST && state.value.permissionPending) {
                val target = pendingPermissionTarget
                pendingPermissionTarget = null
                mutableState.update { it.copy(permissionPending = false) }
                refresh()
                if (result != PackageManager.PERMISSION_GRANTED) showError(HotspotError.PERMISSION)
                else if (target != null) requestPower(target == ApState.ON)
            }
        }
        refresh()
    }

    fun refresh() = updateObservation(monitor.queryState())

    private fun updateObservation(hotspot: ApState) {
        val previous = state.value
        val exact = alarm.canScheduleExactly()
        val connected = AccessibilityBackend.service != null
        val shizukuStatus = readShizukuStatus()
        val clearError = previous.error != null && when (previous.error) {
            HotspotError.SHIZUKU, HotspotError.PERMISSION -> shizukuStatus == ShizukuStatus.READY
            HotspotError.ACCESSIBILITY -> connected
            HotspotError.CANCELLED -> false
            else -> hotspot == requestedTarget && !previous.awaitingWifiConfirmation
        }
        if (previous.accessConnected && !connected || hotspot == ApState.STOPPING) observedDeadline = 0L
        mutableState.update {
            it.copy(
                hotspot = hotspot,
                exactAlarm = exact,
                accessConnected = connected,
                shizukuStatus = shizukuStatus,
                error = it.error.takeUnless { clearError },
                errorCode = it.errorCode.takeUnless { clearError },
                ssid = it.ssid.takeIf { hotspot == ApState.ON && shizukuStatus == ShizukuStatus.READY }
            )
        }
        if (hotspot == ApState.OFF) {
            if (previous.deadline != 0L) saveDeadline(0)
        }
        if (hotspot == ApState.ON && previous.mode == ControlMode.SHIZUKU &&
            (previous.hotspot != ApState.ON || previous.ssid == null)
        ) readSsid()
        if (previous.exactAlarm != exact && state.value.deadline > SystemClock.elapsedRealtime()) {
            alarm.schedule(state.value.deadline)
        }
    }

    fun setMode(mode: ControlMode) {
        if (action?.isActive == true || state.value.permissionPending || state.value.mode == mode) return
        prefs.edit().putString("controlMode", mode.name).apply()
        ssidRead?.cancel()
        ssidRead = null
        mutableState.update {
            it.copy(
                mode = mode,
                accessConnected = AccessibilityBackend.service != null,
                shizukuStatus = readShizukuStatus(),
                error = null,
                errorCode = null,
                ssid = null
            )
        }
        if (mode == ControlMode.SHIZUKU && state.value.hotspot == ApState.ON) readSsid()
    }

    fun acceptAccessibility() {
        prefs.edit().putBoolean("accessConsent", true).apply()
        mutableState.update { it.copy(accessConsent = true) }
    }

    fun finishSetup() {
        if (!state.value.accessConnected || !state.value.accessConsent) return
        prefs.edit().putBoolean("setupComplete", true).apply()
        mutableState.update { it.copy(setupComplete = true) }
        launchOrResume()
    }

    fun launchOrResume() = runAction {
        refresh()
        val initial = state.value
        if (initial.mode == ControlMode.ACCESSIBILITY) {
            if (!initial.setupComplete || !initial.accessConsent) return@runAction
            // Android can reconnect the enabled service after a cold launch.
            var attempts = 0
            while (AccessibilityBackend.service == null && state.value.mode == ControlMode.ACCESSIBILITY &&
                attempts++ < 20
            ) {
                delay(150)
            }
            refresh()
        }
        val current = state.value
        requestedTarget = ApState.ON
        when (current.hotspot) {
            ApState.ON -> {
                if (current.deadline <= SystemClock.elapsedRealtime()) resetCountdown() else arm(current.deadline)
                clearError()
            }
            ApState.STARTING -> {
                if (waitFor(ApState.ON)) {
                    if (current.deadline <= SystemClock.elapsedRealtime()) resetCountdown() else arm(current.deadline)
                    clearError()
                } else showError(HotspotError.START)
            }
            ApState.STOPPING -> {
                if (waitFor(ApState.OFF)) start(allowShizukuPrompt = false) else showError(HotspotError.START)
            }
            else -> start(allowShizukuPrompt = false)
        }
    }

    fun requestPower(on: Boolean) = runAction {
        refresh()
        if (on) start() else stop()
    }

    fun requestShizukuPermission() = runAction {
        if (state.value.mode != ControlMode.SHIZUKU) return@runAction
        clearError()
        authorizeShizuku(target = null)
    }

    fun retryTargetIsOn(): Boolean = requestedTarget == ApState.ON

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
        if (action?.isActive == true || state.value.permissionPending) return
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

    private suspend fun start(allowShizukuPrompt: Boolean = true) {
        requestedTarget = ApState.ON
        clearError()
        if (state.value.hotspot == ApState.ON) {
            if (state.value.deadline == 0L) resetCountdown()
            return
        }
        mutableState.update { it.copy(busy = ApState.STARTING) }
        if (state.value.mode == ControlMode.ACCESSIBILITY) {
            if (setViaAccessibility(ApState.ON, allowWifiOff = true)) {
                if (state.value.deadline == 0L) resetCountdown()
            } else if (state.value.error == null) {
                showError(HotspotError.START)
            }
            return
        }
        if (!authorizeShizuku(ApState.ON, allowPrompt = allowShizukuPrompt)) return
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

    private suspend fun setViaAccessibility(
        target: ApState,
        expiringDeadline: Long? = null,
        allowWifiOff: Boolean = false
    ): Boolean {
        val service = AccessibilityBackend.service
        if (!state.value.accessConsent || service == null) {
            showError(HotspotError.ACCESSIBILITY)
            return false
        }
        if (!service.canOperate()) {
            showError(HotspotError.UNLOCK)
            return false
        }
        val result = service.setHotspot(target, monitor::queryState, allowWifiOff, onConfirmation = { awaiting ->
            mutableState.update { it.copy(awaitingWifiConfirmation = awaiting) }
        }) {
            state.value.accessConsent && state.value.mode == ControlMode.ACCESSIBILITY &&
                (expiringDeadline == null || expiringDeadline == state.value.deadline && expiringDeadline == observedDeadline)
        }
        if (result == AccessibilityResult.CONFIRMED) {
            updateObservation(target)
            return true
        }
        when (result) {
            AccessibilityResult.PANEL_NOT_OPENED, AccessibilityResult.TILE_NOT_FOUND -> {
                refresh()
                if (state.value.hotspot == target) return true
                showError(if (result == AccessibilityResult.PANEL_NOT_OPENED) {
                    HotspotError.PANEL_NOT_OPENED
                } else {
                    HotspotError.TILE_NOT_FOUND
                })
            }
            AccessibilityResult.CANCELLED -> {
                refresh()
                showError(HotspotError.CANCELLED)
            }
            AccessibilityResult.CONFIRMATION_TIMEOUT -> showError(HotspotError.CONFIRMATION_TIMEOUT)
            AccessibilityResult.STATUS_TIMEOUT -> {
                val observed = monitor.queryState()
                // A target state the service could not verify may disagree with the tile.
                updateObservation(if (observed == target) ApState.UNKNOWN else observed)
                showActionError()
            }
            AccessibilityResult.UNAVAILABLE -> {
                refresh()
                if (state.value.hotspot == target) return true
                if (AccessibilityBackend.service == null) showError(HotspotError.ACCESSIBILITY)
                else if (!service.canOperate()) showError(HotspotError.UNLOCK)
            }
            AccessibilityResult.CONFIRMED -> Unit
        }
        return false
    }

    private suspend fun authorizeShizuku(target: ApState?, automatic: Boolean = false, allowPrompt: Boolean = true): Boolean {
        repeat(10) {
            if (!Shizuku.pingBinder()) delay(150)
        }
        if (!Shizuku.pingBinder()) {
            showError(if (automatic) HotspotError.STOP else HotspotError.SHIZUKU)
            return false
        }
        if (isAuthorized()) return true
        if (!allowPrompt || automatic || target != null && Shizuku.shouldShowRequestPermissionRationale()) {
            showError(if (automatic) HotspotError.STOP else HotspotError.PERMISSION)
            return false
        }
        pendingPermissionTarget = target
        mutableState.update { it.copy(permissionPending = true) }
        try {
            Shizuku.requestPermission(PERMISSION_REQUEST)
        } catch (failure: RuntimeException) {
            pendingPermissionTarget = null
            mutableState.update { it.copy(permissionPending = false) }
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

    private fun readShizukuStatus(): ShizukuStatus = when {
        !Shizuku.pingBinder() -> ShizukuStatus.OFFLINE
        isAuthorized() -> ShizukuStatus.READY
        else -> ShizukuStatus.NEEDS_PERMISSION
    }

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
