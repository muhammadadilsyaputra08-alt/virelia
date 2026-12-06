# Virelia — Game Engine 2D & Editor Visual untuk Android

Aplikasi Android (Kotlin, tanpa AndroidX) sesuai PRD Virelia v1.1: editor sentuh-pertama + engine 2D.

## Build
```
# lokal (Android SDK + Gradle 8.14+)
gradle assembleDebug          # app/build/outputs/apk/debug
gradle bundleRelease          # AAB
# CI: .github/workflows/virelia-build.yml (push → APK/AAB sebagai artifact)
```
Penandatanganan rilis: env `KEYSTORE_B64`, `KEYSTORE_PASS`, `KEY_ALIAS`, `KEY_PASS`.
Uji core (JVM, tanpa SDK): `build-tools/kc.sh` + `core-test/Tests.kt` → 83 uji lulus.

## Pemetaan Fitur PRD
| PRD | Implementasi |
|---|---|
| Rule-by-Demonstration | `core/Demo.kt`, mode demo di editor; kandidat aturan tidak pernah auto-apply |
| Spatial Constraints (path/zone/relation/detect) | `core/Spatial.kt` (gestur → constraint), `Runtime.kt` |
| Token-Snap + Live-Lens | `core/Tokens.kt`, `app/Composer.kt` (drag chip, type-check, preview `peek`) |
| IR bertipe + DSL Vire + type checker | `Model.kt`, `Vire.kt`, `Check.kt` (satu jalur validasi) |
| ECS, handle generasional, transform hierarki | `Runtime.kt` (World, fixed 1/60) |
| Renderer 2D, atlas, batching | `app/SceneView.kt`, `Assets.kt`, `AtlasPacker` |
| Input (touch, multi-touch, joystick, akselerometer) | `SceneView.kt`, `InputState` |
| Audio SFX + musik streaming | `Assets.kt` (SoundPool/MediaPlayer) |
| Tween/waktu, hot reload, monitor memori | `Runtime.kt`, `Panels.kt` (MemView) |
| Editor: Canvas, Inspector, Hierarchy, Rule Suggestion, Token Palette | `Editor.kt`, `Panels.kt`, `Composer.kt` |
| Undo/Redo level IR | `History.kt` (snapshot Vire, commit atomik + rollback) |
| Play-in-Place, tema Dark/High-Contrast, debug visual | `Session.kt`, `Atlas.kt`, `Pages.kt` |
| Custom Rule Library | `Panels.kt` |
| **Impor aset via SAF (wajib)** | `Assets.kt`, `Store.kt` (Probe: PNG/JPEG/WAV/OGG/MP3, metadata, duplikat, Asset Browser) |
| Struktur proyek, versioning file, ekspor | `Store.kt` (ProjectStore, Exporter: zip + workflow GitHub + README) |

## Keterbatasan (jujur)
- **APK belum dibuild di lingkungan ini** (tanpa Android SDK/jaringan). Core diverifikasi lewat uji JVM; lapisan UI Android hanya direview statis — kemungkinan perlu perbaikan kompilasi kecil saat build pertama.
- **Core berupa Kotlin murni**, bukan Rust seperti PRD (package `id.virelia.core`, portabel).
- Ekspor APK/AAB lewat GitHub Actions dan "player mode" (APK memuat `assets/game/project.json`), bukan penandatanganan di perangkat.
- Renderer memakai Canvas + atlas packing, bukan batching GPU sejati.
- Monitor memori: perkiraan + ukuran bitmap nyata.
