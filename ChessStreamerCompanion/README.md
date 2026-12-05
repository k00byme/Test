# Chess Streamer Companion

Companion Android app for the Chess.com Android integration in this repository.

## Features
- Separate Android overlay window, with drag and minimize/restore controls.
- Receives board coordinates, FEN, Stockfish candidates, evaluation, special move and Coach feedback from the Morphe extension.
- Uses the original Coach icon vector assets bundled from the existing project.
- Bot-only AUTO control is forwarded to the Chess.com patch.
- Starts a MediaProjection recording session and lets Android's system picker choose the Chess.com app window. When the user selects a single app, the companion overlay is a different app window and is not part of that app's captured content.
- Saves MP4 files to Movies/ChessStreamer.

## Setup
1. Install the companion APK.
2. Open it and grant "Display over other apps".
3. Install the companion-enabled Chess.com MPP built from the same branch.
4. Start the overlay service from the companion app.
5. Open Chess.com. The in-game Morphe layer forwards analysis data to the companion and hides its duplicate visual layer while the companion heartbeat is active.
6. Start recording in the companion and choose Chess.com in Android's screen-capture dialog.

## Notes
- The MediaProjection picker and app-only capture behavior depend on Android version and OEM implementation. This needs on-device verification on the target Samsung Android 16 device.
- The recorder is video-only in this initial build (no microphone or internal game audio).
- The APK is built as a debug-signed APK for direct sideloading.
- The Chess.com patch remains separate; this APK alone cannot infer the board without the companion-enabled MPP installed.
