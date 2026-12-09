package info.pulipuli.app.hotspotlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickSettingsStateTest {
    @Test
    fun recognizesSamsungWifiConfirmationInEnglishAndTraditionalChinese() {
        assertTrue(isWifiConfirmationTitle("關閉 Wi-Fi 嗎？"))
        assertTrue(isWifiConfirmationMessage("若要使用行動無線基地台，需關閉 Wi-Fi。"))
        assertTrue(isWifiConfirmationMessage("若要使用行動 Wi‑Fi 熱點，需關閉 Wi-Fi。"))
        assertTrue(isWifiConfirmationTitle("Turn off Wi‑Fi?"))
        assertTrue(isWifiConfirmationTitle("Turn off\u00a0Wi‑Fi?"))
        assertTrue(isWifiConfirmationMessage("To use Mobile Hotspot, you need to turn off Wi-Fi."))
    }

    @Test
    fun excludesOtherWifiAndHotspotPrompts() {
        assertFalse(isWifiConfirmationTitle("Turn off Mobile Hotspot?"))
        assertFalse(isWifiConfirmationTitle("關閉藍牙嗎？"))
        assertFalse(isWifiConfirmationMessage("This also turns off Wi-Fi calling."))
        assertFalse(isWifiConfirmationMessage("Wi-Fi is available while you use Mobile Hotspot."))
    }

    @Test
    fun confirmsOnlyWifiOffActionLabels() {
        assertTrue(isWifiConfirmationAction("Turn off"))
        assertTrue(isWifiConfirmationAction("關閉 Wi-Fi"))
        assertTrue(isWifiConfirmationAction("關閉"))
        assertFalse(isWifiConfirmationAction("Cancel"))
        assertFalse(isWifiConfirmationAction("Turn off Mobile Hotspot"))
    }

    @Test
    fun identifiesDebuggingControlsWithoutConfusingHotspotLabels() {
        listOf("USB debugging", "Allow USB debugging?", "Wireless debugging", "adb_enabled",
            "USB 偵錯", "USB 除錯", "USB 調試", "USB 调试", "無線偵錯", "USB デバッグ").forEach {
            assertTrue(it, isDebuggingLabel(it))
        }
        listOf("Mobile Hotspot", "行動無線基地台", "Turn off Wi-Fi?", "USB tethering").forEach {
            assertFalse(it, isDebuggingLabel(it))
        }
    }

    @Test
    fun stateIsUnknownWhenSystemAndTileDisagreeOrTheRadioIsTransitioning() {
        assertEquals(ApState.UNKNOWN, reconcileQuickSettingsState(ApState.ON, ApState.OFF))
        assertEquals(ApState.UNKNOWN, reconcileQuickSettingsState(ApState.OFF, ApState.ON))
        assertEquals(ApState.UNKNOWN, reconcileQuickSettingsState(ApState.STARTING, ApState.OFF))
        assertEquals(ApState.UNKNOWN, reconcileQuickSettingsState(ApState.STOPPING, ApState.ON))
    }

    @Test
    fun knownStateCanComeFromEitherSignal() {
        assertEquals(ApState.ON, reconcileQuickSettingsState(ApState.UNKNOWN, ApState.ON))
        assertEquals(ApState.OFF, reconcileQuickSettingsState(ApState.OFF, ApState.UNKNOWN))
        assertEquals(ApState.ON, reconcileQuickSettingsState(ApState.ON, ApState.ON))
        assertEquals(ApState.UNKNOWN, reconcileQuickSettingsState(ApState.UNKNOWN, ApState.UNKNOWN))
    }
}
