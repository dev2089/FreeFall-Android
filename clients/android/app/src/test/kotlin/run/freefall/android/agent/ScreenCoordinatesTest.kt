package run.freefall.android.agent

import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenCoordinatesTest {
    @Test
    fun mapsDownscaledFrameCoordinatesToFullDisplay() {
        assertEquals(1079f to 2399f, ScreenCoordinates.toDisplay(480f, 960f, 480, 960, 1080, 2400))
    }

    @Test
    fun clampsCoordinatesToDisplayEdges() {
        assertEquals(1079f to 0f, ScreenCoordinates.toDisplay(900f, -10f, 480, 960, 1080, 2400))
    }

    @Test
    fun mapsAccessibilityBoundsToDownscaledImageSpace() {
        assertEquals(listOf(40, 60, 200, 240), ScreenCoordinates.boundsInImage(intArrayOf(90, 150, 450, 600), 480, 960, 1080, 2400))
    }
}
