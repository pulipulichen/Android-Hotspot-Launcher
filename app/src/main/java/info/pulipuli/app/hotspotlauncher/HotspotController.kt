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

internal data class HotspotUiState(
    val hotspot: ApState = ApState.UNKNOWN,
    val minutes: Int = DEFAULT_MINUTES,
    val deadline: Long = 0,
    val ssid: String? = null,
    val busy: ApState? = null,
    val error: HotspotError? = null,
    val errorCode: Int? = null,
    val exactAlarm: Boolean = true
)

internal enum class HotspotError { SHIZUKU, PERMISSION, START, STOP }

internal class HotspotController(context: Context) {
    private val prefs = context.getSharedPreferences("hotspot", Context.MODE_PRIVATE)
    private val bootCount = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
    private val system = SystemHotspot(context)
    private val alarm = ShutdownAlarm(context)
    private val mutableState = MutableStateFlow(
        HotspotUiState(
            minutes = prefs.getInt("minutes", DEFAULT_MINUTES).coerceIn(0, MAX_MINUTES),
            deadline = prefs.getLong("deadline", 0).takeIf { prefs.getInt("bootCount", -2) == bootCount } ?: 0,
            exactAlarm = alarm.canScheduleExactly()
        )
    )
    val state = mutableState.asStateFlow()
    val scope = MainScope()
    private var action: Job? = null
    private var inProcessTimer: Job? = null
    private var ssidRead: Job? = null
    private var waitingForPermission = false

    init {
        ContextCompat.registerReceiver(context, object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = refresh()
        }, IntentFilter().apply {
            addAction(SystemHotspot.WIFI_AP_STATE_CHANGED)
            addAction(AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED)
        }, ContextCompat.RECEIVER_EXPORTED)
        Shizuku.addBinderReceivedListener { refresh() }
        Shizuku.addBinderDeadListener {
            ssidRead?.cancel()
            mutableState.update { it.copy(ssid = null) }
        }
        Shizuku.addRequestPermissionResultListener { requestCode, result ->
            if (requestCode == PERMISSION_REQUEST && waitingForPermission) {
                waitingForPermission = false
                if (result == PackageManager.PERMISSION_GRANTED) launchOrResume()
                else showError(HotspotError.PERMISSION)
            }
        }
        refresh()
    }

    fun refresh() {
        val hotspot = system.state()
        val previous = state.value
        val exact = alarm.canScheduleExactly()
        mutableState.update {
            it.copy(hotspot = hotspot, exactAlarm = exact, ssid = it.ssid.takeIf { hotspot == ApState.ON })
        }
        if (hotspot == ApState.OFF || hotspot == ApState.STOPPING) {
            if (previous.deadline != 0L) saveDeadline(0)
            if (previous.error == HotspotError.STOP && action?.isActive != true) clearError()
        }
        if (hotspot == ApState.ON && (previous.hotspot != ApState.ON || previous.ssid == null)) readSsid()
        if (previous.exactAlarm != exact && state.value.deadline > SystemClock.elapsedRealtime()) {
            alarm.schedule(state.value.deadline)
        }
    }

    fun launchOrResume() = runAction {
        refresh()
        val deadline = state.value.deadline
        when (state.value.hotspot) {
            ApState.ON -> {
                if (deadline == 0L) resetCountdown()
                else if (deadline <= SystemClock.elapsedRealtime()) stop(automatic = true)
                else arm(deadline)
                if (state.value.hotspot == ApState.ON && deadline == 0L) clearError()
            }
            ApState.STARTING -> {
                if (waitFor(ApState.ON)) {
                    if (deadline == 0L) resetCountdown() else arm(deadline)
                } else showError(HotspotError.START)
            }
            ApState.STOPPING -> {
                if (waitFor(ApState.OFF)) start() else showError(HotspotError.START)
            }
            else -> start()
        }
    }

    fun toggle() = runAction {
        refresh()
        if (state.value.hotspot == ApState.ON) stop(automatic = false) else start()
    }

    fun retry() {
        if (state.value.error == HotspotError.STOP && state.value.hotspot != ApState.OFF) {
            runAction { stop(automatic = false) }
        } else {
            launchOrResume()
        }
    }

    fun setMinutes(minutes: Int) {
        require(minutes in 0..MAX_MINUTES)
        prefs.edit().putInt("minutes", minutes).apply()
        mutableState.update { it.copy(minutes = minutes) }
        if (state.value.hotspot == ApState.ON && state.value.busy != ApState.STOPPING) resetCountdown()
    }

    suspend fun expire() {
        if (action?.isActive == true) action?.join()
        val deadline = state.value.deadline
        if (deadline == 0L || deadline > SystemClock.elapsedRealtime()) return
        refresh()
        if (state.value.hotspot != ApState.OFF && state.value.hotspot != ApState.STOPPING) {
            runAction { stop(automatic = true) }
            action?.join()
        }
    }

    private fun runAction(block: suspend () -> Unit) {
        if (action?.isActive == true || waitingForPermission) return
        action = scope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                showError(if (state.value.busy == ApState.STOPPING) HotspotError.STOP else HotspotError.START)
            } catch (_: LinkageError) {
                showError(if (state.value.busy == ApState.STOPPING) HotspotError.STOP else HotspotError.START)
            } finally {
                mutableState.update { it.copy(busy = null) }
            }
        }
    }

    private suspend fun start() {
        clearError()
        mutableState.update { it.copy(busy = ApState.STARTING) }
        repeat(10) {
            if (!Shizuku.pingBinder()) delay(150)
        }
        if (!Shizuku.pingBinder()) {
            showError(HotspotError.SHIZUKU)
            return
        }
        if (!isAuthorized()) {
            if (Shizuku.shouldShowRequestPermissionRationale()) {
                showError(HotspotError.PERMISSION)
                return
            }
            waitingForPermission = true
            try {
                Shizuku.requestPermission(PERMISSION_REQUEST)
            } catch (failure: RuntimeException) {
                waitingForPermission = false
                throw failure
            }
            return
        }

        val result = system.start()
        if ((result == 0 || result == null) && waitFor(ApState.ON)) {
            resetCountdown()
        } else {
            refresh()
            if (state.value.hotspot == ApState.ON) resetCountdown()
            else showError(HotspotError.START, result?.takeUnless { it == 0 })
        }
    }

    private suspend fun stop(automatic: Boolean) {
        clearError()
        if (state.value.hotspot == ApState.OFF) {
            saveDeadline(0)
            return
        }
        mutableState.update { it.copy(busy = ApState.STOPPING) }
        if (automatic) {
            // A cold alarm process may receive the Shizuku binder shortly after startup.
            repeat(10) {
                if (!Shizuku.pingBinder()) delay(150)
            }
        }
        if (!isAuthorized()) {
            showError(HotspotError.STOP)
            return
        }
        system.stop()
        if (waitFor(ApState.OFF)) saveDeadline(0) else showError(HotspotError.STOP)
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
            val ssid = system.ssid()
            if (state.value.hotspot == ApState.ON && isAuthorized()) {
                mutableState.update { it.copy(ssid = ssid) }
            }
        }
    }

    private fun resetCountdown() =
        saveDeadline(countdownDeadline(state.value.minutes, SystemClock.elapsedRealtime()))

    private fun saveDeadline(deadline: Long) {
        prefs.edit().putLong("deadline", deadline).putInt("bootCount", bootCount).apply()
        mutableState.update { it.copy(deadline = deadline) }
        if (deadline == 0L) {
            inProcessTimer?.cancel()
            alarm.cancel()
        } else {
            arm(deadline)
        }
    }

    private fun arm(deadline: Long) {
        alarm.schedule(deadline)
        inProcessTimer?.cancel()
        inProcessTimer = scope.launch {
            delay((deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0))
            expire()
        }
    }

    private fun clearError() = mutableState.update { it.copy(error = null, errorCode = null) }

    private fun showError(error: HotspotError, code: Int? = null) =
        mutableState.update { it.copy(error = error, errorCode = code) }

    companion object {
        private const val PERMISSION_REQUEST = 101
    }
}
