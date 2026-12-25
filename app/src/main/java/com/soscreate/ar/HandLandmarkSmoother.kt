package com.soscreate.ar

import kotlin.math.sqrt

data class SmoothedHandLandmarks(val image:List<HandPoint>,val world:List<HandPoint>)

/** Damp landmark jitter while retaining fast response to deliberate finger motion. */
class HandLandmarkSmoother(
    private val slowAlpha:Float=0.68f,
    private val fastAlpha:Float=0.92f,
    private val fastMotionThreshold:Float=0.020f,
    private val resetGapMs:Long=260L
){
    private var previousImage:List<HandPoint>?=null
    private var previousWorld:List<HandPoint>?=null
    private var lastTimestampMs=0L

    @Synchronized
    fun update(imagePoints:List<HandPoint>,worldPoints:List<HandPoint>,timestampMs:Long):SmoothedHandLandmarks{
        if(imagePoints.size<21||worldPoints.size<21){reset();return SmoothedHandLandmarks(imagePoints,worldPoints)}
        val prevI=previousImage; val prevW=previousWorld
        if(prevI==null||prevW==null||(lastTimestampMs>0L&&timestampMs-lastTimestampMs>resetGapMs)){
            previousImage=imagePoints;previousWorld=worldPoints;lastTimestampMs=timestampMs
            return SmoothedHandLandmarks(imagePoints,worldPoints)
        }
        val image=smooth(prevI,imagePoints,fastMotionThreshold)
        val world=smooth(prevW,worldPoints,fastMotionThreshold*0.28f)
        previousImage=image;previousWorld=world;lastTimestampMs=timestampMs
        return SmoothedHandLandmarks(image,world)
    }

    @Synchronized fun reset(){previousImage=null;previousWorld=null;lastTimestampMs=0L}

    private fun smooth(previous:List<HandPoint>,current:List<HandPoint>,threshold:Float):List<HandPoint> =
        current.mapIndexed{index,p->
            val old=previous.getOrNull(index)?:return@mapIndexed p
            val dx=p.x-old.x;val dy=p.y-old.y;val dz=p.z-old.z
            val motion=sqrt(dx*dx+dy*dy+dz*dz)
            val alpha=if(motion>=threshold)fastAlpha else slowAlpha
            HandPoint(old.x+dx*alpha,old.y+dy*alpha,old.z+dz*alpha)
        }
}
