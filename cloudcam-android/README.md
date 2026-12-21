# CloudCam

Camera app for the Turma do Printy account system. Login and new account creation use the same account API as the site. Captures use the `/200` life-capture routes, the user's existing AES-256-GCM data key, and the private R2 bucket.

Videos are streamed directly to the existing capture API and have a 15-minute recording limit. The API encrypts the stream with the same per-user key and stores it beside other private `/200` captures. Playback uses the authenticated private-media route. A local, downscaled WebP thumbnail is kept privately on the device for quick gallery loading.

## Build

From the repository root, run:

```powershell
./android/gradlew.bat -p cloudcam-android assembleDebug
```

The installable debug APK is written to `cloudcam-android/app/build/outputs/apk/debug/app-debug.apk`.
