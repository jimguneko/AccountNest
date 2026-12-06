# AccountNest Ultimate — 1.7 (Open Source, Gratis)

**Dikembangkan oleh Jimmy × Muse.**
Powered by Meta Muse.

Wadah multi-akun berbasis WebView untuk Android: simpan banyak akun web
(AI, media sosial, Google, keuangan, kerja, dan lain-lain) dalam satu
aplikasi. Tiap akun dibuka di WebView dengan **sesi login terpisah**, jadi
bisa login banyak akun layanan yang sama sekaligus tanpa tercampur.

> **Gratis & open source (MIT).** Slot unlimited, tanpa lisensi, tanpa
> paywall, tanpa iklan, tanpa server, tanpa akun. Data hanya di HP.
> Aplikasi ini **TIDAK menyimpan password** — login dilakukan di situs
> resmi tiap layanan, di dalam WebView slot masing-masing.

## Fitur

- **Slot unlimited** — tambah akun sebanyak-banyaknya; satu layanan bisa
  punya banyak akun (varian), masing-masing dengan sesi login sendiri
  (WebView Multi-Profile `slot_<id>`)
- **50+ preset layanan** — AI, Media Sosial, Akun, Keuangan, Kerja,
  Belanja, Hiburan, Belajar, Berita — plus kategori bebas
- **Browser di dalam slot** — JavaScript, zoom, file chooser, unduh file
  di aplikasi dengan pemilih "Save as" (pilih folder, nama file asli bisa
  di-rename, ketuk Simpan baru unduhan dimulai — termasuk unduhan blob:
  dari situs seperti muse.ai yang dialirkan per 1 MB supaya file besar
  tidak membuat aplikasi force close, sesi login slot ikut — tanpa perlu izin penyimpanan), kembali/maju/reload, progress bar. Tanpa
  address bar, tanpa tab, tanpa mode desktop
- **Kunci aplikasi** — sidik jari, PIN, atau pola (grid 3x3, min. 4 titik).
  Hanya saat pertama buka aplikasi; bisa dimatikan/dinyalakan sepenuhnya
  dari menu tanpa hapus data. Pola disimpan sebagai hash SHA-256+salt
- **Backup / restore ZIP yang membawa sesi login** — restore di HP lain
  biasanya langsung login tanpa isi username/password lagi. Tombol manual
  reset sesi: per slot ("Keluar sesi") + global "Reset Semua Sesi"
- **Keamanan** — Safe Browsing + HTTPS-only + tolak SSL error; blokir
  pelacak/iklan per slot (opsional); peringatan bila halaman password
  beda domain; `debuggable=false`, `allowBackup=false`,
  `usesCleartextTraffic=false`
- **14 tema UI** — langsung berubah tanpa restart, tersimpan di pengaturan
  dan ikut tercadangkan di backup; warna per slot tetap berlaku di semua
  tema; pengaturan ukuran font (Kecil / Normal / Besar)
- **Pencarian global** (nama/label/kategori/URL); swipe kanan favorit,
  swipe kiri hapus, tahan kartu untuk edit; sortir (favorit, abjad,
  terakhir dibuka, paling sering dibuka, terbaru)
- **Widget Home Screen** (akun favorit, ketuk langsung buka); pengingat
  sesi 30 hari (notifikasi lokal, tanpa server)
- **Ekspor daftar layanan** (TXT, tanpa sesi); proxy HTTP/SOCKS5 per slot;
  login passkey (WebAuthn); upload multi-file + ambil foto dari kamera
- **Layout responsif** — HP segala resolusi, tablet 10 & 14 inch, portrait
  + landscape; bahasa Indonesia / English

**Yang sengaja TIDAK ada:** simpan/isi password otomatis, auto-login,
server/cloud, iklan, pembelian dalam aplikasi.

## Build

Butuh Android SDK (compileSdk 35, build-tools 36.0.0) + JDK 17+.

```bash
export ANDROID_HOME=/path/to/android-sdk
./gradlew assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

## Install

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Package: `id.tuah.accountnest`. **Penting:** ini identitas aplikasi yang
baru (paket + kunci penandatangan baru) — jadi aplikasi lama harus
di-uninstall dulu sebelum memasang versi ini; tidak bisa update langsung.
Sesi login bisa dipindah lewat backup ZIP dari aplikasi lama.

> **Backup ZIP membawa sesi login** (daftar slot + data profil WebView
> per slot: cookies, local storage). Restore di HP lain biasanya langsung
> login tanpa isi username/password lagi. Jujur: sebagian layanan bisa
> tetap minta login ulang karena mengikat sesi ke perangkat / 2FA — itu
> di luar kendali aplikasi. **File backup berisi sesi aktif: simpan di
> tempat aman, jangan dibagikan.**

## Lisensi

MIT — lihat `LICENSE`. Bebas dipakai, diubah, dan dibagikan.
