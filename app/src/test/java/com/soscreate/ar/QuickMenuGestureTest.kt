package com.soscreate.ar

import org.junit.Assert.*
import org.junit.Test

class QuickMenuGestureTest {
    private fun frontPalm():List<HandPoint>{
        val p=MutableList(21){HandPoint(0f,0f,0f)}
        p[0]=HandPoint(0f,0f,0f);p[5]=HandPoint(-0.5f,1f,0f);p[17]=HandPoint(0.5f,1f,0f)
        return p
    }
    @Test fun palmFacingCameraUsesPalmPlaneNormal(){assertTrue(QuickMenuGesture.isPalmFacingCamera(frontPalm()))}
    @Test fun edgeOnPalmDoesNotMatch(){
        val p=frontPalm().toMutableList();p[5]=HandPoint(-0.5f,0f,1f);p[17]=HandPoint(0.5f,0f,1f)
        assertFalse(QuickMenuGesture.isPalmFacingCamera(p))
    }
    @Test fun rearCameraHandednessIsMapped(){assertTrue(QuickMenuGesture.isAnatomicalRightHand("Left",true));assertTrue(QuickMenuGesture.isAnatomicalLeftHand("Right",true))}
    @Test fun palmPinchMenuOpensAfterContinuousHold(){
        val d=QuickMenuHoldDetector(900L,120L)
        assertFalse(d.update(true,100L));assertFalse(d.update(true,700L))
        assertEquals(0.75f,d.progress(775L),0.01f);assertTrue(d.update(true,1000L));assertFalse(d.update(true,1100L))
    }
    @Test fun briefTrackingGapDoesNotResetImmediately(){
        val d=QuickMenuHoldDetector(900L,120L);d.update(true,0L);assertFalse(d.update(false,500L))
        assertFalse(d.update(true,580L));assertTrue(d.update(true,1020L))
    }
    @Test fun releaseAllowsAnotherMenuOpening(){
        val d=QuickMenuHoldDetector(900L,80L);d.update(true,0L);assertTrue(d.update(true,900L))
        d.update(false,1000L);d.update(false,1081L);assertFalse(d.update(true,1100L));assertTrue(d.update(true,2000L))
    }
}
