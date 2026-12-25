# VR hand interaction map

The controls use simple hand-camera gestures designed for a phone in a passive VR headset.

## Current controls

| Interaction | How it works | Action |
|---|---|---|
| Hand ray | Point with the index finger. The fingertip controls the cursor. | Aim at a window, web page or key. |
| Click | Tap the index fingertip against the thumb twice, releasing between taps. Start the second tap within about 420 ms. | One click after the second tap is released. A single tap does not click. |
| Hold and drag | Keep the thumb and index finger touching for about 450 ms, then move the hand. | Drag content; on a window title bar, move the window; on the lower-right resize corner, resize it. |
| Palm grab | Close the hand into a stable fist while aiming at a window, then move it. | Grab and move the targeted window. |
| Palm pinch | Face the palm toward the camera, pinch thumb and index, and hold. | Opens the VR quick/system menu. |

The phone build uses MediaPipe GPU acceleration where supported and falls back to CPU otherwise. It processes a resized 512px-long-edge camera image and sends only the newest inference result to the UI. A phone has less tracking hardware than Quest, so very low light, fast motion blur, hand overlap and fingers outside the rear-camera frame still reduce precision.

Window movement is anchored to the original 3D grab plane, smoothed and speed-limited. A missed spatial ray is ignored instead of switching to a different coordinate system. Resizing uses the window's lower-right corner. Showing the second hand alone no longer changes panel size.

## Reliability

- Keep the palm and fingertips lit and inside the rear camera's field of view.
- A phone has one camera and less tracking hardware than Quest. Low light, blur, hand overlap and fingers near the image edge still reduce precision.
- If a hand disappears, an active drag is released.
- Unit tests cover double-tap transitions, pinch hysteresis and spatial drag smoothing. CI does not replace physical Samsung S22 Ultra testing.
