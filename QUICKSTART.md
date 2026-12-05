# Chess Vision

Close the old app and double-click Start Chess Vision.cmd.

Share screen and Stop control capture. Choose an installed engine from the dropdown. The move preview shows a gold source square, cyan destination, arrow and board coordinates, in the same orientation as your game. A piece name and source/destination squares are shown above it.

Included engines: Stockfish 19, Leela Chess Zero v0.32.1 (CPU DNNL with default network), Berserk 14, and legacy free Ethereal (reports 13.07). AlphaZero is not bundled; no official Windows engine/model package was found. This app does not label Leela as AlphaZero. Use Add .exe for another trusted UCI engine; keep that engine's weights and DLLs beside it. Imported paths are saved locally in engine-settings.json. A GPU Leela build can be imported separately; this bundled Leela build uses CPU, not CUDA.

Engines stay loaded between moves to reduce restart/weight-loading delays. The analysis budget is 0.45 seconds per changed position, with shorter capture/stability intervals. First-use initialization, recognition and UI overhead add to that budget, so this is not a guaranteed end-to-end latency. Switching engines discards old results; Stop and Close shut down the engine session. Engine choice does not guarantee wins or avoidance of platform detection.

Keep the full board visible on the primary screen, with your pieces at the bottom. Click Share screen. White/Black and the current turn are detected automatically from the initial position or the first two played half-moves. If you are Black, the app waits for White, or gives your reply if White has already moved. Suggestions appear only on your turn.

Keep the app beside the board. Stop ends capture. After moving or resizing the game window, share again. To join mid-game, click Share screen with the full board visible. If prompted, click the button for your color at the bottom and whose turn it is. Tracking continues from there. To include exact castling and en passant rights, paste the current PGN or full FEN instead.

Share screen finds flat 8-by-8 boards with alternating colors. For textured backgrounds or a missed grid, use Select area and drag tightly around the 64 squares. For a different piece style, open a separate reference board with the same pieces in their starting position. Click Learn theme, select its squares, confirm the bottom color and accept the starting FEN. A reference with all twelve piece types and a matching FEN also works. Return to the current game and share it. The app saves the reference beside the executable and reloads it on startup. Default theme restores the bundled pieces. It processes captures locally. Use for practice and permitted analysis.
