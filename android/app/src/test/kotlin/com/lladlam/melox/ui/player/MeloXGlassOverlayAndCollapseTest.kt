package com.lladlam.melox.ui.player

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MeloXGlassOverlayAndCollapseTest {
    @Test
    fun anchoredPopupOpensBelowTopRightButtonAndStaysClamped() {
        val anchor = Rect(left = 960f, top = 120f, right = 1040f, bottom = 200f)
        val placement = computeAnchoredPopupPlacement(
            anchor = anchor,
            popupWidthPx = 600,
            popupMaxHeightPx = 800,
            containerWidth = 1080,
            containerHeight = 2400,
            marginPx = 32,
            gapPx = 20,
        )

        assertEquals(440, placement.offsetX)
        assertEquals(220, placement.offsetY)
        assertEquals(0f, placement.originY, 1e-4f)
        assertTrue(placement.originX > 0.8f)
    }

    @Test
    fun anchoredPopupOpensAboveWhenNearBottomEdge() {
        val anchor = Rect(left = 960f, top = 2160f, right = 1040f, bottom = 2240f)
        val placement = computeAnchoredPopupPlacement(
            anchor = anchor,
            popupWidthPx = 600,
            popupMaxHeightPx = 800,
            containerWidth = 1080,
            containerHeight = 2400,
            marginPx = 32,
            gapPx = 20,
        )

        assertEquals(1340, placement.offsetY)
        assertEquals(1f, placement.originY, 1e-4f)
        assertEquals(false, placement.opensBelow)
        assertEquals(800, placement.maxHeightPx)
    }

    @Test
    fun anchoredPopupShrinksMaxHeightToAvoidOverlappingMidScreenAnchor() {
        // Upper-mid anchor: more space below (1132) than above (1022) -> opens below.
        val upperAnchor = Rect(left = 960f, top = 1100f, right = 1040f, bottom = 1190f)
        val upperPlacement = computeAnchoredPopupPlacement(
            anchor = upperAnchor,
            popupWidthPx = 600,
            popupMaxHeightPx = 1290,
            containerWidth = 1080,
            containerHeight = 2400,
            marginPx = 48,
            gapPx = 30,
        )

        assertEquals(true, upperPlacement.opensBelow)
        assertEquals(1132, upperPlacement.maxHeightPx)
        assertEquals(1220, upperPlacement.offsetY)
        assertTrue(upperPlacement.offsetY >= upperAnchor.bottom.toInt() + 30)

        // Lower-mid anchor: more space above (1222) than below (932) -> opens above.
        val lowerAnchor = Rect(left = 960f, top = 1300f, right = 1040f, bottom = 1390f)
        val lowerPlacement = computeAnchoredPopupPlacement(
            anchor = lowerAnchor,
            popupWidthPx = 600,
            popupMaxHeightPx = 1290,
            containerWidth = 1080,
            containerHeight = 2400,
            marginPx = 48,
            gapPx = 30,
        )

        assertEquals(false, lowerPlacement.opensBelow)
        assertEquals(1222, lowerPlacement.maxHeightPx)
        assertEquals(48, lowerPlacement.offsetY)
        assertTrue(lowerPlacement.offsetY + lowerPlacement.maxHeightPx <= lowerAnchor.top.toInt() - 30)
    }

    @Test
    fun collapseBackdropAlphaFadesOnlyWhenCollapsing() {
        assertEquals(1f, collapseBackdropAlpha(0.25f, collapsing = false, tailAlpha = 1f), 1e-4f)
        assertEquals(0f, collapseBackdropAlpha(0.02f, collapsing = true, tailAlpha = 1f), 1e-4f)
        assertEquals(1f, collapseBackdropAlpha(0.80f, collapsing = true, tailAlpha = 1f), 1e-4f)
        val mid = collapseBackdropAlpha(0.33f, collapsing = true, tailAlpha = 1f)
        assertTrue(mid > 0f && mid < 1f)
    }
}
