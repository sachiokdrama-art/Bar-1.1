# OneBar

Bar status kustom gaya One UI untuk Android 8.0+ (API 26). Tampil sebagai overlay aksesibilitas yang menutupi bar status asli.

## Build lewat GitHub

1. Upload seluruh isi folder ini ke repo GitHub (termasuk folder `.github`).
2. Buka tab **Actions**, workflow **Build APK** jalan otomatis setiap push (atau jalankan manual lewat *Run workflow*).
3. Setelah selesai, unduh `OneBar-apk` dari bagian **Artifacts**.
4. Mau masuk ke halaman Releases? Push tag: `git tag v1.0 && git push --tags`.

Tidak butuh `gradlew`. Workflow memasang Gradle 8.9 sendiri.

## Pasang di HP

1. Install APK, buka OneBar.
2. Tekan **Buka setelan Aksesibilitas**, pilih OneBar, nyalakan.
   Android 13+ dan APK dari luar Play Store: kalau abu-abu, buka Info Aplikasi, titik tiga, **Izinkan setelan terbatas**.
3. Atur tema, hex, posisi, dan ikon dari layar utama. Perubahan langsung terlihat di bar.
4. Samsung: tambahkan OneBar ke **Aplikasi yang tidak pernah tidur** supaya tidak dimatikan.

## Struktur

- `BarView.kt`: render latar, jam, ikon, baterai, dan animasi (satu View = satu paket)
- `BarService.kt`: layanan aksesibilitas, window overlay, pembaca status sistem, notifikasi penjaga
- `MainActivity.kt`: layar pengaturan
- `Prefs.kt`: penyimpanan pengaturan dan nilai default
