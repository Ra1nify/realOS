package io.github.ra1nify.realos.xposed.hooks.clockfont

import io.github.ra1nify.realos.clockfont.ClockFontType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * Locks the typeface cache key.
 *
 * The host passes a per-frame interpolated height on the animation path, and Fixed fonts never
 * write the HGHT axis, so their height must not split the cache.
 */
class ClockFontCacheKeyTest {

    private fun entry(type: ClockFontType) = ClockFontEntry(
        id = "cf_test",
        displayName = "Test",
        type = type
    )

    @Test
    fun fixedFontIgnoresHeight() {
        val fixed = entry(ClockFontType.FIXED)
        val low = ClockFontTypefaceFactory.cacheKeyOf(fixed, 600, 50, "raw")
        val high = ClockFontTypefaceFactory.cacheKeyOf(fixed, 600, 900, "raw")
        assertEquals(low, high)
    }

    @Test
    fun fixedFontStillSplitsOnWeight() {
        val fixed = entry(ClockFontType.FIXED)
        assertNotEquals(
            ClockFontTypefaceFactory.cacheKeyOf(fixed, 600, 50, "raw"),
            ClockFontTypefaceFactory.cacheKeyOf(fixed, 700, 50, "raw")
        )
    }

    @Test
    fun flexFontSplitsOnHeight() {
        val flex = entry(ClockFontType.FLEX)
        assertNotEquals(
            ClockFontTypefaceFactory.cacheKeyOf(flex, 600, 50, "raw"),
            ClockFontTypefaceFactory.cacheKeyOf(flex, 600, 900, "raw")
        )
    }

    @Test
    fun flexFontSeparatesDefaultHeightFromExplicitHeight() {
        val flex = entry(ClockFontType.FLEX)
        val default = ClockFontTypefaceFactory.cacheKeyOf(
            flex,
            600,
            ClockFontTypefaceFactory.NO_HEIGHT,
            "raw"
        )
        val explicit = ClockFontTypefaceFactory.cacheKeyOf(flex, 600, 50, "raw")
        assertNotEquals(default, explicit)
    }

    @Test
    fun systemVariantDoesNotShareTheRawEntry() {
        val flex = entry(ClockFontType.FLEX)
        assertNotEquals(
            ClockFontTypefaceFactory.cacheKeyOf(flex, 600, 50, "raw"),
            ClockFontTypefaceFactory.cacheKeyOf(flex, 600, 50, "sys")
        )
    }
}
