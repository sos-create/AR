package com.soscreate.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpatialDragSmootherTest {
    @Test fun jitterDoesNotMoveWindow(){
        val s=SpatialDragSmoother();s.reset(100L)
        val a=s.update(0.001f,-0.001f,0f,116L);val b=s.update(-0.001f,0.001f,0f,132L)
        assertEquals(0f,a.x,0.0001f);assertEquals(0f,a.y,0.0001f)
        assertEquals(0f,b.x,0.0001f);assertEquals(0f,b.y,0.0001f)
    }
    @Test fun oneFrameOutlierIsVelocityLimited(){
        val s=SpatialDragSmoother();s.reset(100L)
        assertTrue(s.update(1f,0f,0f,116L).x in 0f..0.03f)
    }
    @Test fun intendedMotionConverges(){
        val s=SpatialDragSmoother();s.reset(100L);var p=SpatialOffset3(0f,0f,0f)
        repeat(12){i->p=s.update(0.20f,0f,0f,140L+i*40L)}
        assertTrue(p.x>0.16f);assertTrue(p.x<=0.20f)
    }
    @Test fun invalidRayIsIgnored(){
        val s=SpatialDragSmoother();s.reset(100L);s.update(0.1f,0f,0f,140L)
        val p=s.update(Float.NaN,0f,0f,156L)
        assertTrue(p.x>0f);assertEquals(0f,p.y,0.0001f)
    }
}
