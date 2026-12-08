# ChessHelper research and model catalogue

Last reviewed: 8 December 2026.

## Model selection

| Provider | Model | Image input | Free status / notes |
|---|---|---|---|
| Google Gemini API | `gemini-3.5-flash` | Yes | Listed as free tier in Google AI Studio pricing |
| Google Gemini API | `gemini-3.5-flash-lite` | Yes | Listed as free tier; lower-cost/lighter option |
| Groq | `qwen/qwen3.8-27b` | Yes | Listed as a free-plan vision model; rate-limited |
| OpenRouter | `nvidia/nemotron-3.5-super-vl:free` | Yes | Free image-capable variant |
| OpenRouter | `google/gemma-4-26b-a4b-it:free` | Yes | Free image-capable variant |
| OpenRouter | `nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free` | Yes | Free multimodal variant |
| OpenRouter | `openrouter/free` | Selects image-capable model | Free router can select an available model supporting image understanding |

OpenRouter's model list is refreshed in-app. It is filtered to image input, zero prompt price, zero completion price, and free variants (IDs ending in `:free`). The explicit free router is included as a convenience.

## Sources

- [Gemini 3.5 Flash model details](https://docs.cloud.google.com/gemini/platform/models/gemini/3-5-flash)
- [Gemini 3.5 Flash-Lite model details](https://docs.cloud.google.com/gemini/platform/models/gemini/3-5-flash-lite)
- [FIDE Laws of Chess](https://handbook.fide.com/chapter/E012023)
- [Chess.com Fair Play Policy](https://www.chess.com/legal/fair-play)
- [Gemini API pricing and free-tier rows](https://ai.google.dev/gemini-api/docs/pricing)
- [Groq image/vision support](https://console.groq.com/docs/vision)
- [Groq supported model IDs](https://console.groq.com/docs/models)
- [OpenRouter free models](https://openrouter.ai/collections/free-models/)
- [OpenRouter free model router](https://openrouter.ai/openrouter/free)
- [OpenRouter model-list API filters](https://openrouter.ai/docs/api/api-reference/models/get-models)
- [Nemotron 3.5 Super VL free model](https://openrouter.ai/nvidia/nemotron-3.5-super-vl:free)
- [Gemma 4 26B A4B free model](https://openrouter.ai/google/gemma-4-26b-a4b-it:free)
- [Nemotron 3 Nano Omni free model](https://openrouter.ai/nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free)

## Capture and overlay changes

- Connecting to MediaProjection no longer starts board analysis. The service begins in a paused/ready state; Play explicitly starts scanning.
- The overlay no longer paints a board-sized border or large UCI labels.
- Arrow width scales with detected square size and is capped to avoid obscuring pieces.
- Main UI text and sections were reduced; styling moved to charcoal/black-gray with a semi-transparent blurred floating panel where Android supports behind-window blur.

## Architecture decisions

- Keep frame capture, board search and Stockfish local.
- Only send the board crop to a vision provider after the board changes and remains stable.
- Use the vision model to read piece placement; keep Stockfish responsible for legal move analysis.
- Store provider keys using Android Keystore-backed AES-GCM encryption.

## Known limitations

- Template recognition is not a universal mid-game piece detector.
- Image-only piece placement does not restore castling rights, en-passant targets, half-move clock, fullmove number or move history.
- Side-to-move is only reliable when a visible turn indicator can be read; otherwise the selected player side is the fallback.
- Free provider endpoints have limits and can change availability.


## Optional Accessibility UI reader (0.3.0)

- Registered as a user-enabled Android AccessibilityService.
- The XML config filters events to the official Chess.com Android package `com.chess`.
- Inspects only visible text/content descriptions for a small allowlist of turn/game-result phrases.
- Stores normalized status codes and timestamp only; does not retain raw text.
- No gesture capability, click actions, input injection, or screen-control automation.
- The recognized turn hint is used as a recent side-to-move hint for FEN/Stockfish analysis; it expires after 4.5 seconds.
- This is supplementary. It cannot see chess pieces drawn into a custom canvas; MediaProjection/vision remains responsible for board and piece recognition.
- Accessibility must be enabled manually by the device owner in Android Settings and is not required for normal operation.


## Offline analysis and fair-play guard (0.7.0)

- A dedicated in-app FEN analysis screen runs the bundled local Stockfish engine without screen capture or cloud vision.
- MultiPV returns up to three independent candidate principal variations; tapping a variation selects its first move for board-arrow rendering.
- The full PV is presented as coordinate notation so the opponent reply and follow-up can be studied without misrepresenting later moves as if they were legal on the unchanged root board.
- UCI centipawn and mate scores are relative to the side to move in the searched position; the UI converts them to a White-centric evaluation.
- The tactical explanation is intentionally conservative: it calls out only directly supported cases such as a PV capture, promotion or forced mate. It does not claim a full fork/pin/skewer detector.
- The safety reader identifies common chess apps and browser packages from foreground window events. It reads text only inside the Chess.com Android app; it does not inspect browser pages and does not retain package names.
- The package list is not exhaustive. The app must not be used for engine assistance in live human games.

## Engine protocol note

Stockfish UCI score values use the side-to-move perspective. White-centric display must invert the sign when Black is to move. See the UCI protocol documentation:
- https://www.shredderchess.com/chess-features/uci-universal-chess-interface.html
