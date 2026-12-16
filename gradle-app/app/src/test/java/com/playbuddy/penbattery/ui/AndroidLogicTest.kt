package com.playbuddy.penbattery.ui

import com.playbuddy.penbattery.storage.PenTargetStore
import org.junit.Assert.assertEquals
import org.junit.Test

class AndroidLogicTest {
    @Test
    fun targetSelectionPrefersSupportedModelAndRefusesAmbiguity() {
        assertEquals(1, PenTargetStore.autoSelectIndex(listOf("Buds", "Dell PN7522W", "Keyboard")))
        assertEquals(-1, PenTargetStore.autoSelectIndex(listOf("Dell PN7522W", "Dell PN7522W")))
        assertEquals(0, PenTargetStore.autoSelectIndex(listOf("My Stylus", "Buds")))
        assertEquals(-1, PenTargetStore.autoSelectIndex(listOf("Pen A", "Stylus B")))
        assertEquals(-1, PenTargetStore.autoSelectIndex(listOf("Phone", "Buds")))
    }

    @Test
    fun localeTagsMapToFourSupportedLanguages() {
        assertEquals("en", AppLocaleController.supportedTag("en-US"))
        assertEquals("zh-CN", AppLocaleController.supportedTag("zh-Hans-CN"))
        assertEquals("zh-CN", AppLocaleController.supportedTag("zh-SG"))
        assertEquals("zh-TW", AppLocaleController.supportedTag("zh-Hant"))
        assertEquals("zh-HK", AppLocaleController.supportedTag("zh-MO"))
        assertEquals("ja-JP", AppLocaleController.supportedTag("ja-JP"))
    }
}
