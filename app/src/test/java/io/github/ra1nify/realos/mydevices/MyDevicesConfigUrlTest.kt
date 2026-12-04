package io.github.ra1nify.realos.mydevices

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MyDevicesConfigUrlTest {

    @Test
    fun lanHostDetectionCoversPrivateAndTunRangesOnly() {
        assertTrue(MyDevicesConfig.isLanHost("192.168.1.50"))
        assertTrue(MyDevicesConfig.isLanHost("10.0.0.2"))
        assertTrue(MyDevicesConfig.isLanHost("172.16.5.4"))
        assertTrue(MyDevicesConfig.isLanHost("172.31.255.1"))
        assertTrue(MyDevicesConfig.isLanHost("198.18.0.1"))
        assertTrue(MyDevicesConfig.isLanHost("100.64.1.1"))
        assertTrue(MyDevicesConfig.isLanHost("169.254.10.1"))
        assertTrue(MyDevicesConfig.isLanHost("localhost"))
        assertTrue(MyDevicesConfig.isLanHost("127.0.0.1"))
        assertTrue(MyDevicesConfig.isLanHost("homeassistant.local"))

        assertFalse(MyDevicesConfig.isLanHost("172.32.0.1"))
        assertFalse(MyDevicesConfig.isLanHost("8.8.8.8"))
        assertFalse(MyDevicesConfig.isLanHost("ha.example.com"))
    }

    @Test
    fun cleartextPolicyRequiresBothLanHostAndTemporaryToggle() {
        val disabled = MyDevicesConfig.validateServerUrl("http://192.168.1.20:8123/", allowLanCleartext = false)
        assertEquals(UrlCheckResult.Invalid(UrlValidationError.CLEARTEXT_DISABLED), disabled)

        val lanAllowed = MyDevicesConfig.validateServerUrl("ws://198.18.0.1:8123/", allowLanCleartext = true)
        assertEquals(
            UrlCheckResult.Valid(
                normalizedHttpUrl = "http://198.18.0.1:8123",
                isCleartext = true,
                isLan = true,
            ),
            lanAllowed,
        )

        val publicCleartext = MyDevicesConfig.validateServerUrl("http://ha.example.com:8123", allowLanCleartext = true)
        assertEquals(UrlCheckResult.Invalid(UrlValidationError.CLEARTEXT_PUBLIC_BLOCKED), publicCleartext)

        val httpsPublic = MyDevicesConfig.validateServerUrl("wss://ha.example.com/api/", allowLanCleartext = false)
        assertEquals(
            UrlCheckResult.Valid(
                normalizedHttpUrl = "https://ha.example.com/api",
                isCleartext = false,
                isLan = false,
            ),
            httpsPublic,
        )

        assertEquals(
            UrlCheckResult.Invalid(UrlValidationError.EMPTY),
            MyDevicesConfig.validateServerUrl("   ", allowLanCleartext = true),
        )
        assertEquals(
            UrlCheckResult.Invalid(UrlValidationError.UNSUPPORTED_SCHEME),
            MyDevicesConfig.validateServerUrl("ftp://192.168.1.20", allowLanCleartext = true),
        )
    }
}
