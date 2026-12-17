# Chess Vision for Android 2.1

Android 6.0 or later. Install the APK, open Chess Vision and select the color at the bottom of your 2D practice board. Allow the floating popup, tap **Start screen capture**, and approve Android's sharing prompt. Switch to the board and drag the popup clear of the squares. For an ambiguous midgame, tap the popup and choose **My turn** or **Opponent**. Tap **×** or use the capture notification to stop.

If the popup stays on **Looking for board**, tap its text and choose **Select board**. Drag diagonally between opposite corners of the 64 squares. For a portrait board that fills the screen width, tap the centre where the four middle squares meet. Tap the banner to cancel. If the popup says **Pieces unclear**, move it off the grid and choose a high-contrast 2D theme. Restart sharing to clear a fixed selection.

If a device blocks floating windows, select **Use notifications instead** before starting capture. Open the notification shade to read the move and use the notification actions to confirm the turn or stop capture. This mode displays text.

The mini board follows the selected orientation and marks the source, destination and direction of the move. Tap the mini board to fold it away, or use **Show mini board** to reopen it. If tracking is interrupted, confirm the turn from the popup once the new position is visible.

Automatic recognition compares the original style and 12 additional Lichess piece sets across a flat, alternating 8×8 board. The app fits grid edges, caches unchanged squares and reuses frame buffers. Low contrast, heavy textures, 3D pieces, animations, arrows and overlays can prevent a reliable reading. Try a high-contrast 2D theme or a larger board. Midgame setup starts with unknown castling and en passant rights disabled. The offline engine searches up to five half-moves with a 250 ms search target, with extra analysis for captures and check. Capture frames are processed in memory. Android may hide content that the other app protects from screen capture.

Use only for practice or analysis where engines are allowed. The Android build uses its own offline Java search. Windows engines are separate. This APK uses the same local debug certificate as v1.3 for upgrade compatibility. It contains no native engine libraries. Device manufacturers may restrict screen recording, overlays, background services or notifications.

## Build

Open this directory in Android Studio or run `gradle :app:assembleDebug` with JDK 17, Gradle 8.9 and Android SDK 35. The APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.

On Windows, `.\build-local.ps1` also builds using just JDK 17 and the Android SDK Platform and Build Tools 35. Set `JAVA_HOME` and `ANDROID_HOME` first. The script uses the Android debug keystore and writes `build/local/ChessVision-Android.apk`.

The compiled feature bank is included in app/src/main/assets/styles.bin. It is sufficient to build the APK. The optional tools/pack_styles.py converter expects the v6 Windows snapshot in a sibling chess-vision directory and uses Python, Pillow and NumPy. See STYLES.txt in assets for references. The tests directory contains the engine checks and an Android runtime reader harness for external test fixtures.

