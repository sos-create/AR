# Hand tracking and gesture map

This document describes the behaviour implemented by the Android app. It is an adaptation of common VR hand-interaction principles, not Meta's private Quest tracking implementation.

## Recognition pipeline

1. The rear phone camera supplies frames to MediaPipe Gesture Recognizer in VIDEO mode. The app asks it to track at most two hands and uses 0.45 for hand-detection, hand-presence, and tracking confidence thresholds.
2. MediaPipe returns, per detected hand, 21 image landmarks, 21 world landmarks, a left/right label, and a list of gesture categories with scores. Image landmarks are normalized to the frame; world landmarks are expressed in metres around the hand's geometric centre.
3. A saved owner-hand profile is optional. With no profile, all detected hands can control the interface immediately. If a profile exists, matching hands are preferred; an unmatched/stale profile must not disable tracking, and a hand on the unprofiled side remains available for two-hand gestures.
4. For pose recognition, the app uses 3D landmark geometry when it is valid. The built-in MediaPipe gesture category is a fallback. A confident built-in `Thumb_Down` label takes priority over the geometric thumb-extension rule, because geometry alone cannot tell whether an extended thumb points upward or downward.
5. The pointer follows the index fingertip. A separate pinch/contact state machine turns hand motion into click and drag events.

The MediaPipe canned classifier can report `None`, `Closed_Fist`, `Open_Palm`, `Pointing_Up`, `Thumb_Down`, `Thumb_Up`, `Victory`, and `ILoveYou`. The app adds its own `Middle_Ring_Click` pose.

## What each gesture does

| Gesture / input | App action | How it is recognized |
|---|---|---|
| Index fingertip / hand ray | Moves the pointer over the spatial screen | The cursor follows landmark 8 (index tip) on the selected owner hand. It does not require the classifier to label the hand `Pointing_Up`. |
| Thumb + index pinch | Selects, clicks, or grabs a panel/window | 3D distance between landmarks 4 and 8 divided by palm width (landmarks 5 to 17). Pinch enters at ratio <= 0.25 for 3 frames, or <= 0.16 for 2 strong-contact frames. It releases immediately at >= 0.31. |
| Two quick pinches | One click | The second pinch must occur within 520 ms after the first release; each contact must last at least 25 ms. |
| One firm held pinch | Drag / move / resize a panel or window | A continuous contact lasting 850 ms emits DOWN; release emits UP. The hold timer accumulates only while the index is slightly flexed and the thumb-index ratio is <= 0.20. |
| Middle + ring fingertips touching | One alternate click | Landmarks 12 and 16 must approach within 0.16 palm widths while both fingers remain extended. The pose must be present for 2 frames; it re-arms after 2 separated frames. This is a custom shortcut, not the most accurate primary selector. |
| Right open palm held | Opens the quick menu | The anatomical right hand must form a confident `Open_Palm` pose (confidence >= 0.74) continuously for 3 seconds. A tracking gap up to 180 ms is tolerated. |
| Left closed fist + vertical movement | Scrolls the browser page | The fist must be confirmed for 2 frames; an explicit open palm releases immediately, and two uncertain frames release the gate. The first active frame establishes the neutral height. Moving down scrolls down; moving up scrolls up. |
| `Thumb_Up` | Re-centres the view | A stable pose transition triggers recentering; a 1-second cooldown prevents repeats. The geometric classifier requires four curled fingers and an extended, separated thumb. |
| `Victory` (V sign) | Exits the current view | Index and middle are extended and separated; ring and little fingers are curled. |
| `Pointing_Up` | Status label only | Index is extended while middle, ring, and little fingers are curled. Pointer tracking itself is already based on the index tip. |
| `Open_Palm` | No immediate action by itself | Four fingers and thumb are extended and separated. On the right hand, the 3-second hold opens the quick menu. |
| `Thumb_Down`, `ILoveYou` | No action currently | These can be returned by the built-in MediaPipe classifier but are not mapped to app commands. |
| Both hands apart / together | Scales the pointed spatial window, keyboard, or panel | Distance between the two wrist landmarks is measured in the camera image; the scene applies the frame-to-frame distance ratio as a scale factor. |

## Geometric pose scoring

The local pose classifier uses the four fingers' 3D joint angles and the ratio between fingertip-to-knuckle distance and the sum of bone lengths. The measurements are normalized by palm width, so they are not tied to how large the hand appears in the image.

- Each finger score ranges from 0 (curled) to 1 (straight). It blends joint-angle evidence (58%) and straightness evidence (42%).
- A finger is treated as extended at score >= 0.62 and curled at score <= 0.38. The interval between them is intentionally uncertain rather than forcing a guess.
- The thumb must be sufficiently extended relative to palm width; open palm also requires a visible gap from the index-side palm.
- Victory additionally checks the index-middle fingertip spread against palm width.
- The middle-ring click checks the distance between those fingertips and rejects a naturally curled fist by requiring both fingers to remain extended.

These are app-specific geometric thresholds, not Meta's numerical thresholds. Confidence values produced by the geometric classifier are margin scores, not calibrated probabilities.

## Why this follows VR interaction principles

The main interaction model follows the reliable pattern used by VR systems: a hand ray aims at distant controls, and a thumb-index pinch commits the selection. A sustained pinch becomes a grab/drag. The app adds custom shortcuts for a phone-camera headset (open-palm menu, left-fist scrolling, recenter, and exit).

Meta's public design guidance likewise prioritizes pinch for ray selection, recommends index-finger precision over middle/ring/pinky contacts, and advises keeping gestures visually clear to avoid finger occlusion. Meta's own Quest runtime has access to a different multi-camera tracking stack and provides platform-level joint, pinch, poke, and grab signals. This Android app uses one rear phone camera and MediaPipe, so it cannot reproduce Quest's internal sensor fusion or exact accuracy.
