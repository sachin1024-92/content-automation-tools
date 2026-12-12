package io.github.sachin102492.donocam

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FramingTest {

    @Test
    fun displayedSizeSwapsWhenStoredRotated() {
        assertEquals(Framing.Size(2160, 3840), Framing.displayed(3840, 2160, 90))
        assertEquals(Framing.Size(2160, 3840), Framing.displayed(3840, 2160, 270))
        assertEquals(Framing.Size(3840, 2160), Framing.displayed(3840, 2160, 0))
        assertEquals(Framing.Size(3840, 2160), Framing.displayed(3840, 2160, 180))
    }

    @Test
    fun uprightUhdTakeGivesFullHdLandscape() {
        assertEquals(Framing.Size(1920, 1080), Framing.secondCut(Framing.Size(2160, 3840)))
    }

    @Test
    fun sidewaysUhdTakeGivesFullHdPortrait() {
        assertEquals(Framing.Size(1080, 1920), Framing.secondCut(Framing.Size(3840, 2160)))
    }

    @Test
    fun fullHdTakesKeepTheirPixelsAndStayEven() {
        val wide = Framing.secondCut(Framing.Size(1080, 1920))
        assertEquals(Framing.Size(1080, 606), wide)
        assertTrue(wide.isLandscape)

        val tall = Framing.secondCut(Framing.Size(1920, 1080))
        assertEquals(Framing.Size(606, 1080), tall)
        assertFalse(tall.isLandscape)
    }

    @Test
    fun everySideIsEven() {
        for (take in listOf(Framing.Size(720, 1280), Framing.Size(1280, 720), Framing.Size(480, 854), Framing.Size(854, 480))) {
            val cut = Framing.secondCut(take)
            assertEquals(0, cut.width % 2)
            assertEquals(0, cut.height % 2)
            assertEquals(!take.isLandscape, cut.isLandscape)
        }
    }

    @Test
    fun sharedBandIsCentredAndAsTallAsASixteenByNineFrame() {
        val (top, bottom) = Framing.sharedBand(900f, 1600f)
        assertEquals(546.875f, top, 0.001f)
        assertEquals(1053.125f, bottom, 0.001f)
        assertEquals(900f * 9f / 16f, bottom - top, 0.001f)
    }

    @Test
    fun namesAndClock() {
        assertEquals("DonoCam_20261212_101500_portrait.mp4", Framing.fileName("DonoCam_20261212_101500", false))
        assertEquals("DonoCam_20261212_101500_landscape.mp4", Framing.fileName("DonoCam_20261212_101500", true))
        assertEquals("0:07", Framing.clock(7))
        assertEquals("1:15", Framing.clock(75))
    }
}
