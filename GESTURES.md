# VR hand interaction map

The hand controls follow the established Meta Quest interaction model where it can be reproduced with one rear phone camera and MediaPipe. The app does not copy Meta's closed tracking runtime; it implements the same user-facing interaction patterns with phone-camera landmarks.

## Current controls

| Interaction | How it works | Action |
|---|---|---|
| Hand ray | The index fingertip steers the cursor. Either visible hand can be used; the right hand is preferred when both are visible. | Aim at a window, web page or key. |
| Pinch | Bring thumb and index fingertip together once, then release. | One pinch = one click/selection. No double-pinch requirement. |
| Pinch and drag | Keep the pinch closed and move the hand. | In a browser page, scroll horizontally/vertically; in an app window, drag content; on its top bar, move the window; at its bottom-right corner, resize. |
| Poke | Extend the index finger and make a short forward thrust toward the camera while the fingertip is aimed at a control. | Direct touch/click. Only the index fingertip is used. |
| Palm grab | Close the hand into a stable fist while aiming at a window, then move it. | Grab/move the targeted window; a pinch can transition into palm grab without dropping the interaction. |
| Palm pinch | Face the palm toward the camera, pinch thumb and index, and hold. | Opens the VR quick/system menu. |
| Two-hand manipulation | Put both hands in view and move them apart/together. | Changes the size of the targeted window or keyboard. |

The browser and app windows keep their hand controls while they are visible. Hand rendering, the index ray, hover/press feedback and input processing continue over the browser panel; WebView does not cover the camera or MediaPipe pipeline.

## Detection pipeline

1. The foreground camera service provides camera frames while AR Space is active, including when a virtual app display receives focus.
2. MediaPipe returns up to two hands with 21 image and world landmarks per hand. The model input uses a 640-pixel long edge where the ARCore camera configuration supports it.
3. Per-joint temporal smoothing damps small landmark jitter but responds faster to deliberate movement.
4. Pinch contact uses palm-relative thumb/index distance with separate enter/release thresholds. One short pinch clicks; a longer contact becomes a drag.
5. The bundled model's stable closed-fist category drives palm grab. A palm-facing pinch drives the system menu. Direct poke is restricted to the index fingertip and uses its depth movement relative to the index knuckle.
6. If tracking is lost during a grab, the app sends release/cancel so a virtual button is never left held.

## Removed mappings

The previous custom actions are no longer mapped: middle+ring-finger click, left-fist browser scrolling, thumbs-up recenter, V-sign exit, open-palm three-second menu and the old double-pinch click. Recenter and exit remain available through explicit VR UI/system controls instead of fragile hand poses.

## Reliability and limitations

- The camera sees hands only while they are inside its physical field of view. Keep the palm and fingertips lit and avoid hiding one finger behind another.
- A phone has one camera and less hand-tracking hardware than Quest. Low light, motion blur, hand overlap and fingers near the image edge still reduce precision.
- The 640px inference frame improves fingertip detail but uses more processing than the previous 480px ARCore frame. Inference remains serialized and drops stale frames rather than building a queue.
- If a hand disappears, an active drag is released. The app never tries to continue a pinch using an old landmark position.
- Unit tests cover gesture state transitions, depth-poke re-arming, landmark smoothing, and native recognizer shutdown ordering. A CI build does not replace physical S22 Ultra testing.
