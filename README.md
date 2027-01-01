# NK DRAW — Lines, Circles & Sound Overlay

A simple Android floating overlay for drawing and moving **lines** and **circles** over any app, with manually configurable spoken sounds (**Long**, **Medium**, **Short**).

## Features
- Simple tools: **Move**, **Line**, **Circle**, and a quick **3 Lines** preset (`L1` = Long, `L2` = Medium, `L3` = Short)
- Select any line or circle to **drag/move**, **resize/rotate** via handles, change **color**, **thickness**, & **line opacity/transparency**, assign **sound** (`Off`, `Long`, `Medium`, `Short`), or **delete**
- **4 Modes** (all preserved when minimized to the `NK` bubble):
  - **EDIT**: Draw, move, resize, rotate, adjust opacity, and configure sounds
  - **PLAY**: Full-screen drag/swipe with exact **fast-drag line-crossing detection** (each line fires **strictly once per drag gesture**) and glow feedback
  - **PASS** (`PASS+SOUND`): Keeps the rest of the screen fully pass-through for the underlying app/game while direct taps on sound-assigned lines/circles trigger their voice cue + glow
  - **LOCK**: All touches pass straight through to the app below (clean transparent visual guide)
- Auto-saves all shapes, positions, colors, labels toggle, and assigned sounds
- Undo, Redo, Clear, Labels toggle, Hide/Show, and minimizable floating `NK` bubble
- Spoken voice cues powered by Android TextToSpeech + cached `SoundPool` for low latency

## Build
Open this repository in Android Studio (JDK 17, Android SDK 35), then run **Build > Build APK(s)**.

A GitHub Actions workflow automatically builds a debug APK on every push to `main`. Download the `NK-DRAW-debug` artifact from the successful Actions run.

## Install and use
1. Install the debug APK.
2. Open **NK DRAW**, optionally test **Long / Medium / Short** sounds, then grant **Display over other apps**.
3. Tap **START OVERLAY**.
4. In **EDIT** mode, draw lines/circles or tap **3 Lines**, select any shape, and assign **Off / Long / Medium / Short**.
5. Switch to **PLAY** mode to tap/swipe shapes and hear their sounds.
6. Switch to **LOCK** mode to let touches pass through to the app/game underneath.
7. Tap **✕** to close the overlay.
