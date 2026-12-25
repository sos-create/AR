package com.soscreate.ar

import org.junit.Assert.*
import org.junit.Test

class HandLandmarkSmootherTest{
    private fun pts(x:Float)=List(21){HandPoint(x,x,x*0.1f)}
    @Test fun firstFrameIsUnchanged(){
        val s=HandLandmarkSmoother();val p=pts(0.2f);assertEquals(p,s.update(p,p,100L).image)
    }
    @Test fun smallJitterIsSmoothed(){
        val s=HandLandmarkSmoother(slowAlpha=0.4f,fastAlpha=0.8f)
        s.update(pts(0.2f),pts(0.2f),100L);val r=s.update(pts(0.21f),pts(0.21f),150L)
        assertTrue(r.image[8].x>0.2f&&r.image[8].x<0.21f)
    }
    @Test fun deliberateMotionHasFasterResponse(){
        val s=HandLandmarkSmoother(slowAlpha=0.4f,fastAlpha=0.8f)
        s.update(pts(0.2f),pts(0.2f),100L);val r=s.update(pts(0.5f),pts(0.5f),150L)
        assertTrue(r.image[8].x>0.4f)
    }
    @Test fun longGapReacquiresWithoutOldPoseLag(){
        val s=HandLandmarkSmoother();s.update(pts(0.2f),pts(0.2f),100L)
        assertEquals(0.8f,s.update(pts(0.8f),pts(0.8f),500L).image[8].x,0.0001f)
    }
}
