# CloudCam

Android camera app for the Turma do Printy account system. Captures stay in the app's private cache while they upload, then the backend optimizes them in the private R2 bucket and the app removes the temporary copy after the backend confirms success.

## Build

From the repository root, run:

```powershell
./android/gradlew.bat -p cloudcam-android assembleDebug
```

The installable debug APK is written to `cloudcam-android/app/build/outputs/apk/debug/app-debug.apk`.
