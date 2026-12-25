package com.soscreate.ar

import org.junit.Assert.*
import org.junit.Test

class IndexPokeDetectorTest{
    @Test fun requiresPointingAndTwoDepthFrames(){
        val d=IndexPokeDetector(enterDelta=0.14f,enterFramesRequired=2)
        assertFalse(d.update(true,0.20f));assertFalse(d.update(true,0.36f));assertTrue(d.update(true,0.37f))
    }
    @Test fun retractionRearmsAnotherPoke(){
        val d=IndexPokeDetector(enterDelta=0.14f,releaseDelta=0.055f,releaseFramesRequired=2)
        d.update(true,0.20f);d.update(true,0.36f);assertTrue(d.update(true,0.37f))
        assertFalse(d.update(true,0.24f));assertFalse(d.update(true,0.23f));assertFalse(d.update(true,0.23f))
        assertFalse(d.update(true,0.40f));assertTrue(d.update(true,0.41f))
    }
    @Test fun nonPointingFrameResets(){
        val d=IndexPokeDetector();d.update(true,0.20f);assertFalse(d.update(false,0.5f));assertFalse(d.isActive())
    }
}
