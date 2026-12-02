# Musicar Player (Native Android)

**Musicar Player** adalah pemutar musik native Android berbasis **Kotlin**, **Material Design 3**, dan **AndroidX Media3 (ExoPlayer)** dengan dukungan pemutaran latar belakang, kontrol notifikasi media, visualizer spektrum audio, favorit, filter folder, pencarian instan, dan sleep timer.

## Fitur Utama
- **MediaStore Audio Scanner**: Otomatis mendeteksi file audio lokal (MP3, FLAC, WAV, M4A, OGG, AAC) beserta metadata & cover album.
- **Background Playback & Media Notification**: Menggunakan `MediaSessionService` & `ExoPlayer` sehingga musik tetap berjalan saat aplikasi diminimalkan atau layar terkunci.
- **Now Playing Screen & Spectrum Visualizer**: Tampilan pemutar penuh dengan visualizer gelombang audio dinamis, kontrol Shuffle, Repeat (Off / All / One), dan SeekBar interaktif.
- **Favorites, Folder Filter & Search**: Tandai lagu favorit, filter berdasarkan folder penyimpanan, dan cari judul/artis/album secara real-time.
- **Sleep Timer**: Hentikan pemutaran musik otomatis setelah 15, 30, 45, atau 60 menit.

## Cara Build APK via GitHub Actions
1. Buat repository baru di GitHub, lalu push seluruh isi folder project ini ke branch `main`.
2. Buka tab **Actions** pada repository GitHub Anda.
3. Workflow **Build Musicar Player APK** akan berjalan otomatis (atau klik **Run workflow**).
4. Setelah selesai, unduh file APK siap instal (`MusicarPlayer-Debug-APK` atau `MusicarPlayer-Release-APK`) di bagian **Artifacts**.
