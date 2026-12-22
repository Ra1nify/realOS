package io.github.ra1nify.realos.xposed.hooks.clockfont

import io.github.ra1nify.realos.xposed.symbol.ClassDescriptor
import io.github.ra1nify.realos.xposed.symbol.FieldDescriptor
import io.github.ra1nify.realos.xposed.symbol.MethodDescriptor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tests symbol cache payload round-trips. */
class ClockFontSymbolsTest {

    @Suppress("unused")
    private fun sample(value: String): Boolean = value.isNotEmpty()

    @Suppress("unused")
    private var sampleField: String = ""

    @Test
    fun pluginPayloadRoundTripPreservesDescriptors() {
        val method = MethodDescriptor.of(
            ClockFontSymbolsTest::class.java.getDeclaredMethod("sample", String::class.java)
        )
        val field = FieldDescriptor.of(
            ClockFontSymbolsTest::class.java.getDeclaredField("sampleField")
        )
        val symbols = ClockFontPluginSymbols(
            ruleVersion = 7,
            hostFingerprint = "fp",
            contextTypefaceBuilders = listOf(method),
            previewTypefaceBuilders = listOf(method),
            assetTypefaceBuilders = listOf(method),
            clockContainerBuildTypeface = method,
            previewTunableChecks = listOf(method),
            fontTypeChecks = listOf(method),
            panelClass = ClassDescriptor("java.lang.String"),
            panelSetSeekBarEnable = method,
            panelSetOnFontListListener = method,
            panelFontListenerInterface = ClassDescriptor("java.lang.Iterable"),
            panelFontListenerOnItemSelect = method,
            panelListSetupMethod = method,
            panelListSetupOwnerField = field,
            clockLayoutPanelClass = ClassDescriptor("java.lang.String"),
            clockLayoutPanelGetTargetTypeFace = method,
            clockLayoutPanelFontFamilyGetter = method,
            clockLayoutPanelFontFamilyField = field,
            textPanelPreviewMethod = method,
            galleryOldViewClass = ClassDescriptor("java.lang.String"),
            galleryStateClass = ClassDescriptor("java.lang.String"),
            galleryStateConfigField = field,
            galleryStateStyleTypeField = field,
            galleryGetTimeFamilyName = method,
            galleryGetTimeFontWeight = method,
            gallerySetFontStyleMethods = listOf(method)
        )

        val restored = ClockFontPluginSymbols.fromCachePayload(
            symbols.toCachePayload("fp")
        )

        assertEquals(7, restored.ruleVersion)
        assertEquals("fp", restored.hostFingerprint)
        assertEquals(listOf(method), restored.contextTypefaceBuilders)
        assertEquals(listOf(method), restored.previewTypefaceBuilders)
        assertEquals(listOf(method), restored.assetTypefaceBuilders)
        assertEquals(method, restored.clockContainerBuildTypeface)
        assertEquals(listOf(method), restored.previewTunableChecks)
        assertEquals(listOf(method), restored.fontTypeChecks)
        assertEquals("java.lang.String", restored.panelClass?.className)
        assertEquals(method, restored.panelSetSeekBarEnable)
        assertEquals(method, restored.panelListSetupMethod)
        assertEquals(field, restored.panelListSetupOwnerField)
        assertEquals(method, restored.clockLayoutPanelFontFamilyGetter)
        assertEquals(field, restored.clockLayoutPanelFontFamilyField)
        assertEquals(method, restored.textPanelPreviewMethod)
        assertEquals("java.lang.String", restored.galleryStateClass?.className)
        assertEquals(field, restored.galleryStateConfigField)
        assertEquals(field, restored.galleryStateStyleTypeField)
        assertEquals(listOf(method), restored.gallerySetFontStyleMethods)
        assertTrue(restored.canRender)
        assertTrue(restored.canPanel)
    }

    @Test
    fun systemPayloadRoundTripPreservesStyleChangeMethodList() {
        val setTypeface = MethodDescriptor.of(
            java.io.PrintStream::class.java.getDeclaredMethod("println", String::class.java)
        )
        val styleMethod = MethodDescriptor.of(
            ClockFontSymbolsTest::class.java.getDeclaredMethod("sample", String::class.java)
        )
        val symbols = ClockFontSystemSymbols(
            ruleVersion = 3,
            hostFingerprint = "sys",
            clockClass = ClassDescriptor("java.lang.String"),
            clockSetTypeface = setTypeface,
            styleChangeMethods = listOf(styleMethod, setTypeface)
        )

        val restored = ClockFontSystemSymbols.fromCachePayload(
            symbols.toCachePayload("sys")
        )

        assertEquals(3, restored.ruleVersion)
        assertEquals("sys", restored.hostFingerprint)
        assertEquals(setTypeface, restored.clockSetTypeface)
        assertEquals(2, restored.styleChangeMethods.size)
        assertEquals(styleMethod, restored.styleChangeMethods[0])
        assertTrue(restored.canApplyClocks)
    }
}
