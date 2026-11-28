package info.pulipuli.app.hotspotlauncher

import org.junit.Assert.assertEquals
import org.junit.Test

class QuickSettingsStateTest {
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
