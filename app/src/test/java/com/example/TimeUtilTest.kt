package com.example

import com.example.util.TimeUtil
import org.junit.Assert.assertEquals
import org.junit.Test

class TimeUtilTest {

    @Test
    fun testParseStandardMinutesSeconds() {
        assertEquals(45_000L, TimeUtil.parseTimeStringToMs("0:45"))
        assertEquals(45_000L, TimeUtil.parseTimeStringToMs("45"))
        assertEquals(150_000L, TimeUtil.parseTimeStringToMs("2:30"))
        assertEquals(125_000L, TimeUtil.parseTimeStringToMs("02:05"))
    }

    @Test
    fun testParseHoursMinutesSeconds() {
        // 1h 5m 23s = 3600 + 300 + 23 = 3923 s = 3923000 ms
        assertEquals(3_923_000L, TimeUtil.parseTimeStringToMs("1:05:23"))
        assertEquals(7_200_000L, TimeUtil.parseTimeStringToMs("2:00:00"))
        assertEquals(10_000L, TimeUtil.parseTimeStringToMs("0:00:10"))
    }

    @Test
    fun testParseNegativeTimestamps() {
        assertEquals(-90_000L, TimeUtil.parseTimeStringToMs("-1:30"))
        assertEquals(-45_000L, TimeUtil.parseTimeStringToMs("-0:45"))
        assertEquals(-500L, TimeUtil.parseTimeStringToMs("-500ms"))
    }

    @Test
    fun testParseMilliseconds() {
        assertEquals(500L, TimeUtil.parseTimeStringToMs("500ms"))
        assertEquals(1250L, TimeUtil.parseTimeStringToMs("1250MS"))
        assertEquals(40L, TimeUtil.parseTimeStringToMs("40ms"))
    }

    @Test
    fun testFormatMs() {
        assertEquals("0:45", TimeUtil.formatMs(45_000L))
        assertEquals("2:30", TimeUtil.formatMs(150_000L))
        assertEquals("1:05:23", TimeUtil.formatMs(3_923_000L))
    }

    @Test
    fun testDigitsToMsAndFormat() {
        assertEquals(3923000L, TimeUtil.digitsToMs("10523"))
        assertEquals("1:05:23", TimeUtil.formatDigitsDisplay("10523"))
        assertEquals(45000L, TimeUtil.digitsToMs("45"))
        assertEquals("0:45", TimeUtil.formatDigitsDisplay("45"))
    }
}
