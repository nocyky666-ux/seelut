# Arsitektur & Rencana Fase 1 — See LUT

## 1. Arsitektur Inti
- **Pendekatan 100% Tanpa AI:** Seluruh pemrosesan warna menggunakan matematika deterministik (float32 linear/sRGB, Fritsch-Carlson spline, interpolasi trilinear 3D LUT, 8-band HSL).
- **Single Color Pipeline (Preview == Export):** `app/src/main/res/raw/color_pipeline.frag` (GLSL ES 3.00) dijalankan melalui OpenGL ES offscreen EGL (`GlesColorRenderer.kt`) baik untuk preview interaktif (`1280px`) maupun export resolusi penuh (`JPG/PNG/WebP`).
- **C++ NDK Core (`libseelut_color.so`):** `color_core.cpp` menyediakan paritas matematika C++17 untuk pemrosesan bitmap cepat & baking LUT `.cube` (17/33/65 titik) serta fallback jika konteks GL tidak tersedia.
- **Two-Layer Liquid Glass UI:** Menggunakan `io.github.kyant0:backdrop:2.0.2`:
  - **Content Layer:** Foto yang dinilai selalu bebas dari blur/kaca (`PhotoPreviewStage`) dan panel editor memakai permukaan solid/elevated (`#161619` atau `#2B2B2D` pada Mode Akurat Warna `#808080`).
  - **Functional Chrome Layer:** Floating capsule tab bar (`LiquidGlassTabBar`), tombol bulat besar (`LiquidGlassCircleButton`), tombol kapsul (`LiquidGlassButton`), dan gelembung nilai slider (`LiquidGlassSlider`) memakai **Clear Glass** default (`92%` transparansi, `2dp` blur, `70` refraksi lensa).

## 2. Daftar Library & Lisensi
| Library | Versi | Lisensi | Fungsi |
| :--- | :--- | :--- | :--- |
| `io.github.kyant0:backdrop` | `2.0.2` | Apache 2.0 | Efek Liquid Glass (AGSL lens Android 13+, RenderEffect blur Android 12+, fallback veil <12) |
| `io.github.kyant0:shapes` | `1.2.1` | Apache 2.0 | Bentuk SDF `Capsule` / `RoundedRectangle` untuk refraksi lensa |
| `org.jetbrains.compose.*` | `1.13.0` | Apache 2.0 | UI deklaratif Compose Foundation/UI/Graphics |
| `androidx.core:core-ktx` | `1.19.1` | Apache 2.0 | Utilitas AndroidX inti |
| `androidx.activity:activity-compose` | `1.13.0` | Apache 2.0 | Edge-to-edge & SAF/Photo Picker launcher |
| `androidx.exifinterface:exifinterface` | `1.4.2` | Apache 2.0 | Orientasi foto kamera agar tidak terbalik saat dimuat |
| `junit:junit` | `4.13.2` | EPL 1.0 | Unit test JVM |

## 3. Risiko Teknis & Mitigasi
- **Akurasi Identity LUT:** Koordinat sampling 3D LUT memakai pemetaan pusat texel `(0.5 + c * (N - 1)) / N` + `GL_RGBA16F` half-float sehingga identity LUT memiliki deviasi $\le 1$ level (teruji `0` level pada C++ dan Kotlin).
- **Kompatibilitas Android 9–17:** `Backdrop` membatasi `lens()` untuk API 33+ dan `blur()` untuk API 31+, sementara `liquidGlassSurface` menambahkan rim gradient + veil pelindung otomatis pada API 28–32 serta adaptasi Reduce Motion & Power Save Mode.
- **Keterbacaan Clear Glass di Latar Terang:** Lapisan veil gelap adaptif di balik ikon & label menjaga rasio kontras tetap terbaca.
