package dev.kosuke.routeline

import dev.kosuke.routeline.map.CameraMath
import dev.kosuke.routeline.ui.AppMode
import dev.kosuke.routeline.ui.WideLayout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs

class WideLayoutTests {
    @Test
    fun phoneAndNarrowWindowsUsePhoneLayout() {
        assertFalse(WideLayout.isWide(widthDp = 430.0, isCompact = true))
        assertFalse(WideLayout.isWide(widthDp = 390.0, isCompact = false))
        assertFalse(WideLayout.isWide(widthDp = 320.0, isCompact = true))
        assertFalse(WideLayout.isWide(widthDp = 506.0, isCompact = true))
        assertFalse(WideLayout.isWide(widthDp = 688.0, isCompact = false))
    }

    @Test
    fun wideRegularWindowsUseWideLayoutAndCompactNeverDoes() {
        assertTrue(WideLayout.isWide(widthDp = 700.0, isCompact = false))
        assertTrue(WideLayout.isWide(widthDp = 744.0, isCompact = false))
        assertTrue(WideLayout.isWide(widthDp = 1_376.0, isCompact = false))
        assertFalse(WideLayout.isWide(widthDp = 1_000.0, isCompact = true))
    }

    @Test
    fun panelWidthAndLeadingInsetLeaveRoomForMap() {
        assertEquals(380.0, WideLayout.panelWidthDp(1_032.0))
        assertEquals(340.0, WideLayout.panelWidthDp(744.0))
        // rail margin 12 + rail 56 + gap 8 + panel 380 + gap 8 = 464
        assertEquals(464.0, WideLayout.leadingInsetDp(1_032.0))
        for (width in listOf(700.0, 744.0, 834.0, 1_032.0, 1_376.0)) {
            assertTrue(
                width - WideLayout.leadingInsetDp(width) >= 250.0,
                "Expected at least 250dp remaining for map at width $width",
            )
        }
    }

    @Test
    fun panelVisibilityMatchesModeAndSheetRules() {
        assertTrue(WideLayout.showsPanel(AppMode.MAP, hasSheet = true))
        assertTrue(WideLayout.showsPanel(AppMode.PLAN, hasSheet = true))
        assertTrue(WideLayout.showsPanel(AppMode.INFO, hasSheet = false))
        assertTrue(WideLayout.showsPanel(AppMode.PLAN, hasSheet = false))
        assertFalse(WideLayout.showsPanel(AppMode.MAP, hasSheet = false))
    }

    @Test
    fun wideCameraMathShiftsWestWithoutMovingLatitude() {
        val center = CameraMath.flyCenter(
            latitude = 43.07,
            longitude = -89.4,
            metersPerPoint = 5.0,
            bottomInset = 0.0,
            leadingInset = 464.0,
        )
        assertEquals(43.07, center.latitude, 1e-9)
        assertTrue(abs((-89.4 - center.longitude) - 0.01425) < 0.0005)

        val padding = CameraMath.fitPadding(bottomInset = 0.0, leadingInset = 464.0, wide = true)
        assertEquals(504.0, padding.left, 1e-6)
        assertEquals(40.0, padding.bottom, 1e-6)
    }
}
