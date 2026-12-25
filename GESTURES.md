# VR hand interaction map

The Space scene is intentionally reduced to a browser and one fixed spatial keyboard.

## Controls

| Interaction | How it works | Action |
|---|---|---|
| Hand ray | Point with the index finger. The fingertip controls the cursor. | Aim at the browser or a key. |
| Click | One short thumb/index contact, released within 300 ms. | One click on release. |
| Hold and drag | Keep thumb and index touching for about 450 ms, then move the hand. | Drag browser content or scroll where supported. |
| Hand pose | MediaPipe GestureRecognizer fused with a rotation-tolerant classifier over 3D world landmarks. | Stabilizes pose recognition when the wrist/palm is tilted or rolled. |

The browser and keyboard are the only workspace panels in the Space scene. When the keyboard appears, its position is captured once: ARCore world tracking keeps it fixed in the room; if world tracking is unavailable, it uses a stable head-relative fallback. It is not repositioned by hand movement or by later browser-panel updates.

The hand skeleton is rendered from the 21 MediaPipe landmarks, with depth-based bone and joint sizing. MediaPipe runs locally from the model bundled in the APK. GPU is attempted first with CPU fallback. A phone has less tracking hardware than Quest, so low light, motion blur, hand overlap and fingers outside the camera frame can still reduce precision.

CI tests cover single-click/drag state transitions and 3D pose classification. CI does not replace physical Samsung S22 Ultra testing.
