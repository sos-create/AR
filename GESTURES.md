# VR hand interaction map

The Space scene is intentionally reduced to a browser and a fixed spatial keyboard.

## Controls

| Interaction | How it works | Action |
|---|---|---|
| Hand ray | Point with the index finger. The fingertip controls the cursor. | Aim at the browser or a key. |
| Click | One short thumb/index contact, released within 300 ms. | One click on release. |
| Hold and drag | Keep thumb and index touching for about 450 ms, then move the hand. | Drag browser content or scroll where supported. |
| Hand pose | MediaPipe GestureRecognizer plus a rotation-tolerant classifier over 3D world landmarks. | Stabilizes pose recognition when the wrist/palm is tilted or rolled. |

The browser and keyboard remain the only workspace panels. The keyboard is kept head-locked instead of being repositioned with hand movement. The hand skeleton is rendered from the 21 MediaPipe landmarks, with depth-based joint and bone sizing.

MediaPipe runs locally from the model bundled in the APK. GPU is attempted first with CPU fallback. A phone has less tracking hardware than Quest, so low light, motion blur, hand overlap and fingers outside the camera frame can still reduce precision.

CI tests cover gesture state transitions and 3D pose classification. CI does not replace physical Samsung S22 Ultra testing.
