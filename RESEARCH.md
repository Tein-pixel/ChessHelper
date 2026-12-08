# ChessHelper repository research

Research date: 8 December 2026.

| Repository | Relevant ideas / components | License decision |
|---|---|---|
| Sethdsai/opencheps | Android MediaProjection, square-board localization, local template piece classifier, FEN validation, move-change analyzer, Stockfish UCI, floating panel and arrow overlay | MIT; Android foundation adapted with attribution |
| hhhhhahajnzannzj/chess-helper | Undo/new game, edit board, review, think-time, eco mode, tutorial and board controls | No project-wide license found; ideas only, no source copied |
| dimasikson/chess-board-detector | CPU chessboard localization and FEN pipeline | No license found; architecture only |
| hari3mo/pic2fen | Image-to-FEN vision workflow | No license found; architecture only |
| farvath/ChessCognito | Vision-based chess scoresheet recognition | No license found; architecture only |
| DmitriyB51/Computer-Vision-Chess-Analysis | YOLO piece detection, board reconstruction, FEN and Stockfish | No license found; architecture only |
| AmineTouihri/Chessboard-to-FEN-Converter-computer-vision | Image-to-FEN conversion | Non-standard/no clear reusable license; no source copied |

## Design decisions

- Screen capture and local board recognition stay on-device.
- Sample at a modest rate and confirm stable board changes before invoking remote vision.
- Send a board crop, not a full-screen video stream.
- Stockfish remains the move calculator; vision providers only identify the board.
- Store API keys encrypted with Android Keystore.
- Try configured Gemini models in order, then configured OpenAI, Groq and OpenRouter vision models.
- Validate every recognized board before asking Stockfish to analyze it.

## Known MVP limitations

- The local template classifier is calibrated from the standard starting position and current piece theme; it is not a general-purpose classifier for arbitrary mid-game boards.
- The remote vision fallback reads piece placement only. It does not reliably infer castling rights, en-passant targets, move counters or side-to-move when no turn indicator is visible. It therefore cannot claim a fully accurate FEN for every arbitrary position.
- The first remote recognition defaults to the selected user side when side-to-move is unknown; subsequent changed positions infer mover from board differences where possible.
- Initial Android target is API 26+ with ARM64 and ARMv7 builds.
- Intended use: practice, puzzles and games against bots, not live games against people or rated matches.
