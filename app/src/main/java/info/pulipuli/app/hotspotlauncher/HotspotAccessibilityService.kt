package info.pulipuli.app.hotspotlauncher

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import androidx.core.content.ContextCompat
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

internal object AccessibilityBackend {
    var service: HotspotAccessibilityService? = null
        private set

    fun connected(service: HotspotAccessibilityService) {
        this.service = service
    }

    fun disconnected(service: HotspotAccessibilityService) {
        if (this.service === service) this.service = null
    }
}

internal enum class AccessibilityResult {
    CONFIRMED, TILE_NOT_FOUND, STATUS_TIMEOUT, CONFIRMATION_TIMEOUT, CANCELLED, UNAVAILABLE
}

class HotspotAccessibilityService : AccessibilityService() {
    private val windowChanged = Channel<Unit>(Channel.CONFLATED)
    private var confirmationWindowId: Int? = null
    private var confirmationCancelled = false
    private val controller get() = (application as HotspotApplication).controller

    override fun onServiceConnected() {
        super.onServiceConnected()
        AccessibilityBackend.connected(this)
        controller.refresh()
    }

    override fun onDestroy() {
        AccessibilityBackend.disconnected(this)
        controller.refresh()
        super.onDestroy()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        AccessibilityBackend.disconnected(this)
        controller.refresh()
        return super.onUnbind(intent)
    }

    override fun onInterrupt() = Unit
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.packageName?.toString() != SYSTEM_UI) return
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> windowChanged.trySend(Unit)
            AccessibilityEvent.TYPE_VIEW_CLICKED -> {
                if (event.windowId == confirmationWindowId && event.source?.isCancelButton() == true) {
                    confirmationCancelled = true
                    windowChanged.trySend(Unit)
                }
            }
        }
    }

    internal fun canOperate(): Boolean =
        AccessibilityBackend.service === this &&
            getSystemService(PowerManager::class.java)?.isInteractive == true &&
            getSystemService(KeyguardManager::class.java)?.let { !it.isKeyguardLocked && !it.isDeviceLocked } == true

    internal suspend fun setHotspot(
        target: ApState,
        queryState: () -> ApState,
        onConfirmation: (Boolean) -> Unit,
        stillRequested: () -> Boolean
    ): AccessibilityResult {
        if (!canOperate() || !stillRequested()) return AccessibilityResult.UNAVAILABLE
        if (queryState() == target) return AccessibilityResult.CONFIRMED

        val wasOpen = quickSettings() != null
        val opened = !wasOpen && performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
        if (!wasOpen && !opened) return AccessibilityResult.TILE_NOT_FOUND

        var panelWindowId: Int? = null
        var sawTile = false
        var clicked = false
        var awaitingConfirmation = false
        var previous = ApState.UNKNOWN
        var stableSince = SystemClock.elapsedRealtime()
        var deadline = stableSince + STATE_TIMEOUT
        try {
            while (canOperate() && (clicked && target == ApState.OFF || stillRequested())) {
                if (confirmationCancelled) return AccessibilityResult.CANCELLED
                val now = SystemClock.elapsedRealtime()
                val root = systemUiRoot()
                val dialog = if (clicked && target == ApState.ON) root?.wifiConfirmation() else null
                if (dialog != null) {
                    if (!awaitingConfirmation) {
                        awaitingConfirmation = true
                        confirmationWindowId = dialog.windowId
                        deadline = now + CONFIRMATION_TIMEOUT
                        onConfirmation(true)
                        Toast.makeText(this, ContextCompat.getString(this, R.string.access_confirm_wifi),
                            Toast.LENGTH_LONG).show()
                    }
                    if (now >= deadline) return AccessibilityResult.CONFIRMATION_TIMEOUT
                } else {
                    if (awaitingConfirmation) {
                        awaitingConfirmation = false
                        onConfirmation(false)
                        previous = ApState.UNKNOWN
                        deadline = now + STATE_TIMEOUT
                    }
                    val panel = root?.quickSettingsPanel()
                    if (panel != null) panelWindowId = panel.windowId
                    val tile = panel?.let(::hotspotTile)
                    sawTile = sawTile || tile != null
                    val observed = queryState()
                    val current = reconcileQuickSettingsState(observed, tile?.hotspotState() ?: ApState.UNKNOWN)
                    if (current != previous) stableSince = now
                    previous = current
                    val stableFor = now - stableSince
                    val verificationTime = if (observed == ApState.UNKNOWN) TILE_VERIFICATION else POLL_INTERVAL
                    if (current == target && stableFor >= verificationTime) return AccessibilityResult.CONFIRMED

                    if (!clicked && tile != null && current != ApState.UNKNOWN &&
                        current != target && stableFor >= POLL_INTERVAL && canOperate() && stillRequested()
                    ) {
                        if (tile.refresh() && tile.isEnabled && tile.isClickable && !tile.isUnavailable() &&
                            reconcileQuickSettingsState(queryState(), tile.hotspotState()) == current
                        ) {
                            if (!tile.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                                return AccessibilityResult.STATUS_TIMEOUT
                            }
                            clicked = true
                            deadline = now + STATE_TIMEOUT
                            previous = ApState.UNKNOWN
                        }
                    }
                    if (now >= deadline) {
                        return if (!sawTile) AccessibilityResult.TILE_NOT_FOUND else AccessibilityResult.STATUS_TIMEOUT
                    }
                }
                withTimeoutOrNull(POLL_INTERVAL) { windowChanged.receive() }
            }
            return AccessibilityResult.UNAVAILABLE
        } finally {
            if (awaitingConfirmation) onConfirmation(false)
            confirmationWindowId = null
            confirmationCancelled = false
            val activePanel = if (opened && !awaitingConfirmation && canOperate()) quickSettings() else null
            if (activePanel != null && (panelWindowId == null || activePanel.windowId == panelWindowId)) {
                performGlobalAction(GLOBAL_ACTION_BACK)
            }
        }
    }

    private fun systemUiRoot(): AccessibilityNodeInfo? =
        rootInActiveWindow?.takeIf { it.packageName?.toString() == SYSTEM_UI }

    private fun quickSettings(): AccessibilityNodeInfo? = systemUiRoot()?.quickSettingsPanel()

    private fun AccessibilityNodeInfo.quickSettingsPanel(): AccessibilityNodeInfo? =
        visibleNodes().firstOrNull { it.resourceName() in QUICK_SETTINGS_IDS }

    private fun AccessibilityNodeInfo.wifiConfirmation(): AccessibilityNodeInfo? {
        val nodes = visibleNodes().toList()
        val title = nodes.firstOrNull {
            (it.resourceName() == "alertTitle" || !it.isClickable) &&
                (isWifiConfirmationTitle(it.text) || isWifiConfirmationTitle(it.contentDescription))
        } ?: return null
        val hasMessage = nodes.any {
            (it.resourceName() == "message" || !it.isClickable) &&
                (isWifiConfirmationMessage(it.text) || isWifiConfirmationMessage(it.contentDescription))
        }
        return title.takeIf { hasMessage }
    }

    private fun AccessibilityNodeInfo.isCancelButton(): Boolean =
        viewIdResourceName == "android:id/button2" ||
            listOf(text, contentDescription).any { normalizeDialogText(it) in CANCEL_LABELS }

    private fun hotspotTile(panel: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val matches = panel.visibleNodes().mapNotNull { node ->
            if (node.resourceName() !in HOTSPOT_IDS &&
                !node.text.hasHotspotLabel() && !node.contentDescription.hasHotspotLabel()
            ) return@mapNotNull null

            // OEMs can expose the tile label as a child of the control.
            generateSequence(node) { it.parent }.take(3).takeWhile { it != panel }.firstOrNull {
                it.isVisibleToUser && it.isEnabled && it.isClickable &&
                    it.actionList.any { action -> action.id == AccessibilityNodeInfo.ACTION_CLICK } &&
                    (it.isCheckable || it.isLongClickable || it.resourceName() in HOTSPOT_IDS) &&
                    !it.isUnavailable()
            }
        }.distinct().take(2).toList()
        return matches.singleOrNull()
    }

    private fun AccessibilityNodeInfo.hotspotState(): ApState {
        val tokens = stateTokens()
        val on = tokens.any { it in ON_LABELS }
        val off = tokens.any { it in OFF_LABELS }
        val checked = checkedState()
        return when {
            tokens.any { it in UNAVAILABLE_LABELS } || on && off -> ApState.UNKNOWN
            checked == ApState.ON && off || checked == ApState.OFF && on -> ApState.UNKNOWN
            checked != ApState.UNKNOWN -> checked
            on -> ApState.ON
            off -> ApState.OFF
            else -> ApState.UNKNOWN
        }
    }

    @Suppress("DEPRECATION")
    private fun AccessibilityNodeInfo.checkedState(): ApState = when {
        !isCheckable -> ApState.UNKNOWN
        Build.VERSION.SDK_INT >= 36 -> when (getChecked()) {
            AccessibilityNodeInfo.CHECKED_STATE_TRUE -> ApState.ON
            AccessibilityNodeInfo.CHECKED_STATE_FALSE -> ApState.OFF
            else -> ApState.UNKNOWN
        }
        isChecked -> ApState.ON
        else -> ApState.OFF
    }

    private fun AccessibilityNodeInfo.isUnavailable() =
        (Build.VERSION.SDK_INT >= 36 && isCheckable && getChecked() == AccessibilityNodeInfo.CHECKED_STATE_PARTIAL) ||
            stateTokens().any { it in UNAVAILABLE_LABELS }

    private fun AccessibilityNodeInfo.stateTokens() = listOf(stateDescription, contentDescription, text)
        .flatMap { it.parts() }

    private fun AccessibilityNodeInfo.visibleNodes(): Sequence<AccessibilityNodeInfo> = sequence {
        val remaining = ArrayDeque<AccessibilityNodeInfo>().apply { add(this@visibleNodes) }
        repeat(600) {
            val node = remaining.removeFirstOrNull() ?: return@sequence
            if (node.isVisibleToUser) yield(node)
            for (index in 0 until node.childCount) node.getChild(index)?.let(remaining::addLast)
        }
    }

    private fun AccessibilityNodeInfo.resourceName(): String? = viewIdResourceName?.substringAfter(":id/")

    private fun CharSequence?.parts() = this?.toString()?.lowercase(Locale.ROOT)
        ?.replace('‑', '-')
        ?.split(',', '，', '、', '\n')?.map { it.trim().trimEnd('.', '。', '…') }.orEmpty()

    private fun CharSequence?.hasHotspotLabel() = parts().any { it in HOTSPOT_LABELS }

    private companion object {
        const val SYSTEM_UI = "com.android.systemui"
        const val POLL_INTERVAL = 175L
        const val TILE_VERIFICATION = 525L
        const val STATE_TIMEOUT = 6_000L
        const val CONFIRMATION_TIMEOUT = 30_000L
        val CANCEL_LABELS = setOf("cancel", "取消", "キャンセル")
        val QUICK_SETTINGS_IDS = setOf(
            "qs_panel", "quick_settings_panel", "quick_qs_panel", "expanded_qs_scroll_view",
            "qs_container", "qs_container_impl", "qs_paged_tile_layout", "qs_tile_layout",
            "quick_settings_root_view", "quick_settings_container", "sec_qs_panel", "sec_quick_qs_panel"
        )
        val HOTSPOT_IDS = setOf("hotspot", "hotspot_tile", "mobile_hotspot", "mobile_hotspot_tile")
        val HOTSPOT_LABELS = setOf(
            "hotspot", "mobile hotspot", "wi-fi hotspot", "wifi hotspot",
            "行動無線基地台", "行動熱點", "wi-fi 無線基地台", "wi-fi 熱點", "無線基地台", "無線熱點",
            "移动热点", "便携式热点", "wlan 热点", "wi-fi 热点", "热点",
            "アクセスポイント", "モバイルホットスポット", "wi-fi アクセス ポイント", "wi-fi テザリング", "テザリング"
        )
        val ON_LABELS = setOf("on", "enabled", "開啟", "已開啟", "開", "啟用", "开启", "已开启", "开", "已启用", "オン")
        val OFF_LABELS = setOf("off", "disabled", "關閉", "已關閉", "關", "停用", "关闭", "已关闭", "关", "已停用", "オフ")
        val UNAVAILABLE_LABELS = setOf(
            "unavailable", "turning on", "turning off", "正在開啟", "正在關閉",
            "正在开启", "正在关闭", "オンにしています", "オフにしています"
        )
    }
}

internal fun reconcileQuickSettingsState(system: ApState, tile: ApState): ApState = when {
    system == ApState.STARTING || system == ApState.STOPPING -> ApState.UNKNOWN
    system == ApState.UNKNOWN -> tile
    tile == ApState.UNKNOWN || system == tile -> system
    else -> ApState.UNKNOWN
}

internal fun normalizeDialogText(text: CharSequence?): String = text?.toString().orEmpty()
    .lowercase(Locale.ROOT).replace(Regex("[\\s\\p{Pd}]+"), "").trimEnd('?', '？', '.', '。')

internal fun isWifiConfirmationTitle(text: CharSequence?): Boolean =
    normalizeDialogText(text) in setOf(
        "turnoffwifi", "turnwifioff", "關閉wifi嗎", "是否關閉wifi", "关闭wifi吗", "关闭wlan吗", "wifiをオフにしますか"
    )

internal fun isWifiConfirmationMessage(text: CharSequence?): Boolean {
    val message = normalizeDialogText(text)
    return listOf("wifi", "wlan").any { it in message } &&
        listOf("mobilehotspot", "行動無線基地台", "行動熱點", "移动热点", "便携式热点", "モバイルホットスポット").any { it in message } &&
        listOf("turnoff", "turnedoff", "關閉", "关闭", "オフ").any { it in message }
}
