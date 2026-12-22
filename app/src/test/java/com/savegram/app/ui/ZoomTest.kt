package com.savegram.app.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.savegram.app.ui.viewer.Zoom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZoomTest {
    /** 1000 wide and 500 high once it is fitted into the screen. */
    private val zoom = Zoom().apply { view = Size(1000f, 2000f); picture = Size(2000f, 1000f) }

    /** Where a point of the screen lies in the picture, as a distance from its middle. */
    private fun under(point: Offset) = (point - Offset(500f, 1000f) - zoom.offset) / zoom.scale

    @Test fun thePointBetweenTheFingersStaysThere() {
        val fingers = Offset(700f, 1050f)
        val before = under(fingers)
        repeat(10) { zoom.by(fingers, 1.15f, Offset.Zero) }
        assertEquals(4.05f, zoom.scale, 0.01f)
        assertEquals(before.x, under(fingers).x, 0.5f)
    }

    @Test fun thePictureCannotBeLost() {
        zoom.to(2f, Offset.Zero)
        zoom.by(Offset(500f, 1000f), 1f, Offset(9_000f, 9_000f))
        assertEquals("its edge is at the edge of the screen; it is not high enough to move up or down", Offset(500f, 0f), zoom.offset)
        zoom.by(Offset(500f, 1000f), 0.01f, Offset.Zero)
        assertEquals(1f to Offset.Zero, zoom.scale to zoom.offset)
        zoom.by(Offset(500f, 1000f), 100f, Offset.Zero)
        assertEquals(6f, zoom.scale)
    }

    @Test fun sidewaysMeansTheNextPageAtTheEdgeOnly() {
        val left = Offset(-10f, 1f)
        val right = Offset(10f, 1f)
        assertFalse("not enlarged", zoom.takes(left))
        assertTrue("down closes", zoom.takes(Offset(1f, 10f)))
        zoom.to(2f, Offset.Zero)
        assertTrue(zoom.takes(left) && zoom.takes(right))
        zoom.to(2f, Offset(500f, 0f))
        assertTrue(zoom.takes(left))
        assertFalse("the left edge is reached: the page before", zoom.takes(right))
    }
}
