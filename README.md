# DriveCinema Android (Native Kotlin + Media3 ExoPlayer)

Native Android OTT player for **Google Drive** videos with:
- **Native Embedded Multi-Language Audio Switching** (`MKV` / `MP4` via Media3 ExoPlayer `Tracks`)
- **Subtitles / CC Switching**
- **144p Data Saver Quality Constraint**
- **Landscape Screen Lock** (prevents mistouches)
- **Double-Tap Left/Right** (`-10s` / `+10s`)
- **Cross-Device Watch History** (syncs with your Render server or local storage)

## How to Build the `.apk`

### Option 1: Android Studio (Local)
1. Open the `drive-cinema-android` folder in **Android Studio**.
2. Wait for Gradle sync to finish.
3. Click **Build → Build Bundle(s) / APK(s) → Build APK(s)**.

### Option 2: GitHub Actions (No Android Studio Needed)
1. Push `drive-cinema-android` to a GitHub repository (`main` branch).
2. Open the **Actions** tab → **Build Android Debug APK**.
3. Download the **`DriveCinema-debug-apk`** artifact and install `app-debug.apk` on your Android phone.
