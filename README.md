# ChessHelper 0.7.0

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
- Dedicated Offline Analysis board powered by local Stockfish; paste a FEN or load the standard starting position.
- A selectable principal-variation list (up to three lines) shows the engine continuation, opponent reply, evaluation and search depth.
- Selecting a variation paints its first move as a board arrow; tactical notes are conservative and based on the engine PV (mate, capture or promotion), not invented pattern claims.
- Evaluation is normalized to White's perspective, including positions where Black is to move.
- Common online chess apps and known browsers are blocked from screen-scan suggestions; browser page contents are not inspected.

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

ChessHelper can optionally enable an Android AccessibilityService. It reads visible turn/game-status labels only from the Chess.com Android app package (com.chess). It separately tracks whether a common online chess app or known browser is foreground, storing only a boolean; it does not inspect browser page contents. Raw UI text is not persisted or sent to an API. The service does not click, swipe, or automate moves.

Enable it manually from **Safety Guard → Enable** in ChessHelper, then select ChessHelper UI Reader in Android Accessibility settings. The foreground guard covers a maintained list of common Android chess apps and browsers. It cannot guarantee detection of every third-party client or browser package, so use the app only for offline study, puzzles and games against bots. This permission is optional; screen capture and local board recognition continue to work without it. It only helps when Chess.com exposes useful labels in its accessibility tree.
