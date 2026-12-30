package com.skigatehud.core.glasses

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SeeThroughSpecTest {
    @Test fun sizesMatchThePublishedSpec() {
        assertEquals(0.309, SeeThroughSpec.angularSizeDeg(0.027, 5.0), 0.001)
        assertEquals(20.4, SeeThroughSpec.angularSizeDeg(1.8, 5.0), 0.1)
        assertEquals(47.9, SeeThroughSpec.pixelsPerDegree(1920, 1080), 0.1)
    }

    @Test fun visibilityCyclesAndPixelCheck() {
        var v = SeeThroughSpec.Visible.BOTH
        repeat(4) { v = v.next() }
        assertEquals(SeeThroughSpec.Visible.BOTH, v)
        assertTrue(SeeThroughSpec.PixelCheck(100, 98, 0).passed)
        assertFalse(SeeThroughSpec.PixelCheck(100, 98, 1).passed)
        assertFalse(SeeThroughSpec.PixelCheck(0, 0, 0).passed)
    }
}
