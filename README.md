# Musicar Player (Native Android)

**Musicar Player** adalah pemutar musik native Android berbasis **Kotlin**, **Material Design 3**, dan **AndroidX Media3 (ExoPlayer)** dengan real-time beat audio spectrum visualizer, pemindai lirik `.lrc` otomatis, serta tampilan full-bleed album cover art.

## Fitur Utama
- **Real-Time Audio Beat Spectrum Visualizer**: Menggunakan Android `Visualizer` FFT yang terhubung langsung ke `audioSessionId` ExoPlayer sehingga bar spektrum & peak-cap bergerak akurat mengikuti hentakan bass, vokal, dan frekuensi musik secara real-time.
- **Auto `.lrc` Lyrics Scanner & Synced Lyrics**: Otomatis memindai file `.lrc` di penyimpanan perangkat berdasarkan nama file/judul lagu, menampilkan lirik tersinkronisasi secara real-time, highlight baris aktif, serta tap-to-seek pada setiap baris lirik.
- **Full-Bleed MP3 Cover Art**: Mengekstrak thumbnail resolusi tinggi langsung dari tag ID3 MP3 (`MediaMetadataRetriever` + `MediaStore`) dan menampilkannya penuh edge-to-edge memenuhi frame pemutar.
- **Background Playback & Media Notification**: Menggunakan `MediaSessionService` & `ExoPlayer`.
- **Favorites, Folder Filter, Search & Sleep Timer**.
