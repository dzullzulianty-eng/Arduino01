package id.noval.robotlab

import org.junit.Assert.assertEquals
import org.junit.Test

class NovalPwmModelTest {
    @Test
    fun dutyFractionClampsAndMapsTheFullEightBitRange() {
        assertEquals(0f, NovalPwmModel.dutyFraction(-1), 0f)
        assertEquals(0f, NovalPwmModel.dutyFraction(0), 0f)
        assertEquals(128f / 255f, NovalPwmModel.dutyFraction(128), 1e-6f)
        assertEquals(1f, NovalPwmModel.dutyFraction(255), 0f)
        assertEquals(1f, NovalPwmModel.dutyFraction(300), 0f)
    }

    @Test
    fun dutyPercentRoundsToWholePercent() {
        assertEquals(0, NovalPwmModel.dutyPercent(0))
        assertEquals(50, NovalPwmModel.dutyPercent(127))
        assertEquals(50, NovalPwmModel.dutyPercent(128))
        assertEquals(100, NovalPwmModel.dutyPercent(255))
        assertEquals(0, NovalPwmModel.dutyPercent(-10))
        assertEquals(100, NovalPwmModel.dutyPercent(500))
    }

    @Test
    fun mixedColorUsesOffColorAtZeroDuty() {
        val off = 0xffa4302f.toInt()
        val on = 0xffffdf52.toInt()
        assertEquals(off, NovalPwmModel.mixRgb(off, on, 0))
    }

    @Test
    fun mixedColorUsesFullColorAtMaximumDuty() {
        val off = 0xffa4302f.toInt()
        val on = 0xffffdf52.toInt()
        assertEquals(on, NovalPwmModel.mixRgb(off, on, 255))
    }

    @Test
    fun mixedColorProducesIntermediateChannelsAtHalfDuty() {
        val off = 0xff000000.toInt()
        val on = 0xffffffff.toInt()
        assertEquals(0xff808080.toInt(), NovalPwmModel.mixRgb(off, on, 128))
    }
}
