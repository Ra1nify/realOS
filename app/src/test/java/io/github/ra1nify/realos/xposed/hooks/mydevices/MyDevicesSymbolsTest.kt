package io.github.ra1nify.realos.xposed.hooks.mydevices

import io.github.ra1nify.realos.xposed.symbol.MethodDescriptor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MyDevicesSymbolsTest {

    @Suppress("unused")
    private fun sampleMethod(arg: String): Boolean = arg.isNotEmpty()

    @Test
    fun cachePayloadRoundTripAndCoreContractChecksWork() {
        val sampleDesc = MethodDescriptor.of(
            MyDevicesSymbolsTest::class.java.getDeclaredMethod("sampleMethod", String::class.java),
        )

        val coreSymbols = MyDevicesSymbols(
            ruleVersion = MyDevicesSymbols.RULE_VERSION,
            hostFingerprint = "fp1",
            isCoreProcess = true,
            isSupport = sampleDesc,
            isSupportDetailPanel = sampleDesc,
            getDeviceApp = sampleDesc,
            isValidProduct = sampleDesc,
            daoQueryDevices = sampleDesc,
            devicesManagerGetDevices = null,
            pluginGet3 = sampleDesc,
            kClassQualifiedName = sampleDesc,
        )
        assertFalse(coreSymbols.canRegistryHook)
        assertTrue(coreSymbols.canPluginHook)

        val fullCore = coreSymbols.copy(devicesManagerGetDevices = sampleDesc)
        assertTrue(fullCore.canRegistryHook)

        val cardsSymbols = MyDevicesSymbols.fromCachePayload(
            fullCore.toCachePayload("fp1"),
            isCoreProcess = false,
        )
        assertTrue(cardsSymbols.canRegistryHook)
        assertTrue(cardsSymbols.canPluginHook)
        assertEquals(sampleDesc, cardsSymbols.isSupport)
        assertEquals(sampleDesc, cardsSymbols.pluginGet3)
        assertEquals(sampleDesc, cardsSymbols.kClassQualifiedName)
    }
}
