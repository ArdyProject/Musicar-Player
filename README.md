# Musicar Player 🎵

Music player Android native (Kotlin) sederhana: memutar lagu dari penyimpanan perangkat,
dengan foreground service, notifikasi playback, seekbar, next/previous.

## Fitur
- Memindai semua file audio di perangkat (MediaStore)
- Putar / jeda / next / previous
- Seekbar dengan progress real-time
- Foreground service + notifikasi playback
- Permission runtime (Android 13+ READ_MEDIA_AUDIO)

## Tech Stack
- Kotlin, MVVM-lite, ViewBinding
- MediaPlayer + ForegroundService
- GitHub Actions: build APK otomatis (debug + release)

## Cara Build Lokal
```bash
./gradlew assembleDebug
```

## GitHub Actions
Setiap push ke branch `main` otomatis mem-build APK.
Download artefak APK di tab **Actions** → run terbaru → **Artifacts**.

## Struktur
```
app/src/main/java/com/musicar/player/
├── MainActivity.kt    # UI + permission + daftar lagu
├── MusicService.kt    # Foreground service pemutar musik
├── AudioAdapter.kt    # RecyclerView adapter
└── Song.kt            # Model data
```
