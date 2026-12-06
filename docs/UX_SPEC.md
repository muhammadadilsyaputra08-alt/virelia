# Virelia — UX Spec untuk Konstruksi UI (v1.0)

Satuan: dp (1 art px = 2 dp). Referensi layar 360x780 dp. Semua target sentuh >= 48 dp (nyaman 56 dp). Safe area (status bar, notch, gesture bar) selalu di-inset.

## 1. Layar & layout
**Editor Portrait** (atas ke bawah): status 24 · top bar 48 (menu, judul scene, undo, redo, Play) · Scene Canvas (fleksibel) · tool bar 48 (select, move, pan, path, zone, relation, demo) · bottom sheet (peek 96 / half 50% / full 92%) · bottom nav 56 (Scene, Hirarki, Inspektur, Aset, Vire).
**Editor Landscape**: canvas kiri-penuh; dock kanan 320 dp (Inspektur/Hirarki/Aset sebagai tab); tool bar vertikal 48 dp di kiri; token composer sebagai sheet bawah setinggi 50%.
**Demonstration Mode**: `demo_frame` mengelilingi canvas, `rec_pill` kiri atas, tool bar diganti Stop/Batal; Rule Suggestion Panel naik sebagai sheet setelah Stop.
**Rule Suggestion Panel**: kartu kandidat (`panel_raised`), tiap kartu: target entity, kondisi, aksi, perubahan properti, status validasi (`ic_valid/warning/error`), tombol Terima (primary) / Edit (secondary) / Tolak (ghost/danger). Rule ambigu tidak pernah auto-apply.
**Token Composer**: tab Token | Aturan | Vire. Baris komposisi (slot bertipe) + baris palet 6 kategori (chip 24x24 dp-unit = 48 dp, glyph di tengah).
**Asset Browser**: back, search, tab Gambar/Audio/Atlas, grid 3 kolom (thumb 64 dp), panel hasil import, meter memori, FAB Import. Lihat `mockup_asset_browser_dark.png`.
**Vire Code**: editor mono 13 sp; saat keyboard muncul, sheet turun ke peek dan baris simbol cepat (`( ) { } . : =`) menempel di atas keyboard; error sintaks ditandai `ic_error` + garis bawah, tidak ada perubahan parsial ke runtime.
**Play-in-Place**: overlay menyembunyikan editor; sentuhan hanya ke runtime; tombol Stop (`ic_stop`) 56 dp di pojok yang tidak bentrok joystick.
**Export/Settings**: daftar berkartu (`panel`), toggle (`toggle_*`), tema (`ic_contrast`) Dark default / High-Contrast.

## 2. Pemetaan state ke sprite
| Elemen | State -> sprite |
|---|---|
| Token chip | idle `chip_<tipe>_normal` · tekan `_pressed` · diseret `_held` (+ Live-Lens) · tidak kompatibel `_blocked` (hatch + dashed) |
| Slot | kosong `slot_<tipe>_empty` · kompatibel `_compatible` (solid, tint teal) · tidak kompatibel `_incompatible` (hatch merah + dashed) |
| Tombol | `btn_{primary,secondary,danger}_{normal,pressed,disabled}` |
| Tool aktif | `iconbtn_selected` (bar bawah = penanda non-warna) · tekan `iconbtn_pressed` |
| Fokus aksesibilitas | `focus_ring` di atas elemen apa pun |
| Field | `field_normal/focus/error` (error: garis bawah tebal) |
| Zona | `zone_safe` titik · `zone_hazard` garis miring · `zone_trigger` strip · `zone_detect` silang (pola beda, tidak hanya warna) |
| Aset | `ph_image/audio/broken/loading` · thumbnail asli menggantikan placeholder |

## 3. Token-Snap (state machine)
`idle -> pressed (80 ms) -> held` (chip terangkat, Live-Lens muncul 100 ms) `-> over_slot` (kompatibel: slot `_compatible`; tidak: `_incompatible` + toast alasan tipe, mis. "vec2 tidak cocok dengan string") `-> drop` (valid: snap 120 ms, IR diperbarui; invalid: kembali ke asal, IR tidak berubah)`. Chip tipe tak kompatibel pada slot aktif otomatis tampil `_blocked` di palet.
Live-Lens: nama entity, properti, nilai runtime, tipe, status validitas, konteks ekspresi; tail menunjuk target; posisinya menghindari jari (di atas titik sentuh, balik ke bawah bila mepet tepi).

## 4. Gesture (PRD 7.2)
Tap/long-press pilih (long-press memilih di antara objek bertumpuk) · 1 jari seret = pindah · pinch = zoom · 2 jari seret = pan. Koordinat constraint disimpan di ruang scene; zoom/pan tidak mengubah data. Gesture editor dipisah dari input gameplay.

## 5. Alur Import Aset (wajib)
Asset Browser -> Import (FAB) -> Android file picker (SAF) -> validasi per file (akses, format, integritas, metadata, duplikat) -> panel **Hasil import** per file (`ic_valid` / `ic_warning` / `ic_error` + alasan) -> aset valid muncul dengan thumbnail. Gagal tidak membuat entri. Salinan masuk `assets/` proyek; referensi memakai ID internal.
Teks galat (Indonesia): "Format tidak didukung", "File rusak atau tidak bisa dibaca", "Izin akses ditolak", "Nama duplikat: ganti nama atau timpa?".
Empty state: ikon `ic_assets` besar + "Belum ada aset" + tombol Import.

## 6. Memory monitor
`meter_track` + 6 `meter_fill_*` (runtime solid, editor miring, aset titik, tekstur horizontal, audio vertikal, scene catur). Legenda selalu tampil teks; warna bukan satu-satunya pembeda. Peringatan >85% budget: `ic_warning` + teks.

## 7. Motion & aksesibilitas
Durasi: press 80, snap 120, lens 100, panel 200 ms; "Kurangi gerak" -> semua 0 ms. Teks isi >= 12 sp; label chip 12 sp bold. TalkBack: tiap chip/slot punya label "<tipe> <nama>, <state>". Informasi penting selalu punya penanda non-warna (bentuk, pola, ikon, teks).

## 8. Z-order
scene_canvas < grid < zones < paths/relations < entity gizmos < debug overlay < demo_frame < tool bar < bottom sheet < token drag layer < live lens < toast < scrim < modal.
