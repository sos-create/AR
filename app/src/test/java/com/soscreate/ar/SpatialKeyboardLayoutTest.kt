package com.soscreate.ar

import org.junit.Assert.assertNotNull
import org.junit.Test

class SpatialKeyboardLayoutTest {
    @Test
    fun russianLayoutContainsLettersSpaceEnterAndBackspace() {
        val keys = SpatialKeyboardLayout.keys(language = "ru", symbols = false, shifted = false)
        assertNotNull(keys.firstOrNull { it.value == "й" })
        assertNotNull(keys.firstOrNull { it.value == "я" })
        assertNotNull(keys.firstOrNull { it.action == SpatialKeyAction.SPACE })
        assertNotNull(keys.firstOrNull { it.action == SpatialKeyAction.ENTER })
        assertNotNull(keys.firstOrNull { it.action == SpatialKeyAction.BACKSPACE })
    }
}
