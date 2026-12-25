package com.soscreate.ar

import org.junit.Assert.*
import org.junit.Test

class HandGestureLogicTest {
    @Test fun visibleSquareCropMapsCenter(){
        val w=640;val h=480;val crop=0.68f;val side=h*HandGestureLogic.CAMERA_CROP_SCALE
        val top=(h-side)*crop;val cy=(top+side/2f)/h
        val p=HandGestureLogic.mapToVisibleCrop(w,h,0.5f,cy,crop)
        assertEquals(0.5f,p.first,0.001f);assertEquals(0.5f,p.second,0.001f)
    }
    @Test fun visibleSquareCropMapsCorners(){
        val w=640;val h=480;val side=h*HandGestureLogic.CAMERA_CROP_SCALE
        val left=(w-side)/2f;val top=(h-side)*0.68f
        val a=HandGestureLogic.mapToVisibleCrop(w,h,left/w,top/h,0.68f)
        val b=HandGestureLogic.mapToVisibleCrop(w,h,(left+side)/w,(top+side)/h,0.68f)
        assertEquals(0f,a.first,0.001f);assertEquals(0f,a.second,0.001f)
        assertEquals(1f,b.first,0.001f);assertEquals(1f,b.second,0.001f)
    }
    @Test fun pinchRatioIsNormalizedByPalmWidth(){
        val p=MutableList(21){HandPoint(0f,0f,0f)}
        p[5]=HandPoint(0f,0f,0f);p[17]=HandPoint(1f,0f,0f)
        p[4]=HandPoint(0.35f,0f,0f);p[8]=HandPoint(0.65f,0f,0f)
        assertEquals(0.30f,HandGestureLogic.pinchRatio(p)!!,0.0001f)
    }
    @Test fun strongPinchIsRecognizedOnFirstStableFrame(){
        val f=PinchRatioFilter(); assertTrue(f.update(0.20f)); assertTrue(f.isActive())
    }
    @Test fun normalPinchNeedsTwoFramesAndUsesHysteresis(){
        val f=PinchRatioFilter(); assertFalse(f.update(0.30f)); assertTrue(f.update(0.30f))
        assertTrue(f.update(0.42f)); assertFalse(f.update(0.52f))
    }
    @Test fun pinchCanRearmAfterRelease(){
        val f=PinchRatioFilter()
        assertFalse(f.update(0.18f));assertTrue(f.update(0.18f));assertFalse(f.update(0.60f))
        assertFalse(f.update(0.18f));assertTrue(f.update(0.18f))
    }
    @Test fun describesOnlyCurrentVrInteractions(){
        assertTrue(HandGestureLogic.describeGesture("PINCH").contains("выбор"))
        assertTrue(HandGestureLogic.describeGesture("PINCH_DRAG").contains("перетаскивание"))
        assertTrue(HandGestureLogic.describeGesture("POKE").contains("касание"))
        assertTrue(HandGestureLogic.describeGesture("PALM_GRAB").contains("захват"))
        assertTrue(HandGestureLogic.describeGesture("PALM_PINCH").contains("меню"))
        assertTrue(HandGestureLogic.describeGesture("RAY").contains("луч"))
    }
}
