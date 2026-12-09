package info.pulipuli.app.hotspotlauncher

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Toast
import androidx.core.content.ContextCompat
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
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
    CONFIRMED, PANEL_NOT_OPENED, TILE_NOT_FOUND, STATUS_TIMEOUT, CONFIRMATION_TIMEOUT, CANCELLED, UNAVAILABLE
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
        if (event == null) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            windowChanged.trySend(Unit)
            return
        }
        if (event.packageName?.toString() !in HOTSPOT_DIALOG_PACKAGES) return
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> windowChanged.trySend(Unit)
            AccessibilityEvent.TYPE_VIEW_CLICKED -> {
                if (event.windowId == confirmationWindowId &&
                    (event.source?.isCancelButton() == true ||
                        (event.text + listOf(event.contentDescription)).any { normalizeDialogText(it) in CANCEL_LABELS })
                ) {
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
        allowWifiOff: Boolean,
        onConfirmation: (Boolean) -> Unit,
        stillRequested: () -> Boolean
    ): AccessibilityResult {
        if (!canOperate() || !stillRequested()) return AccessibilityResult.UNAVAILABLE
        if (queryState() == target) return AccessibilityResult.CONFIRMED

        val opened = activeSystemUiRoot()?.quickSettingsPanel() == null
        if (opened && !performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)) {
            return AccessibilityResult.PANEL_NOT_OPENED
        }

        val panelWindows = mutableSetOf<Int>()
        var clicked = false
        var awaitingConfirmation = false
        var confirmDispatched = false
        var prompted = false
        var confirmationStartedAt: Long? = null
        var previous = ApState.UNKNOWN
        val started = SystemClock.elapsedRealtime()
        var stableSince = started
        var deadline = started + STATE_TIMEOUT
        var nextExpansion = started + EXPANSION_DELAY
        var expansionAttempts = 0
        try {
            while (canOperate() && (clicked || stillRequested())) {
                if (confirmationCancelled) return AccessibilityResult.CANCELLED
                val now = SystemClock.elapsedRealtime()
                val root = activeSystemUiRoot()
                val dialog = if (clicked && target == ApState.ON && isSamsung()) {
                    wifiConfirmation()
                } else null
                if (dialog != null) {
                    val confirmationStarted = confirmationStartedAt ?: now.also { confirmationStartedAt = it }
                    val confirmationElapsed = now - confirmationStarted
                    if (confirmationElapsed >= CONFIRMATION_TIMEOUT) return AccessibilityResult.CONFIRMATION_TIMEOUT
                    confirmationWindowId = dialog.windowId
                    if (!awaitingConfirmation) {
                        awaitingConfirmation = true
                        onConfirmation(true)
                    }
                    if (allowWifiOff && !confirmDispatched && stillRequested() && canOperate()) {
                        confirmDispatched = confirmWifiOff(dialog)
                    }
                    if (!prompted && (!allowWifiOff || confirmationElapsed >= CONFIRMATION_PROMPT_DELAY)) {
                        prompted = true
                        showConfirmationPrompt()
                    }
                } else {
                    if (awaitingConfirmation) {
                        awaitingConfirmation = false
                        onConfirmation(false)
                        previous = ApState.UNKNOWN
                        deadline = now + STATE_TIMEOUT
                    }
                    val panel = root?.quickSettingsPanel()
                    panel?.let { panelWindows.add(it.node.windowId) }
                    val tile = panel?.node?.let(::hotspotTile)
                    val observed = queryState()
                    val current = reconcileQuickSettingsState(observed, tile?.hotspotState() ?: ApState.UNKNOWN)
                    if (current != previous) stableSince = now
                    previous = current
                    val stableFor = now - stableSince
                    val verificationTime = if (observed == ApState.UNKNOWN) TILE_VERIFICATION else POLL_INTERVAL
                    if (current == target && stableFor >= verificationTime) return AccessibilityResult.CONFIRMED

                    if (!clicked && tile != null && current in POWER_STATES &&
                        current != target && stableFor >= POLL_INTERVAL && canOperate() && stillRequested()
                    ) {
                        if (tile.refresh() && tile.isEnabled && tile.isClickable && !tile.isUnavailable() &&
                            tile.isSafeHotspotControl() &&
                            reconcileQuickSettingsState(queryState(), tile.hotspotState()) == current
                        ) {
                            if (!tile.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                                return AccessibilityResult.STATUS_TIMEOUT
                            }
                            clicked = true
                            deadline = now + if (target == ApState.ON && isSamsung()) {
                                SAMSUNG_START_TIMEOUT
                            } else {
                                STATE_TIMEOUT
                            }
                            previous = ApState.UNKNOWN
                        }
                    } else if (!clicked && tile == null && panel?.expanded != true &&
                        now >= nextExpansion && expansionAttempts < MAX_EXPANSION_ATTEMPTS &&
                        stillRequested() && canOperate()
                    ) {
                        if (root == null || !expandCompactPanel(root, allowGesture = expansionAttempts > 0)) {
                            performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
                        }
                        expansionAttempts++
                        nextExpansion = now + EXPANSION_DELAY
                    }
                    if (now >= deadline) {
                        return when {
                            clicked || tile != null -> AccessibilityResult.STATUS_TIMEOUT
                            panelWindows.isEmpty() -> AccessibilityResult.PANEL_NOT_OPENED
                            else -> AccessibilityResult.TILE_NOT_FOUND
                        }
                    }
                }
                withTimeoutOrNull(POLL_INTERVAL) { windowChanged.receive() }
            }
            return AccessibilityResult.UNAVAILABLE
        } finally {
            if (awaitingConfirmation) onConfirmation(false)
            val cancelled = confirmationCancelled
            confirmationWindowId = null
            confirmationCancelled = false
            if (opened && (!awaitingConfirmation || cancelled)) {
                withContext(NonCancellable) {
                    if (cancelled) delay(SHADE_ANIMATION)
                    closeOwnedShade(panelWindows)
                }
            }
        }
    }

    private fun showConfirmationPrompt() {
        Toast.makeText(this, ContextCompat.getString(this, R.string.access_confirm_wifi), Toast.LENGTH_LONG).show()
    }

    private fun activeSystemUiRoot(): AccessibilityNodeInfo? =
        rootInActiveWindow?.takeIf { it.packageName?.toString() == SYSTEM_UI }

    private data class ShadePanel(val node: AccessibilityNodeInfo, val expanded: Boolean)

    private fun AccessibilityNodeInfo.quickSettingsPanel(): ShadePanel? {
        val nodes = visibleNodes().toList()
        val expanded = nodes.firstOrNull { it.resourceName() in EXPANDED_PANEL_IDS }
        val compact = nodes.firstOrNull { it.resourceName() in COMPACT_PANEL_IDS }
        if (expanded != null && expanded.visibleNodes().any { it.resourceName() in EXPANDED_TILE_LAYOUT_IDS }) {
            return ShadePanel(expanded, true)
        }
        val candidate = compact ?: expanded ?: nodes.firstOrNull { it.resourceName() in SHADE_CONTAINER_IDS }
        return candidate?.let { ShadePanel(it, false) }
    }

    private fun expandCompactPanel(root: AccessibilityNodeInfo, allowGesture: Boolean): Boolean {
        val compact = root.visibleNodes().firstOrNull { it.resourceName() in COMPACT_PANEL_IDS } ?: return false
        val expand = root.visibleNodes().firstOrNull { it.resourceName() in EXPAND_CONTROL_IDS && it.isEnabled }
        if (expand != null) {
            val action = if (expand.actionList.any { it.id == AccessibilityNodeInfo.ACTION_EXPAND }) {
                AccessibilityNodeInfo.ACTION_EXPAND
            } else {
                AccessibilityNodeInfo.ACTION_CLICK
            }
            if (expand.actionList.any { it.id == action } && expand.performAction(action)) return true
        }
        if (!allowGesture || !isSamsung()) return false

        val rowBounds = Rect().also(compact::getBoundsInScreen)
        val shadeBounds = Rect().also(root::getBoundsInScreen)
        val x = rowBounds.exactCenterX()
        val fromY = rowBounds.exactCenterY()
        val toY = shadeBounds.top + shadeBounds.height() * 0.7f
        if (rowBounds.isEmpty || !shadeBounds.contains(x.toInt(), fromY.toInt()) || toY <= rowBounds.bottom) {
            return false
        }
        val path = Path().apply {
            moveTo(x, fromY)
            lineTo(x, toY)
        }
        val gesture = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 350)).build()
        return dispatchGesture(gesture, null, null)
    }

    private suspend fun closeOwnedShade(panelWindows: Set<Int>) {
        if (!canOperate()) return
        val root = activeSystemUiRoot() ?: return
        if (isSamsung() && wifiConfirmation() != null) return
        val panel = root.quickSettingsPanel() ?: return
        if (panelWindows.isNotEmpty() && panel.node.windowId !in panelWindows) return
        if (Build.VERSION.SDK_INT >= 31 && performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)) {
            delay(SHADE_ANIMATION)
        }
        // On some builds Back first collapses full Quick Settings into the compact shade.
        repeat(2) {
            if (!canOperate()) return
            val active = activeSystemUiRoot()?.quickSettingsPanel() ?: return
            if (active.node.windowId != panel.node.windowId &&
                (active.node.windowId !in panelWindows || active.expanded)
            ) return
            if (!performGlobalAction(GLOBAL_ACTION_BACK)) return
            delay(SHADE_ANIMATION)
        }
    }

    private data class WifiConfirmation(
        val windowId: Int,
        val confirm: AccessibilityNodeInfo? = null,
        val cancel: AccessibilityNodeInfo? = null,
        val foreground: Boolean = false
    )

    private fun wifiConfirmation(): WifiConfirmation? {
        // The separate Samsung dialog can appear above the shade before it receives focus.
        val candidates = windows.filter {
            it.type == AccessibilityWindowInfo.TYPE_SYSTEM || it.type == AccessibilityWindowInfo.TYPE_APPLICATION
        }.sortedByDescending { it.layer }
        val active = rootInActiveWindow
        val foreground = candidates.firstOrNull { it.isActive || it.isFocused || it.id == active?.windowId }
        for (window in candidates) {
            if (foreground != null && window.layer < foreground.layer) break
            val root = window.root ?: continue
            root.wifiConfirmation(foreground = window.id == foreground?.id)?.let { return it }
        }
        if (active == null) return null
        if (foreground != null && active.windowId != foreground.id) return null
        return active.wifiConfirmation(foreground = true)
    }

    private fun AccessibilityNodeInfo.wifiConfirmation(foreground: Boolean): WifiConfirmation? {
        if (packageName?.toString() !in HOTSPOT_DIALOG_PACKAGES) return null
        val nodes = visibleNodes().toList()
        val title = nodes.firstOrNull { it.hasLabel(::isWifiConfirmationTitle) } ?: return null
        var recognized = false
        for (container in generateSequence(title) { it.parent }) {
            val content = container.visibleNodes().toList()
            if (content.any { it.hasDebuggingLabel() }) continue
            if (content.none { it.hasLabel(::isWifiConfirmationMessage) }) continue
            recognized = true
            val confirmLabels = content.filter { it.isEnabled && it.hasLabel(::isWifiConfirmationAction) }
            val confirm = confirmLabels.singleOrNull { it.resourceName() in CONFIRM_BUTTON_IDS }
                ?: confirmLabels.singleOrNull { it.hasClickAction() }
                ?: confirmLabels.singleOrNull()
            val cancelLabels = content.filter { it.isEnabled && it.isCancelButton() }
            val cancel = cancelLabels.singleOrNull { it.viewIdResourceName == "android:id/button2" }
                ?: cancelLabels.singleOrNull { it.hasClickAction() }
                ?: cancelLabels.singleOrNull()
            if (confirm != null && cancel != null && confirm != cancel) {
                return WifiConfirmation(windowId, confirm, cancel, foreground)
            }
        }
        return if (recognized) WifiConfirmation(windowId) else null
    }

    private fun confirmWifiOff(dialog: WifiConfirmation): Boolean {
        if (!dialog.foreground) return false
        val confirm = dialog.confirm ?: return false
        val cancel = dialog.cancel ?: return false
        if (!confirm.refresh() || confirm.windowId != dialog.windowId || !confirm.isVisibleToUser ||
            !confirm.isEnabled || confirm.packageName?.toString() !in HOTSPOT_DIALOG_PACKAGES ||
            !confirm.hasLabel(::isWifiConfirmationAction) || confirm.isCancelButton()
        ) return false
        if (!cancel.refresh() || !cancel.isVisibleToUser || cancel.windowId != dialog.windowId ||
            !cancel.isCancelButton()
        ) return false

        // Some One UI layouts attach the click action to the label's parent.
        val cancelBranch = generateSequence(cancel) { it.parent }.toSet()
        val clickTarget = generateSequence(confirm) { it.parent }.take(3)
            .takeWhile { it !in cancelBranch && !it.isCancelButton() }
            .firstOrNull { it.isVisibleToUser && it.isEnabled && it.hasClickAction() }
        if (clickTarget?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) return true

        // Never use a coordinate tap for confirmation: another system dialog could
        // replace this window between validation and gesture dispatch.
        return false
    }

    private fun AccessibilityNodeInfo.hasLabel(matches: (CharSequence?) -> Boolean): Boolean =
        matches(text) || matches(contentDescription)

    private fun AccessibilityNodeInfo.isCancelButton(): Boolean =
        viewIdResourceName == "android:id/button2" ||
            hasLabel { normalizeDialogText(it) in CANCEL_LABELS }

    private fun AccessibilityNodeInfo.hasClickAction() = isClickable &&
        actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK }

    private fun AccessibilityNodeInfo.hasDebuggingLabel(): Boolean =
        isDebuggingLabel(text) || isDebuggingLabel(contentDescription) ||
            isDebuggingLabel(viewIdResourceName)

    private fun AccessibilityNodeInfo.isSafeHotspotControl(): Boolean =
        visibleNodes().none { it.hasDebuggingLabel() } &&
            visibleNodes().any {
                it.resourceName() in HOTSPOT_IDS || it.text.hasHotspotLabel() || it.contentDescription.hasHotspotLabel()
            }

    private fun hotspotTile(panel: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val matches = panel.visibleNodes().mapNotNull { node ->
            if (node.resourceName() !in HOTSPOT_IDS &&
                !node.text.hasHotspotLabel() && !node.contentDescription.hasHotspotLabel()
            ) return@mapNotNull null

            // OEMs can expose the tile label as a child of the control.
            generateSequence(node) { it.parent }.take(3).takeWhile { it != panel }.firstOrNull {
                it.isVisibleToUser && it.isEnabled && it.hasClickAction() &&
                    (it.isCheckable || it.isLongClickable || it.resourceName() in HOTSPOT_IDS ||
                        it.className?.toString() in TILE_ROLES) &&
                    !it.isUnavailable() && it.isSafeHotspotControl()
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
        val HOTSPOT_DIALOG_PACKAGES = setOf(SYSTEM_UI, "com.android.settings")
        const val POLL_INTERVAL = 175L
        const val TILE_VERIFICATION = 525L
        const val STATE_TIMEOUT = 6_000L
        const val SAMSUNG_START_TIMEOUT = 12_000L
        const val CONFIRMATION_TIMEOUT = 30_000L
        const val CONFIRMATION_PROMPT_DELAY = 900L
        val CANCEL_LABELS = setOf("cancel", "取消", "キャンセル")
        const val EXPANSION_DELAY = 900L
        const val SHADE_ANIMATION = 450L
        const val MAX_EXPANSION_ATTEMPTS = 2
        val POWER_STATES = setOf(ApState.OFF, ApState.ON)
        val CONFIRM_BUTTON_IDS = setOf("button1", "positive_button")
        val EXPANDED_PANEL_IDS = setOf(
            "qs_panel", "quick_settings_panel", "expanded_qs_scroll_view", "sec_qs_panel",
            "qs_paged_tile_layout", "sec_qs_paged_tile_layout"
        )
        val EXPANDED_TILE_LAYOUT_IDS = setOf(
            "qs_paged_tile_layout", "sec_qs_paged_tile_layout", "qs_tile_layout", "expanded_qs_scroll_view"
        )
        val COMPACT_PANEL_IDS = setOf("quick_qs_panel", "sec_quick_qs_panel", "quick_qs_tile_layout")
        val SHADE_CONTAINER_IDS = setOf("qs_container", "qs_container_impl", "quick_settings_root_view", "quick_settings_container")
        val EXPAND_CONTROL_IDS = setOf("expand_indicator", "qs_expand_button")
        val TILE_ROLES = setOf("android.widget.Switch", "android.widget.ToggleButton", "android.widget.Button")
        val HOTSPOT_IDS = setOf("hotspot", "hotspot_tile", "mobile_hotspot", "mobile_hotspot_tile")
        val HOTSPOT_LABELS = setOf(
            "hotspot", "mobile hotspot", "wi-fi hotspot", "wifi hotspot",
            "行動無線基地台", "行動熱點", "行動 Wi-Fi 熱點", "行動數據分享", "wi-fi 無線基地台", "wi-fi 熱點", "無線基地台", "無線熱點",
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

internal fun isSamsung(): Boolean = Build.MANUFACTURER.equals("samsung", ignoreCase = true)

internal fun reconcileQuickSettingsState(system: ApState, tile: ApState): ApState = when {
    system == ApState.STARTING || system == ApState.STOPPING -> ApState.UNKNOWN
    system == ApState.UNKNOWN -> tile
    tile == ApState.UNKNOWN || system == tile -> system
    else -> ApState.UNKNOWN
}

internal fun isDebuggingLabel(text: CharSequence?): Boolean {
    val value = text?.toString().orEmpty().lowercase(Locale.ROOT)
        .filter { it.isLetterOrDigit() }
    return listOf("usbdebug", "wirelessdebug", "adbdebug", "adbenabled", "adbwifi",
        "usb偵錯", "usb除錯", "usb調試", "usb调试", "usbデバッグ",
        "無線偵錯", "無線除錯", "無線調試", "无线调试", "ワイヤレスデバッグ").any { it in value }
}

private val dialogTextSeparators = Regex("[\\s\\p{Z}\\p{Pd}]+")

internal fun normalizeDialogText(text: CharSequence?): String = text?.toString().orEmpty()
    .lowercase(Locale.ROOT).replace(dialogTextSeparators, "").trimEnd('?', '？', '.', '。')

internal fun isWifiConfirmationTitle(text: CharSequence?): Boolean = when (normalizeDialogText(text)) {
    "turnoffwifi", "turnwifioff", "關閉wifi嗎", "是否關閉wifi",
    "关闭wifi吗", "关闭wlan吗", "wifiをオフにしますか" -> true
    else -> false
}

internal fun isWifiConfirmationMessage(text: CharSequence?): Boolean {
    val message = normalizeDialogText(text)
    return listOf("wifi", "wlan").any { it in message } &&
        listOf("mobilehotspot", "行動無線基地台", "行動熱點", "行動wifi熱點", "行動數據分享", "移动热点", "便携式热点", "モバイルホットスポット").any { it in message } &&
        listOf("turnoff", "turnedoff", "關閉", "关闭", "オフ").any { it in message }
}

internal fun isWifiConfirmationAction(text: CharSequence?): Boolean = when (normalizeDialogText(text)) {
    "turnoff", "turnoffwifi", "關閉", "關閉wifi",
    "关闭", "关闭wifi", "关闭wlan", "オフにする" -> true
    else -> false
}
