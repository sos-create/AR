package com.soscreate.ar

/** One-shot index poke measured by fingertip depth relative to the index knuckle. */
class IndexPokeDetector(
    private val enterDelta:Float=0.14f,
    private val releaseDelta:Float=0.055f,
    private val enterFramesRequired:Int=2,
    private val releaseFramesRequired:Int=2
){
    private var baseline:Float?=null
    private var active=false
    private var enterFrames=0
    private var releaseFrames=0

    fun update(indexPointing:Boolean,fingertipProtrusion:Float?):Boolean{
        if(!indexPointing||fingertipProtrusion==null||!fingertipProtrusion.isFinite()||fingertipProtrusion !in -3f..3f){
            reset();return false
        }
        val current=fingertipProtrusion
        val reference=baseline
        if(reference==null){baseline=current;return false}
        val pushed=current-reference
        if(!active){
            if(pushed>=enterDelta){
                enterFrames++
                if(enterFrames>=enterFramesRequired){
                    active=true;enterFrames=0;releaseFrames=0;return true
                }
            }else{
                enterFrames=0
                baseline=reference+(current-reference)*0.04f
            }
        }else if(pushed<=releaseDelta){
            releaseFrames++
            if(releaseFrames>=releaseFramesRequired){
                active=false;releaseFrames=0;baseline=current
            }
        }else releaseFrames=0
        return false
    }

    fun reset(){baseline=null;active=false;enterFrames=0;releaseFrames=0}
    fun isActive():Boolean=active
}
