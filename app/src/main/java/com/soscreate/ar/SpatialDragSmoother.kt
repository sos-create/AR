package com.soscreate.ar

import kotlin.math.min
import kotlin.math.sqrt

data class SpatialOffset3(val x: Float,val y: Float,val z: Float)

class SpatialDragSmoother(
    private val smoothing: Float = 0.62f,
    private val deadbandMeters: Float = 0.003f,
    private val maxSpeedMetersPerSecond: Float = 2.2f,
    private val maximumStepMeters: Float = 0.075f
) {
    private var initialized=false
    private var lastTimeMs=0L
    private var x=0f;private var y=0f;private var z=0f
    fun reset(timeMs:Long=0L){initialized=true;lastTimeMs=timeMs;x=0f;y=0f;z=0f}
    fun update(targetX:Float,targetY:Float,targetZ:Float,timeMs:Long):SpatialOffset3 {
        if(!targetX.isFinite()||!targetY.isFinite()||!targetZ.isFinite())return SpatialOffset3(x,y,z)
        if(!initialized)reset(timeMs)
        val dt=if(timeMs>lastTimeMs)(timeMs-lastTimeMs).coerceIn(8L,80L)/1000f else 0.033f
        lastTimeMs=timeMs
        val dx=targetX-x;val dy=targetY-y;val dz=targetZ-z
        val distance=sqrt(dx*dx+dy*dy+dz*dz)
        if(!distance.isFinite()||distance<=deadbandMeters)return SpatialOffset3(x,y,z)
        val maxStep=min(maxSpeedMetersPerSecond*dt,maximumStepMeters).coerceAtLeast(0.008f)
        val step=min(distance,maxStep)*smoothing.coerceIn(0.05f,1f)
        val ratio=step/distance
        x+=dx*ratio;y+=dy*ratio;z+=dz*ratio
        return SpatialOffset3(x,y,z)
    }
}
