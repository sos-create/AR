package com.soscreate.ar

import kotlin.math.min
import kotlin.math.sqrt

/** Geometry shared by hand-ray, pinch and direct-poke interactions. */
object HandGestureLogic {
    const val CAMERA_CROP_SCALE = 0.82f
    const val PINCH_ENTER_RATIO = 0.30f
    const val PINCH_EXIT_RATIO = 0.43f
    const val MIN_GESTURE_CONFIDENCE = 0.58f
    const val THUMB_TIP_EXTENSION = 0.08f

    fun extendThumbTip(tip: HandPoint, previousJoint: HandPoint?): HandPoint {
        if (previousJoint == null) return tip
        return HandPoint(
            tip.x + (tip.x - previousJoint.x) * THUMB_TIP_EXTENSION,
            tip.y + (tip.y - previousJoint.y) * THUMB_TIP_EXTENSION,
            tip.z + (tip.z - previousJoint.z) * THUMB_TIP_EXTENSION
        )
    }

    fun mapToVisibleCrop(frameWidth:Int, frameHeight:Int, x:Float, y:Float, verticalPosition:Float):Pair<Float,Float>{
        require(frameWidth>0 && frameHeight>0) { "Frame dimensions must be positive" }
        val (mx,my)=mapToVisibleCropUnclamped(frameWidth,frameHeight,x,y,verticalPosition)
        return mx.coerceIn(0f,1f) to my.coerceIn(0f,1f)
    }

    fun mapToVisibleCropUnclamped(frameWidth:Int, frameHeight:Int, x:Float, y:Float, verticalPosition:Float):Pair<Float,Float>{
        require(frameWidth>0 && frameHeight>0) { "Frame dimensions must be positive" }
        val side=min(frameWidth,frameHeight)*CAMERA_CROP_SCALE
        val left=(frameWidth-side)/2f
        val top=(frameHeight-side)*verticalPosition.coerceIn(0f,1f)
        return ((x*frameWidth-left)/side) to ((y*frameHeight-top)/side)
    }

    fun pinchRatio(points:List<HandPoint>):Float? {
        if(points.size<21) return null
        val palmWidth=distance3d(points[5],points[17])
        if(!palmWidth.isFinite() || palmWidth<0.0001f) return null
        return distance3d(points[4],points[8])/palmWidth
    }

    fun describeGesture(name:String):String=when(name){
        "RAY" -> "Рука наведена · указательный луч"
        "PINCH" -> "Pinch · выбор"
        "PINCH_DRAG" -> "Pinch удерживается · перетаскивание"
        "POKE" -> "Poke · прямое касание указательным пальцем"
        "PALM_GRAB" -> "Palm grab · захват ладонью"
        "PALM_PINCH" -> "Palm pinch · системное меню"
        "TWO_HAND" -> "Две руки · изменение размера"
        else -> "Ожидание жеста"
    }

    private fun distance3d(a:HandPoint,b:HandPoint):Float{
        val dx=a.x-b.x; val dy=a.y-b.y; val dz=a.z-b.z
        return sqrt(dx*dx+dy*dy+dz*dz)
    }
}

/** Pinch enter/release hysteresis filters noisy fingertip distance. */
class PinchRatioFilter(
    private val enterRatio:Float=0.30f,
    private val exitRatio:Float=0.43f,
    private val strongContactRatio:Float=0.22f,
    private val normalEnterFramesRequired:Int=2,
    private val strongEnterFramesRequired:Int=2
){
    private var active=false
    private var enterFrames=0
    init{
        require(enterRatio>0f && exitRatio>enterRatio)
        require(strongContactRatio in 0f..enterRatio)
        require(normalEnterFramesRequired>=strongEnterFramesRequired && strongEnterFramesRequired>=1)
    }
    @Suppress("UNUSED_PARAMETER")
    fun update(rawRatio:Float?,dragging:Boolean=false):Boolean{
        if(rawRatio==null || !rawRatio.isFinite() || rawRatio !in 0f..2f){ reset(); return false }
        if(!active){
            if(rawRatio<=enterRatio){
                enterFrames++
                val required=if(rawRatio<=strongContactRatio) strongEnterFramesRequired else normalEnterFramesRequired
                if(enterFrames>=required){ active=true; enterFrames=0 }
            }else enterFrames=0
            return active
        }
        if(rawRatio>=exitRatio){ reset(); return false }
        return true
    }
    fun reset():Boolean{ active=false; enterFrames=0; return false }
    fun isActive():Boolean=active
}
