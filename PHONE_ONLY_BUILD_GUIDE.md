# Swing Music Android v2 — phone-only build guide

This is a native Android source project. It uses AndroidX Media3 ExoPlayer + MediaSessionService for background playback and system media controls.

## What is implemented in source
- Native Android app (Kotlin)
- Android target SDK 36 / compile SDK 36
- Media3 ExoPlayer hosted inside MediaSessionService
- Android media session notification and lock-screen controls
- Local audio selection using Android's document picker
- Direct HTTPS stream playback
- Jamendo track search using a Client ID entered by the user
- GitHub Actions workflow to build a debug APK in the cloud
- Optional signed AAB workflow when signing secrets are configured

## Build from an Android phone
1. Create or sign in to a GitHub account.
2. Create a new repository named `SwingMusic`.
3. Upload the contents of this ZIP into the repository root (not the ZIP file itself).
4. Open the repository's **Actions** tab and enable workflows if GitHub asks.
5. Run **Swing Music Android build** using **Run workflow**.
6. Wait for the `debug-apk` job to finish, open its Artifacts section, and download `swing-music-debug-apk`.
7. Extract the APK on your phone and install it. Android may ask you to allow installs from your browser or file manager.

## Jamendo
Get a Client ID from https://developer.jamendo.com/ and enter it in the app's Jamendo Client ID field. Keep credentials private. Review Jamendo's API and music licensing rules before distribution.

## Signed AAB
A Play Store release must be signed. Create and safely store your own upload keystore. Add these GitHub repository Actions secrets:
- `KEYSTORE_BASE64` — base64 contents of your upload keystore
- `SIGNING_STORE_PASSWORD`
- `SIGNING_KEY_ALIAS`
- `SIGNING_KEY_PASSWORD`

Then run the workflow again. The signed AAB job runs only when `KEYSTORE_BASE64` is present. Never send your keystore or passwords in chat or commit them to GitHub.

## Real-device test checklist
- Install debug APK on your Android phone.
- Play a local audio file, press Home, lock the screen, and verify audio continues.
- Verify lock-screen and notification controls: play/pause, previous, next.
- Connect Bluetooth headphones and test headset controls.
- Test a permitted HTTPS stream on Wi-Fi and mobile data.
- Test Jamendo with your own Client ID.
- Test interruptions (phone call, alarm), unplugging headphones, and stopping playback.
- Check Android battery restrictions and manufacturer-specific background limits.

## Honest status
The source project and cloud workflow are prepared, but this environment has not run Gradle, generated an APK/AAB, or tested on a physical phone. The GitHub Actions run and phone test are still required. The starter UI is intentionally simple; polish, artwork, persistent playlists, richer library scanning, error handling, accessibility, and a final privacy/legal review remain before Play Store release.
