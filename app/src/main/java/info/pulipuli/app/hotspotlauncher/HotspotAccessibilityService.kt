package info.pulipuli.app.hotspotlauncher

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.delay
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

class HotspotAccessibilityService : AccessibilityService() {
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
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    internal fun canOperate(): Boolean =
        AccessibilityBackend.service === this &&
            getSystemService(PowerManager::class.java)?.isInteractive == true &&
            getSystemService(KeyguardManager::class.java)?.let { !it.isKeyguardLocked && !it.isDeviceLocked } == true

    internal suspend fun setHotspot(
        target: ApState,
        queryState: () -> ApState,
        stillRequested: () -> Boolean
    ): ApState {
        if (!canOperate() || !stillRequested()) return ApState.UNKNOWN
        val before = queryState()
        if (before == target) return target

        val wasOpen = quickSettings() != null
        val opened = !wasOpen && performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
        if (!wasOpen && !opened) return ApState.UNKNOWN

        var panelWindowId: Int? = null
        var clicked = false
        var previous = ApState.UNKNOWN
        var confirmedSamples = 0
        try {
            repeat(32) {
                if (!canOperate() || !clicked && !stillRequested()) return ApState.UNKNOWN
                val panel = quickSettings()
                if (panel != null) {
                    panelWindowId = panel.windowId
                    val tile = hotspotTile(panel)
                    val observed = queryState()
                    val tileState = tile?.hotspotState() ?: ApState.UNKNOWN
                    val current = reconcileQuickSettingsState(observed, tileState)

                    confirmedSamples = if (current == previous) confirmedSamples + 1 else 1
                    previous = current
                    val verificationSamples = if (observed == ApState.UNKNOWN) 4 else 2
                    if (current == target && confirmedSamples >= verificationSamples) return target

                    if (!clicked && tile != null && current != ApState.UNKNOWN &&
                        current != target && confirmedSamples >= 2 && canOperate() && stillRequested()
                    ) {
                        if (!tile.refresh() || !tile.isEnabled || !tile.isClickable || tile.isUnavailable()) {
                            return ApState.UNKNOWN
                        }
                        val latestState = reconcileQuickSettingsState(queryState(), tile.hotspotState())
                        if (latestState == current && stillRequested()) {
                            clicked = tile.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                            if (!clicked) return ApState.UNKNOWN
                        }
                    }
                } else if (panelWindowId != null) {
                    // A dialog or another window replaced Quick Settings. Leave it for the user.
                    return ApState.UNKNOWN
                }
                delay(175)
            }
            return ApState.UNKNOWN
        } finally {
            val activePanel = if (opened && canOperate()) quickSettings() else null
            if (activePanel != null && (panelWindowId == null || activePanel.windowId == panelWindowId)) {
                performGlobalAction(GLOBAL_ACTION_BACK)
            }
        }
    }

    private fun quickSettings(): AccessibilityNodeInfo? {
        val root = rootInActiveWindow?.takeIf { it.packageName?.toString() == SYSTEM_UI } ?: return null
        return root.visibleNodes().firstOrNull { it.resourceName() in QUICK_SETTINGS_IDS }
    }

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
