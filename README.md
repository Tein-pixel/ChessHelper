# ChessHelper

Android floating chess assistant for practice, puzzles and games against bots.

## Current MVP

- Android MediaProjection capture with a foreground service.
- Automatic square-board localization and local piece-template classification.
- Vision API fallback after a stable board change: Gemini model sequence, then OpenAI, Groq and OpenRouter.
- API keys encrypted with Android Keystore.
- Stockfish UCI engine and move arrows in a draggable floating panel.
- ARM64 and ARMv7 Android build workflow.

## Setup

1. Open in Android Studio or download GitHub Actions APK artifacts.
2. Grant Display over other apps.
3. Configure one or more Vision API keys in AI vision providers & API keys.
4. Start from the standard board position where possible, select your side and approve screen capture.
5. ChessHelper tracks stable screen changes and analyzes confirmed positions locally.

Vision is a fallback, not a continuous stream. For best local recognition, calibrate from the standard starting position. For arbitrary mid-game positions, vision may recognize piece placement but cannot reliably reconstruct all FEN metadata such as castling rights or en-passant state.

## Fair play

Use only for practice, puzzles and games against bots. Do not use engine assistance in live games against people or rated games.

See RESEARCH.md, NOTICE.md and LICENSE for research and attribution.
