# CloudCam

Camera app for the Turma do Printy account system. Login and new account creation use the same account API as the site. Captures use the `/200` life-capture routes, the user's existing AES-256-GCM data key, and the private R2 bucket.

Videos are streamed directly to the existing capture API and have a 15-minute recording limit. The API encrypts the stream with the same per-user key and stores it beside other private `/200` captures. Playback uses the authenticated private-media route. A local, downscaled WebP thumbnail is kept privately on the device for quick gallery loading.

## Recording compression

New videos are encoded directly by CameraX at a target of 30 fps in SDR. The app tries supported profiles in order: FHD (1080p) at 4,000,000 video bits/s, HD (720p) at 2,500,000 bits/s, then SD at 1,000,000 bits/s if a higher profile cannot bind with the camera preview and photo capture. Each profile uses a 16:9 aspect ratio and a matching bitrate, without falling back to 4K. Audio uses the device's normal CameraX encoding settings.

This limits the size of both the private local recording and the uploaded file without a second encoding pass. At the FHD video target, 15 seconds uses about 7.5 MB of video plus audio and MP4 overhead (roughly 8 MB total). Bitrate, frame rate and resulting quality depend on the device encoder and scene; these are targets, not hard file size or perceptual quality guarantees. Existing recordings are not recompressed.

Pending media remains in private app storage until the upload is confirmed. The transparent camera controls show the destination mode icon on the left (video while in photo mode, photo while in video mode).

## Build

From the repository root, run:

```powershell
./android/gradlew.bat -p cloudcam-android assembleDebug
```

The installable debug APK is written to `cloudcam-android/app/build/outputs/apk/debug/app-debug.apk`.
