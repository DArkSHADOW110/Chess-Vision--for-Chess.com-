# Chess Vision

Chess Vision reads a 2D chessboard from your screen and suggests a move for practice or permitted analysis. Recognition and search run locally. Use it only where engine assistance is allowed.

## Downloads

| Platform | Installer or portable app | Release notes and source |
| --- | --- | --- |
| Windows x64 | [ChessVision.exe](https://github.com/DArkSHADOW110/Chess-Vision--for-Chess.com-/releases/download/v6.0.0/ChessVision.exe) | [Windows v6](https://github.com/DArkSHADOW110/Chess-Vision--for-Chess.com-/releases/tag/v6.0.0) |
| Android 6.0+ | [ChessVision-Android-v2.1.apk](https://github.com/DArkSHADOW110/Chess-Vision--for-Chess.com-/releases/download/android-v2.1.0/ChessVision-Android-v2.1.apk) | [Android v2.1](https://github.com/DArkSHADOW110/Chess-Vision--for-Chess.com-/releases/tag/android-v2.1.0) |

Check the SHA-256 in each release before running the download. The Android APK uses the same debug signing certificate as v1.3 for upgrade compatibility.

## Start on Android

1. Install the APK and select the colour at the bottom of the board.
2. Choose **Allow floating popup**, then **Start screen capture**. If overlays are unavailable, choose **Use notifications instead** and allow notifications.
3. Approve the Android screen sharing prompt. Open the practice board and drag the popup away from the squares.
4. If detection stalls, tap the popup and choose **Select board**. Drag between opposite corners or tap the centre of a full-width portrait board.
5. If asked, choose **My turn** or **Opponent**. Tap the preview to fold it away. Tap **×** or **Stop** in the notification to end capture.

The Android app uses its own offline Java engine with a 250 ms search target. It reuses capture buffers and recalculates matches for changed squares. Processing time depends on the phone. Protected windows, manufacturer restrictions and disabled notifications can interrupt capture or hide results.

## Start on Windows

Run the EXE, keep the full board on the primary display and choose **Share screen**. The preview marks the starting square in gold and the destination in cyan. Use **Stop** to end capture.

Stockfish 19 is the default. **Team** compares legal moves returned in time by Stockfish, Leela Chess Zero, Berserk and Ethereal. A tied vote favours Stockfish when it is among the leaders. Some engines require AVX2. See [engine sources and licences](https://github.com/DArkSHADOW110/Chess-Vision--for-Chess.com-/blob/v6.0.0/ENGINES.md).

## Board recognition

Both versions support the original Chess.com style and twelve additional Lichess piece sets. Recognition depends on the visible board and pieces. A flat, high-contrast 8×8 board works best. Keep all 64 squares visible, remove arrows and let animations finish. Unusual graphics, 3D pieces or low contrast can lead to missing or incorrect readings.

On Windows, **Select area** lets you outline the board manually. **Learn theme** accepts a reference position with all piece types. **Default theme** restores automatic style selection.

When joining midgame, confirm the bottom colour and turn. A screenshot cannot always reveal castling or en passant rights. Unknown rights are disabled. Windows also accepts a matching PGN or full FEN.

## Build the released versions

Use the matching source snapshot for [Windows v6](https://github.com/DArkSHADOW110/Chess-Vision--for-Chess.com-/tree/v6.0.0) or [Android v2.1](https://github.com/DArkSHADOW110/Chess-Vision--for-Chess.com-/tree/android-v2.1.0). Each tag contains its own build instructions. The default branch retains earlier prototype files.
