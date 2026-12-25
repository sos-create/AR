package com.soscreate.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SpatialKeyboardLayoutTest {
    @Test
    fun russianAndEnglishLayoutsHaveSameNumberOfRows() {
        val ru = SpatialKeyboardLayout.keys("ru", symbols = false, shifted = false)
        val en = SpatialKeyboardLayout.keys("en", symbols = false, shifted = false)
        assertEquals(4, ru.map { it.top }.distinct().size)
        assertEquals(4, en.map { it.top }.distinct().size)
        assert(ru.size > en.size)
    }

    @Test
    fun everyKeyFitsInsideTheNormalizedKeyboardBounds() {
        val keys = SpatialKeyboardLayout.keys("ru", symbols = false, shifted = false)
        keys.forEach { key ->
            assertNotNull(key)
            assert(key.left >= 0f)
            assert(key.top >= 0f)
            assert(key.left + key.width <= 1.001f)
            assert(key.top + key.height <= 1f)
        }
    }

    @Test
    fun pointerFindsBackspaceAndSpaceKeys() {
        val keys = SpatialKeyboardLayout.keys("en", symbols = false, shifted = false)
        val backspace = keys.first { it.action == SpatialKeyAction.BACKSPACE }
        val hitBackspace = SpatialKeyboardLayout.hit(
            keys,
            backspace.left + backspace.width * 0.5f,
            backspace.top + backspace.height * 0.5f
        )
        assertEquals(SpatialKeyAction.BACKSPACE, hitBackspace?.action)

        val space = keys.first { it.action == SpatialKeyAction.SPACE }
        val hitSpace = SpatialKeyboardLayout.hit(
            keys,
            space.left + space.width * 0.5f,
            space.top + space.height * 0.5f
        )
        assertEquals(SpatialKeyAction.SPACE, hitSpace?.action)
    }

    @Test
    fun symbolsLayoutContainsDigits() {
        val symbols = SpatialKeyboardLayout.keys("ru", symbols = true, shifted = false)
        assertEquals("1", symbols.first().label)
    }

    @Test
    fun russianLayoutContainsLettersSpaceEnterAndBackspace() {
        val keys = SpatialKeyboardLayout.keys("ru", symbols = false, shifted = false)
        assertNotNull(keys.firstOrNull { it.value == "й" })
        assertNotNull(keys.firstOrNull { it.value == "я" })
        assertNotNull(keys.firstOrNull { it.action == SpatialKeyAction.SPACE })
        assertNotNull(keys.firstOrNull { it.action == SpatialKeyAction.ENTER })
        assertNotNull(keys.firstOrNull { it.action == SpatialKeyAction.BACKSPACE })
    }

    @Test
    fun roomAnchoredKeyboardIsPlacedBelowItsParentInTheSamePlane() {
        val parent = VrSpatialWindow(
            displayId = 7,
            packageName = "example.app",
            title = "Parent",
            bitmap = null,
            anchorYaw = 0f,
            anchorPitch = 0f,
            worldAnchored = true,
            anchorX = 1f,
            anchorY = 2f,
            anchorZ = -3f
        )
        val keyboard = SpatialKeyboardAnchor.below(parent, 0.7f)!!
        assertEquals(1f, keyboard[0], 0.001f)
        assertEquals(1.3f, keyboard[1], 0.001f)
        assertEquals(-3f, keyboard[2], 0.001f)
    }

    @Test
    fun headLockedParentDoesNotCreateRoomAnchoredKeyboard() {
        val parent = VrSpatialWindow(
            displayId = 8,
            packageName = "example.app",
            title = "Parent",
            bitmap = null,
            anchorYaw = 0f,
            anchorPitch = 0f,
            headLocked = true,
            worldAnchored = true,
            anchorX = 0f,
            anchorY = 0f,
            anchorZ = -2f
        )
        assertNull(SpatialKeyboardAnchor.below(parent))
    }

    @Test
    fun pointOutsideKeyboardDoesNotHit() {
        val keys = SpatialKeyboardLayout.keys("en", symbols = false, shifted = false)
        assertNull(SpatialKeyboardLayout.hit(keys, 0.5f, 0.99f))
    }
}
