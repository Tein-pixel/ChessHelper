# ChessHelper 0.4.0

Android chess-position assistant with on-device board detection and Stockfish analysis. Intended for practice, puzzles and games against bots.

## Current build

- Android screen capture is connected first; scanning stays idle until **Play** is pressed on the floating panel.
- Local board detection and piece-template recognition, with user-selected board orientation and cross-colour template matching.
- Optional vision fallback after a stable board change.
- Gemini is restricted to **Gemini 3.5 Flash** and **Gemini 3.5 Flash-Lite**.
- Groq vision uses Qwen 3.8 27B.
- OpenRouter can refresh its live catalog and show only free variants with image input.
- API keys are encrypted on-device with Android Keystore.
- Stockfish UCI analysis with bounded response waits, safer MultiPV parsing and board-aligned move arrows.
- High-contrast move arrows with source/destination markers, ranked labels and board clipping.
- FEN metadata tracking for sessions calibrated from the standard initial position.
- Compact charcoal/black-gray UI and translucent floating controls.

## Setup

1. Allow the floating overlay.
2. Configure one or more vision providers and choose the model in **Vision Models**.
3. Choose White or Black and press **Connect screen**.
4. Accept Android's screen-capture prompt.
5. The floating panel appears in Ready state. Press its **Play** control when you are ready to scan.
6. Tap Pause to stop reading the board, or Stop to end the session.

The OpenRouter catalog refresh filters for image input, zero prompt/completion pricing, and free model variants. Free endpoints are rate-limited and availability may change.

## Reliability improvements

- Engine output waits are time-bounded, MultiPV parsing ignores lower/upper-bound scores, and stale arrows are removed when a new search fails.
- Arrow geometry is regenerated from UCI moves when the board shifts, is resized, or changes position.
- Accessibility status expires after a short freshness window so an old GAME_OVER label cannot freeze a later game.
- The floating panel has a dedicated, larger drag target and clearer accessible labels.

## Limitations

The local piece classifier is calibrated for standard-start positions and piece themes similar to those used during calibration. The vision fallback recognizes piece placement, but image-only recognition cannot reconstruct a full move history. FEN castling, en-passant and move counters are tracked only when the session starts from the standard initial position and every subsequent move is identified. For a mid-game image import, those rights cannot be reconstructed; the app uses no castling or en-passant rights rather than inventing them, so engine lines depending on those special rights may be omitted. When a turn indicator is unavailable, the app waits rather than assuming the selected player is to move. Verify the recognised board before relying on analysis.

Use only for practice, puzzles and games against bots. Do not use engine assistance in live games against people or rated matches.

See [RESEARCH.md](RESEARCH.md), [NOTICE.md](NOTICE.md), and [LICENSE](LICENSE).


## Optional Chess.com UI reader (0.3.0)

ChessHelper can optionally enable an Android AccessibilityService limited to the Chess.com Android app package (`com.chess`). It looks for visible turn/game-status labels and stores only a normalized state (for example, WHITE_TO_MOVE or YOUR_TURN). Raw UI text is not persisted or sent to an API. The service does not click, swipe, or automate moves.

Enable it manually from **UI Reader → Enable** in ChessHelper, then select ChessHelper UI Reader in Android Accessibility settings. This permission is optional; screen capture and local board recognition continue to work without it. It only helps when Chess.com exposes useful labels in its accessibility tree.
