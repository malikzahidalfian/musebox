# MuseBox Android

Aplikasi Android native untuk mengelola banyak akun **muse.ai** di HP tanpa login ulang.

## Cara Kerja Isolasi Akun
- Menggunakan **AndroidX WebKit Multi-Profile** (`WebViewCompat.setProfile` + `ProfileStore`).
- Setiap profil (`Muse 01`, `Muse 02`, dst.) memiliki penyimpanan cookie, `localStorage`, dan sesi login sendiri yang terpisah di HP.
- Pindah akun cukup tekan **← Ganti Akun** lalu buka profil lainnya — sesi akun sebelumnya tetap tersimpan.
- Menghapus profil otomatis menghapus seluruh cookie & sesi login milik profil tersebut.

## Fitur
- Tambah profil satuan atau **⚡ Buat Banyak** sekaligus (hingga 100 profil).
- Catatan email/akun per profil + pencarian cepat.
- **Upload file** langsung dari galeri HP ke `muse.ai`.
- Tombol **PC / HP** untuk beralih antara tampilan Mobile dan Desktop.
- **Domain Guard** opsional agar browser tetap fokus di `muse.ai` & halaman login resminya.

---

## Cara Build Menjadi File `.apk`

### Cara 1: Gratis via GitHub Actions (Tanpa Install Android Studio di Laptop)
1. Buat repository baru di GitHub (boleh **Private**).
2. Upload seluruh isi folder `musebox-android` ke repository tersebut (termasuk folder `.github`).
3. Buka tab **Actions** di GitHub → klik workflow **Build MuseBox Android APK** → klik **Run workflow** (atau otomatis jalan saat push ke `main`).
4. Tunggu ~2–3 menit sampai hijau, lalu download file **`MuseBox-Android-APK`** (`app-debug.apk`).
5. Kirim file `.apk` ke HP Android teman-teman dan install.

### Cara 2: Build Lokal di Laptop (Android Studio / Gradle)
1. Install **JDK 17** dan **Android Studio** (atau Android SDK Command-line Tools).
2. Buka folder `musebox-android` di Android Studio.
3. Pilih menu **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
4. File `.apk` akan muncul di `app/build/outputs/apk/debug/app-debug.apk`.

## Syarat di HP Android
- Android 7.0 (API 24) atau lebih baru.
- Pastikan aplikasi **Android System WebView** di Google Play Store sudah versi terbaru agar fitur Multi-Profile aktif penuh.
