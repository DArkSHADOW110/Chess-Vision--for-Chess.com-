# Chess Vision for Android

Android 6.0 or later. Install the APK, open Chess Vision and select the color at the bottom of your 2D practice board. Allow the floating popup, tap **Start screen capture**, and approve Android's sharing prompt. Switch to the board and drag the popup clear of the squares. For an ambiguous midgame, tap the popup and choose **My turn** or **Opponent**. Tap **×** or use the capture notification to stop.

If a device blocks floating windows, select **Use notifications instead** before starting capture. Open the notification shade to read the move and use the notification actions to confirm the turn or stop capture. This mode displays text.

The mini board follows the selected orientation and marks the source, destination and direction of the move. Tap the mini board to fold it away, or use **Show mini board** to reopen it. If tracking is interrupted, confirm the turn from the popup once the new position is visible.

Automatic recognition supports flat, alternating square colors and the bundled piece style. Midgame setup starts with unknown castling and en passant rights disabled. The offline engine searches up to five half-moves within a short time budget, with extra analysis for captures and check. Capture frames are processed in memory. Android may hide content that the other app protects from screen capture.

Open this directory in Android Studio or run `gradle :app:assembleDebug` with JDK 17, Gradle 8.9 and Android SDK 35. The APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.

On Windows, `.\build-local.ps1` also builds using just JDK 17 and the Android SDK Platform and Build Tools 35. Set `JAVA_HOME` and `ANDROID_HOME` first. The script uses the Android debug keystore and writes `build/local/ChessVision-Android.apk`.
