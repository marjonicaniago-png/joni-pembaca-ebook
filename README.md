# JONI Pembaca Ebook

Aplikasi Android pembaca buku digital yang ramah pembaca layar, buatan Bang Joni.

- Format: TXT, DOCX, DOC, ODT, RTF, PDF (teks dan hasil scan lewat OCR), EPUB, FB2, MOBI tanpa DRM, HTML, MD, dan ZIP.
- Lafal per bahasa: tiap bagian kalimat dikenali bahasanya (ML Kit, tanpa internet) dan dibacakan mesin suara yang punya bahasa itu.
- Rapikan Tulisan, tiga tingkat tanda baca, Kamus Ucapan.
- Penjelajah berkas sendiri: memori internal, kartu memori, flashdisk.
- Tampilan 10 bahasa: assets/teks/<kode>.txt, diuji TeksTest.kt supaya semua kunci lengkap.
- Baca Terus: suara TTS milik aplikasi sendiri, tetap berjalan di latar belakang, dengan kontrol di notifikasi, layar kunci, dan headset.
- Posisi tersimpan otomatis, riwayat 10 buku, bookmark bernama, daftar isi otomatis, cari di buku dan di satu folder, timer tidur, Kamus Singkatan, cadangan.

## Susunan kode

- Logika.kt dan Format.kt: membaca format buku, merapikan teks, memecah per bahasa, pencarian, kamus. Murni Kotlin, diuji LogikaTest.kt dan FormatTest.kt.
- PdfBaca.kt: PDF (pdfbox-android) dan OCR (ML Kit), hasil disimpan di folder aplikasi.
- Kenali.kt: pengenal bahasa ML Kit.
- Penyimpanan.kt: penjelajah berkas dan daftar penyimpanan.
- Teks.kt: teks tampilan 10 bahasa.
- Simpan.kt: riwayat, posisi, bookmark, cadangan.
- LayananBaca.kt: layanan suara Baca Terus, notifikasi, sesi media.
- Dasar.kt: bagian layar yang dipakai bersama.
- MainActivity.kt: layar-layar.

## Membuat APK

Setiap push ke cabang main menjalankan GitHub Actions. APK hasilnya ditaruh di cabang `apk` (JONI-Pembaca-Ebook.apk), bersama status.txt dan galat.txt bila gagal.
