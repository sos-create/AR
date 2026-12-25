package com.soscreate.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HandPointerSelectorTest {
    @Test fun firstSelectionPrefersAnatomicalRightHand() {
        val selector=HandPointerSelector()
        val selected=selector.select(listOf(
            HandPointerCandidate(0.2f,0.5f,false,0.99f),
            HandPointerCandidate(0.8f,0.5f,true,0.40f)
        ))
        assertEquals(1,selected?.index)
        assertFalse(selected!!.switched)
    }

    @Test fun labelFlipDoesNotSwitchSamePhysicalHand() {
        val selector=HandPointerSelector()
        selector.select(listOf(HandPointerCandidate(0.30f,0.45f,true,0.9f)))
        val selected=selector.select(listOf(
            HandPointerCandidate(0.31f,0.46f,false,0.2f),
            HandPointerCandidate(0.82f,0.52f,true,0.99f)
        ))
        assertEquals(0,selected?.index)
        assertFalse(selected!!.switched)
    }

    @Test fun changedWristTrackSignalsSwitch() {
        val selector=HandPointerSelector()
        selector.select(listOf(HandPointerCandidate(0.1f,0.2f,true,0.9f)))
        val selected=selector.select(listOf(HandPointerCandidate(0.9f,0.8f,false,0.9f)))
        assertEquals(0,selected?.index)
        assertTrue(selected!!.switched)
    }

    @Test fun outputOrderingChangeKeepsSamePhysicalHand() {
        val selector=HandPointerSelector()
        selector.select(listOf(
            HandPointerCandidate(0.2f,0.4f,true,0.9f),
            HandPointerCandidate(0.8f,0.4f,false,0.8f)
        ))
        val selected=selector.select(listOf(
            HandPointerCandidate(0.81f,0.41f,false,0.8f),
            HandPointerCandidate(0.21f,0.41f,false,0.1f)
        ))
        assertEquals(1,selected?.index)
        assertFalse(selected!!.switched)
    }

    @Test fun resetRestoresPreferredHandSelection() {
        val selector=HandPointerSelector()
        selector.select(listOf(HandPointerCandidate(0.2f,0.2f,false,0.9f)))
        selector.reset()
        val selected=selector.select(listOf(
            HandPointerCandidate(0.1f,0.2f,false,0.9f),
            HandPointerCandidate(0.9f,0.2f,true,0.1f)
        ))
        assertEquals(1,selected?.index)
        assertFalse(selected!!.switched)
    }
}
