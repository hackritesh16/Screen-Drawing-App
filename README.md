# NK DRAW — Floating Screen Drawing for Android

NK DRAW is a lightweight Android overlay that lets you draw annotations over games and other apps. It does not read, modify, or interact with game data.

## Features
- Floating, movable two-row toolbar
- Freehand pen, straight line, circle, rectangle, and arrow
- Cyan, purple, and yellow drawing colors
- Brush size controls
- Undo and clear
- Hide/show drawings
- DRAW mode captures screen touches; LOCK mode makes the drawing canvas touch-through so the underlying app can be used
- Foreground notification while the overlay is active

## Build
Open this repository in Android Studio (JDK 17, Android SDK 35), then run **Build > Build APK(s)**.

A GitHub Actions workflow also builds a debug APK on every push to `main`. Download the `NK-DRAW-debug` artifact from the successful Actions run.

## Install and use
1. Install the debug APK.
2. Open NK DRAW and grant **Display over other apps**.
3. Tap **START DRAWING**.
4. In the overlay, tap **DRAW**, select a tool, and draw.
5. Tap **LOCK** to let touches pass through to the game/app.
6. Tap **CLOSE** to stop the overlay.

## Important behavior
In DRAW mode, the full-screen drawing layer receives touch input, so the underlying game cannot be controlled while actively drawing. Switch to LOCK before playing. Android may show a persistent notification while the overlay service is active.
