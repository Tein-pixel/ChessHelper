# ChessHelper

Android chess-position assistant with on-device board detection and Stockfish analysis. Intended for practice, puzzles and games against bots.

## Current build

- Android screen capture is connected first; scanning stays idle until **Play** is pressed on the floating panel.
- Local board detection and piece-template recognition.
- Optional vision fallback after a stable board change.
- Gemini is restricted to **Gemini 3.5 Flash** and **Gemini 3.5 Flash-Lite**.
- Groq vision uses Qwen 3.8 27B.
- OpenRouter can refresh its live catalog and show only free variants with image input.
- API keys are encrypted on-device with Android Keystore.
- Stockfish UCI analysis and thin board-aligned move arrows.
- Compact charcoal/black-gray UI and translucent floating controls.

## Setup

1. Allow the floating overlay.
2. Configure one or more vision providers and choose the model in **Vision Models**.
3. Choose White or Black and press **Connect screen**.
4. Accept Android's screen-capture prompt.
5. The floating panel appears in Ready state. Press its **Play** control when you are ready to scan.
6. Tap Pause to stop reading the board, or Stop to end the session.

The OpenRouter catalog refresh filters for image input, zero prompt/completion pricing, and free model variants. Free endpoints are rate-limited and availability may change.

## Limitations

The local piece classifier is calibrated for standard-start positions and piece themes similar to those used during calibration. The vision fallback recognizes the current piece placement; it cannot reliably infer castling rights, en-passant state, move counters, or side-to-move when the screenshot has no clear indicator. Validate positions on-device before relying on analysis.

Use only for practice, puzzles and games against bots. Do not use engine assistance in live games against people or rated matches.

See [RESEARCH.md](RESEARCH.md), [NOTICE.md](NOTICE.md), and [LICENSE](LICENSE).


## Optional Chess.com UI reader (0.3.0)

ChessHelper can optionally enable an Android AccessibilityService limited to the Chess.com Android app package (`com.chess`). It looks for visible turn/game-status labels and stores only a normalized state (for example, WHITE_TO_MOVE or YOUR_TURN). Raw UI text is not persisted or sent to an API. The service does not click, swipe, or automate moves.

Enable it manually from **UI Reader → Enable** in ChessHelper, then select ChessHelper UI Reader in Android Accessibility settings. This permission is optional; screen capture and local board recognition continue to work without it. It only helps when Chess.com exposes useful labels in its accessibility tree.
