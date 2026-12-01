# BEST Chess Assistant 14.5.5 — Morphe Android port

Android adaptation of the user-supplied **BEST Cheat for Chess.com & Lichess** userscript, version **14.5.5** by Ech0 (MIT).

## Target

- Application: Chess.com Android
- Package: `com.chess`
- Target version: `4.10.28-googleplay`
- Activities:
  - `com.chess.features.versusbots.game.BotGameActivityV2`
  - `com.chess.realchess.ui.game.RealGameActivity`
  - `com.chess.features.analysis.standalonev2.StandaloneAnalysisActivityV2`

The source APK is not stored in this repository. Compatibility is declared for the exact version above; the build checks patch packaging, not patch application against a private APK.

## Mobile interface

The script has a settings menu, so the Android port uses a native draggable floating bubble:

- Tap the bubble to open the script panel.
- Drag the bubble to reposition it.
- Minimize the panel to hide it and return to the bubble.
- The panel uses the script's single-column layout by default.
- The transparent WebView draws board overlays but forwards board touches outside the menu and its dialogs to Chess.com.

## Adaptation architecture

The supplied JavaScript remains the analysis and interface runtime. It runs in a transparent Android WebView. A small Java adapter bridges the WebView to Chess.com's native board:

- Reads the live FEN from the native `ChessBoardView`.
- Reads player color and board orientation from native metadata, with orientation fallback.
- Supplies clock values when the app exposes readable clock views.
- Reuses the source script's `ChessMini` legal-move generator.
- Converts UCI moves into native board touch input.
- Sends the board rectangle and orientation to the transparent drawing layer.
- Allows the native board to receive touches when the user is interacting outside the panel.

The WebView loop is adjusted to 80 ms for mobile. The script defaults to a one-column panel. The rest of the userscript logic and its settings remain in the JavaScript source.

## Source-script functionality retained

The supplied script includes:

- Stockfish 19 Lite and Full, Stockfish 19 asm.js, and older Stockfish model choices.
- Maia-3 5M, 23M and 79M model options.
- Cloud, Online and Local engine modes with fallback behavior.
- Auto-analysis, principal variation, MultiPV candidates and engine focus.
- Move grading and per-side score tallies.
- Humanized move selection and timing presets.
- Auto-Move, manual move keybinds and Auto-Queue.
- Evaluation bar, arrows, board highlights and defended/undefended piece overlays.
- Lichess opening data and explorer lookup.
- Theme, panel format, advanced UI, help and language settings.

The source defaults are preserved except for the mobile-specific loop interval and single-column layout. For example, move grading and multi-best arrows remain user-configurable in the panel, matching the original script defaults.

## Native behavior notes

- Online games and bot games use the same FEN and move-input adapter.
- The script chooses moves; the Android layer only translates those UCI moves into native board touches.
- Promotion reaches the Chess.com promotion chooser; the player selects the promotion piece in the native dialog.
- Clock-dependent analysis falls back to the script's fixed-depth behavior when the native app does not expose both clocks.
- Lichess website DOM selectors and Lichess live-WebSocket capture are not used by this Android Chess.com target. The script's generic engine, book and grading code remains bundled.

## Assets and licenses

- `ChessAssistant.js`: Android-adapted copy of the user-supplied 14.5.5 userscript.
- `stockfish-19-lite-single.js` and `.wasm`: Stockfish 19.0.1 Lite runtime fetched from the version-pinned unpkg package during the build.
- Original userscript license and copyright are preserved in `chess-assistant/LICENSE.txt`.
- Android bridge details are recorded in `chess-assistant/ANDROID-ADAPTATION.txt`.

## Build

GitHub Actions workflow: **Build Android Script Chess Assistant**.

It runs JavaScript syntax checks, fetches the pinned Stockfish WebAssembly runtime, builds the Morphe bundle using `gradle buildAndroid`, checks the generated `.mpp` archive and uploads the artifact.

A successful CI build validates the bundle and its contents. It does not replace installation and runtime testing on the exact Chess.com APK.
