package com.soscreate.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraRayGeometryTest {
    @Test
    fun centerOfCameraCropFollowsHeadPose() {
        val aim = CameraRayGeometry.toWorldAim(0.5f, 0.5f, 37f, -12f)
        assertEquals(37f, aim.yaw, 0.001f)
        assertEquals(-12f, aim.pitch, 0.001f)
    }

    @Test
    fun cursorToTheRightProducesPositiveYaw() {
        val left = CameraRayGeometry.toWorldAim(0.25f, 0.5f, 0f, 0f)
        val right = CameraRayGeometry.toWorldAim(0.75f, 0.5f, 0f, 0f)
        assertTrue(left.yaw < 0f)
        assertTrue(right.yaw > 0f)
        assertEquals(-left.yaw, right.yaw, 0.001f)
    }

    @Test
    fun upperHalfOfCameraCropProducesPositivePitch() {
        val top = CameraRayGeometry.toWorldAim(0.5f, 0.25f, 0f, 0f)
        val bottom = CameraRayGeometry.toWorldAim(0.5f, 0.75f, 0f, 0f)
        assertTrue(top.pitch > 0f)
        assertTrue(bottom.pitch < 0f)
    }

    @Test
    fun calibrationOffsetsAreAppliedAndBounded() {
        val aim = CameraRayGeometry.toWorldAim(
            0.5f, 0.5f, 10f, 5f, yawOffset = 2.5f, pitchOffset = -1.5f
        )
        assertEquals(12.5f, aim.yaw, 0.001f)
        assertEquals(3.5f, aim.pitch, 0.001f)
    }

    @Test
    fun yawWrapsAtCompassBoundary() {
        val aim = CameraRayGeometry.toWorldAim(0.5f, 0.5f, 179f, 0f, yawOffset = 5f)
        assertEquals(-176f, aim.yaw, 0.001f)
    }
}
