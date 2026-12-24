package com.adveil.app.data

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class DurationFormatterTest {

    @Test
    fun format_negativeValuesClampToZeroSeconds() {
        assertEquals("0s", DurationFormatter.format(Long.MIN_VALUE))
        assertEquals("0s", DurationFormatter.format(-3600L))
        assertEquals("0s", DurationFormatter.format(-60L))
        assertEquals("0s", DurationFormatter.format(-1L))
    }

    @Test
    fun format_secondsRange() {
        assertEquals("0s", DurationFormatter.format(0L))
        assertEquals("1s", DurationFormatter.format(1L))
        assertEquals("9s", DurationFormatter.format(9L))
        assertEquals("45s", DurationFormatter.format(45L))
        assertEquals("59s", DurationFormatter.format(59L))
    }

    @Test
    fun format_minutesRange() {
        assertEquals("1m 00s", DurationFormatter.format(60L))
        assertEquals("1m 01s", DurationFormatter.format(61L))
        assertEquals("1m 05s", DurationFormatter.format(65L))
        assertEquals("2m 15s", DurationFormatter.format(135L))
        assertEquals("59m 59s", DurationFormatter.format(3599L))
    }

    @Test
    fun format_hoursRange() {
        assertEquals("1h 00m", DurationFormatter.format(3600L))
        assertEquals("1h 00m", DurationFormatter.format(3659L))
        assertEquals("1h 01m", DurationFormatter.format(3660L))
        assertEquals("1h 05m", DurationFormatter.format(3900L))
        assertEquals("23h 59m", DurationFormatter.format(86399L))
        assertEquals("100h 00m", DurationFormatter.format(360000L))
    }

    @Test
    fun format_isIndependentOfDefaultLocale() {
        val previousLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-EG"))
            assertEquals("1m 05s", DurationFormatter.format(65L))
            assertEquals("1h 05m", DurationFormatter.format(3900L))
        } finally {
            Locale.setDefault(previousLocale)
        }
    }
}
