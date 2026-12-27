package com.bangjoni.pembacaebook

import android.Manifest
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.provider.Settings
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.style.LocaleSpan
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import java.io.File
import java.io.FileNotFoundException
import java.util.Locale

class MainActivity : DasarActivity() {
    companion object {
        const val K_BERKAS = 1
        const val K_FOLDER = 2
        const val K_FOLDER_CARI = 3
        const val K_SIMPAN_TXT = 4
        const val K_SIMPAN_CADANGAN = 5
        const val K_BACA_CADANGAN = 6
        const val K_IZIN = 7
        const val K_VOLUME = 8
        const val K_BENDA_SIMPAN = 9
        const val K_BENDA_BACA = 10
        const val K_SUARA = 11
        const val BATAS_UKURAN = 100L * 1024 * 1024
        val JENIS_SAMBUNG = setOf("txt", "text", "pdf", "rtf", "doc", "")
    }

    var posBaca = 0
    var hasilCari: List<Temuan> = emptyList()
    var indeksCari = -1
    var kataCari = ""
    var layarBacaAktif = false
    // Kamera yang sedang menyala di layar Baca dari Kamera.
    var kameraAktif: Kamera? = null
    var layarSimpanAktif = false
    var menungguIzin = false
    var teksUntukDisimpan = ""
    // Isi berkas (Word, PDF, EPUB, dan lainnya) yang menunggu tempat simpan dipilih.
    var berkasUntukDisimpan: ByteArray? = null
    // Berkas yang dibuka dari aplikasi lain sebelum pengguna masuk: dibuka setelah masuk.
    var niatTertunda: Intent? = null

    private val pantauSimpan = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            val pasang = i?.action == Intent.ACTION_MEDIA_MOUNTED
            umumkan(if (pasang) t("simpan.tersambung") else t("simpan.dilepas"))
            if (layarSimpanAktif) tangan.postDelayed({ if (layarSimpanAktif) segarkan() }, 800)
        }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Laporan.pasang(this)
        val f = IntentFilter()
        listOf(Intent.ACTION_MEDIA_MOUNTED, Intent.ACTION_MEDIA_UNMOUNTED, Intent.ACTION_MEDIA_REMOVED, Intent.ACTION_MEDIA_BAD_REMOVAL, Intent.ACTION_MEDIA_EJECT)
            .forEach { f.addAction(it) }
        f.addDataScheme("file")
        try {
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(pantauSimpan, f, Context.RECEIVER_EXPORTED) else registerReceiver(pantauSimpan, f)
        } catch (e: Exception) {
        }
        keAwal { beranda() }
        tanganiNiat(intent)
        // Pemeriksaan pembaruan otomatis, paling sering sekali sehari, diam-diam bila sudah terbaru.
        if (Pembaruan.perluPeriksa(this) && Pembaruan.alamatUji == null) tangan.postDelayed({ periksaPembaruan(true) }, 3000)
        setelahMasuk(false)
    }

    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        setIntent(i)
        tanganiNiat(i)
    }

    override fun onResume() {
        super.onResume()
        kameraAktif?.lanjut()
        lanjutPembaruanSetelahIzin()
        if (menungguIzin && Penyimpanan.izinSemua(this)) {
            menungguIzin = false
            ganti { layarPenyimpanan() }
        }
    }

    override fun onRequestPermissionsResult(k: Int, p: Array<out String>, h: IntArray) {
        super.onRequestPermissionsResult(k, p, h)
        if (k == K_IZIN_KAMERA) {
            hasilIzinKamera(h.isNotEmpty() && h[0] == android.content.pm.PackageManager.PERMISSION_GRANTED)
            return
        }
        if (k == K_IZIN && Penyimpanan.izinSemua(this)) {
            menungguIzin = false
            ganti { layarPenyimpanan() }
        }
    }

    private fun tanganiUji(i: Intent): Boolean {
        // Masuk dengan akun uji buatan GitHub (token dibuat dengan kunci admin, hanya berlaku di emulator uji).
        var adaUji = false
        i.getStringExtra("uji_masuk")?.let { segar ->
            i.removeExtra("uji_masuk")
            adaUji = true
            Thread {
                try {
                    Awan.masukUji(this, segar)
                    android.util.Log.i("JONIAWAN", "uji: masuk akun uji uid=${Awan.uid(this)}")
                    runOnUiThread { setelahMasuk(true) }
                } catch (e: Exception) {
                    android.util.Log.i("JONIAWAN", "uji: masuk gagal ${e.message}")
                }
            }.start()
        }
        if (i.getBooleanExtra("uji_bantu", false)) {
            i.removeExtra("uji_bantu")
            Bantu.atur(this, true)
            android.util.Log.i("JONIAWAN", "uji: bantu dinyalakan, aktif=${Bantu.aktif(this)}")
        }
        if (i.getBooleanExtra("uji_tarik", false)) {
            i.removeExtra("uji_tarik")
            tangan.postDelayed({ tarikPersetujuan() }, 5000)
            return true
        }
        if (i.getBooleanExtra("uji_mogok", false)) {
            i.removeExtra("uji_mogok")
            Thread {
                Thread.sleep(4000)
                throw IllegalStateException("Uji mogok JONI: laporan mogok otomatis")
            }.start()
            return true
        }
        i.getStringExtra("uji_masalah")?.let { m ->
            i.removeExtra("uji_masalah")
            tangan.postDelayed({ kirimLaporanMasalah(m, "uji: baris laporan kamera") {} }, 6000)
            return true
        }
        if (i.getBooleanExtra("uji_pusat", false)) {
            i.removeExtra("uji_pusat")
            Thread { android.util.Log.i("JONIAWAN", "uji: pengaturan " + (if (Pusat.segarkan(this)) "terbaca ai=${Pusat.boleh(this, "ai")} bantu=${Pusat.boleh(this, "bantu")}" else "gagal")) }.start()
            return true
        }
        i.getStringExtra("uji_pembaruan_url")?.let { u ->
            i.removeExtra("uji_pembaruan_url")
            Pembaruan.alamatUji = u
            tangan.postDelayed({ periksaPembaruan(false) }, 1500)
            return true
        }
        if (i.getBooleanExtra("uji_ocr", false)) {
            i.removeExtra("uji_ocr")
            Kamera.siapkanPengenal(this) { android.util.Log.i("JONIKAMERA", "uji: $it") }
            Thread {
                val b = android.graphics.Bitmap.createBitmap(900, 400, android.graphics.Bitmap.Config.ARGB_8888)
                val c = android.graphics.Canvas(b)
                c.drawColor(android.graphics.Color.WHITE)
                val p = android.graphics.Paint().apply { color = android.graphics.Color.BLACK; textSize = 60f; isAntiAlias = true }
                c.drawText("Bismillah selamat membaca", 40f, 150f, p)
                c.drawText("Uang Rp 50.000", 40f, 280f, p)
                for (k in 1..12) {
                    val h = Kamera.barisDari(Kamera.bacaTulisan(b))
                    android.util.Log.i("JONIKAMERA", "uji baca ke-$k: " + (if (h.isEmpty()) "kosong, galat=" + Kamera.galatTulisan else h.joinToString(" | ")))
                    if (h.isNotEmpty()) break
                    Thread.sleep(10000)
                }
            }.start()
            return true
        }
        i.getStringExtra("uji_kamera")?.let { m ->
            i.removeExtra("uji_kamera")
            if (i.getBooleanExtra("uji_buku", false)) {
                val h1 = Kamera.halamanUji("Halaman satu", listOf("Ilmu adalah cahaya yang", "menerangi hati manusia", "dan jalan kehidupan kita", "setiap hari tanpa henti", "maka belajarlah dengan", "sabar dan tekun selalu", "agar hidup penuh berkah"))
                val h2 = Kamera.halamanUji("Halaman dua", listOf("Sabar itu indah sekali", "orang yang sabar akan", "mendapat pahala besar", "jangan mudah menyerah", "teruslah berusaha keras", "dan berdoa kepada Allah", "semoga dimudahkan urusan"))
                Kamera.gambarUji = h1
                Thread { Thread.sleep(40000); android.util.Log.i("JONIKAMERA", "uji: halaman dibalik"); Kamera.gambarUji = h2 }.start()
            }
            fun muatUji(p: String): android.graphics.Bitmap? = try {
                val b = android.graphics.BitmapFactory.decodeFile(p)
                val sk = minOf(1f, 640f / maxOf(b.width, b.height))
                if (sk < 1f) android.graphics.Bitmap.createScaledBitmap(b, (b.width * sk).toInt(), (b.height * sk).toInt(), true) else b
            } catch (e: Throwable) {
                android.util.Log.i("JONIKAMERA", "uji: gambar gagal dibuka $p: $e")
                null
            }
            i.getStringExtra("uji_ajari_gambar")?.let { p ->
                muatUji(p)?.let { b ->
                    val nama = i.getStringExtra("uji_ajari_nama") ?: "benda uji"
                    BendaSaya.daftar(this).clear()
                    android.util.Log.i("JONIKAMERA", "uji: ajari $nama, ${ajariDariGambar(nama, b)} sidik")
                }
            }
            i.getStringExtra("uji_gambar")?.let { p -> muatUji(p)?.let { Kamera.gambarUji = it } }
            i.getStringExtra("uji_gambar2")?.let { p ->
                val detik = i.getIntExtra("uji_ganti", 25)
                Thread {
                    Thread.sleep(detik * 1000L)
                    muatUji(p)?.let {
                        android.util.Log.i("JONIKAMERA", "uji: gambar diganti $p")
                        Kamera.gambarUji = it
                    }
                }.start()
            }
            if (i.getBooleanExtra("uji_buku_kolom", false)) Kamera.gambarUji = Kamera.halamanDuaKolom()
            if (i.getBooleanExtra("uji_tabel", false)) Kamera.gambarUji = Kamera.halamanUji("DAFTAR HARGA", listOf("Beras 5 kg   Rp 75.000",
                "Gula 1 kg   Rp 18.000", "Minyak 2 L   Rp 36.000", "Telur 1 kg   Rp 28.000", "Kopi 200 g   Rp 15.000"))
            if (i.getBooleanExtra("uji_uang", false)) Kamera.gambarUji = Kamera.halamanUji("THE UNITED STATES OF AMERICA", listOf("FEDERAL RESERVE NOTE", "ONE HUNDRED DOLLARS", "100"))
            i.getStringExtra("uji_ai")?.let { prefs.edit().putString("kamera_ai", it).apply() }
            prefs.edit().putBoolean("kamera_gambar", i.getBooleanExtra("uji_gambar", false)).apply()
            if (i.getBooleanExtra("uji_ai_palsu", false)) {
                Ai.palsu = { p ->
                    when {
                        p == Ai.PERINTAH_UANG -> "USD 100"
                        p.startsWith("You are reading text aloud") -> "Daftar harga, 5 baris, kolom Barang dan Harga\n1. Barang: Beras 5 kg; Harga: Rp 75.000\n" +
                            "2. Barang: Gula 1 kg; Harga: Rp 18.000\n3. Barang: Minyak 2 L; Harga: Rp 36.000\n4. Barang: Telur 1 kg; Harga: Rp 28.000\n5. Barang: Kopi 200 g; Harga: Rp 15.000"
                        p.startsWith("You help a blind person find") -> "ADA\nx=left\ny=middle\ndistance=near\nDompet cokelat ada di atas meja, sebelah kiri gelas."
                        p.startsWith("Here is the text") -> "Ringkasan: halaman ini mengajak kita belajar dengan sabar."
                        p.startsWith("You are the eyes") -> "Di depan ada meja kayu cokelat, di atasnya piring putih. Dinding di belakang berwarna krem." +
                            (if (p.contains("TAG:")) "\nTAG: wooden table | meja kayu | brown" else "")
                        else -> "Halaman satu\nIlmu adalah cahaya yang\nmenerangi hati manusia\ndan jalan kehidupan kita\nsetiap hari tanpa henti\nmaka belajarlah dengan\nsabar dan tekun selalu\nagar hidup penuh berkah\n[GAMBAR] Lampu minyak yang menyala"
                    }
                }
            } else Ai.palsu = null
            val tanyaSetelah = i.getIntExtra("uji_tanya", 0)
            if (tanyaSetelah > 0) Thread {
                Thread.sleep(tanyaSetelah * 1000L)
                android.util.Log.i("JONIKAMERA", "uji: memicu Tanya AI")
                runOnUiThread { ujiTanyaKamera?.invoke(); ujiTanyaSekitar?.invoke() }
            }.start()
            if (m in MODE_KAMERA) tangan.postDelayed({ mulaiKamera(m, null, false) }, 1500)
            if (m == MODE_CARI) i.getStringExtra("uji_cari")?.let { q -> tangan.postDelayed({ cariDariTeks(q) }, 1500) }
            return true
        }
        return adaUji
    }

    private fun tanganiNiat(i: Intent?) {
        if (i == null) return
        // Untuk uji otomatis: hanya berlaku di emulator Android, tidak pernah di HP sungguhan.
        val emulator = android.os.Build.HARDWARE == "ranchu" || android.os.Build.HARDWARE == "goldfish" || android.os.Build.PRODUCT.contains("sdk_gphone")
        if (emulator && tanganiUji(i)) return
        if (i.getBooleanExtra("ke_baca", false)) {
            i.removeExtra("ke_baca")
            val b = Buku.aktif ?: return
            if (LayananBaca.kunciBuku == b.kunci) posBaca = LayananBaca.posisi
            if (layarBacaAktif) segarkan() else bukaLayarBuku()
            return
        }
        tanganiNiatLuar(i)
    }

    fun tanganiNiatLuar(i: Intent) {
        if (i.action == Intent.ACTION_VIEW) {
            if (!Awan.masuk(this) || !Bantu.setuju(this)) {
                niatTertunda = Intent(i)
                i.action = Intent.ACTION_MAIN
                return
            }
            val u = i.data ?: return
            i.action = Intent.ACTION_MAIN
            try {
                contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (e: Exception) {
            }
            muatBuku(u, namaBerkas(u), "", -1)
        }
    }

    override fun onPause() {
        super.onPause()
        kameraAktif?.jeda()
        if (layarBacaAktif) simpanPosisiBaca()
    }

    override fun onDestroy() {
        LayananBaca.padaUbah = null
        try {
            unregisterReceiver(pantauSimpan)
        } catch (e: Exception) {
        }
        super.onDestroy()
    }

    // =====================================================================
    // Beranda
    // =====================================================================

    // Wajib masuk dengan akun Google sekali; sesudah itu aplikasi tetap bisa dipakai tanpa internet.
    // Lalu perjanjian pemakaian (kontribusi pelatihan) wajib disetujui sekali.
    fun beranda() = if (!Awan.masuk(this)) layarMasuk() else if (!Bantu.setuju(this)) layarPerjanjian() else berandaUtama()

    fun berandaUtama(): Unit = tampil("JONI Pembaca Ebook") {
        val r = Simpan.riwayat(this@MainActivity).firstOrNull()
        if (r != null) {
            val pos = Simpan.posisi(this@MainActivity, r.kunci)
            kartu(t("beranda.lanjutkan"), t("beranda.lanjutkan_isi", r.judul, Logika.persen(pos, r.total)), R.drawable.ic_buku) { bukaCatatan(r, -1) }
        }
        if (LayananBaca.berjalan) {
            tombol(t("beranda.hentikan"), R.drawable.ic_henti) {
                LayananBaca.kirim(this@MainActivity, LayananBaca.BERHENTI)
                tangan.postDelayed({ segarkan() }, 500)
            }
        }
        tombol(t("beranda.jelajahi"), R.drawable.ic_folder) { jelajah() }
        tombol(t("kamera.judul"), R.drawable.ic_kamera) { pindah { layarKameraMenu() } }
        tombol(t("beranda.riwayat"), R.drawable.ic_riwayat) { pindah { layarRiwayat() } }
        tombol(t("beranda.bookmark"), R.drawable.ic_bookmark) { pindah { layarSemuaTanda() } }
        tombol(t("beranda.cari_folder"), R.drawable.ic_cari) { mulaiCariFolder() }
        tombol(t("beranda.pengaturan"), R.drawable.ic_pengaturan) { pindah { layarPengaturan() } }
        tombol(t("akun.judul"), R.drawable.ic_kartu) { pindah { layarAkun() } }
        tombol(t("beranda.petunjuk"), R.drawable.ic_bantuan) { pindah { layarPetunjuk() } }
        tombol(t("beranda.tentang"), R.drawable.ic_info) { pindah { layarTentang() } }
    }

    // =====================================================================
    // Pemilih bawaan HP dan hasilnya
    // =====================================================================

    @Suppress("DEPRECATION")
    fun mulaiAktivitas(i: Intent, kode: Int) {
        try {
            startActivityForResult(i, kode)
        } catch (e: Exception) {
            pesan(t("umum.gagal"), t("galat.pemilih"))
        }
    }

    fun pilihBerkas() = mulaiAktivitas(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), K_BERKAS)

    fun pilihFolder(kode: Int) = mulaiAktivitas(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), kode)

    fun buatBerkas(kode: Int, jenis: String, nama: String) {
        mulaiAktivitas(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(jenis).putExtra(Intent.EXTRA_TITLE, nama), kode)
    }

    @Deprecated("Cara lama tanpa pustaka tambahan")
    // Di layar kamera buku: tombol volume memotret (bila dinyalakan di Pengaturan Arahan).
    override fun dispatchKeyEvent(e: android.view.KeyEvent): Boolean {
        val aksi = tombolVolumeKamera
        if (aksi != null && (e.keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP || e.keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN)) {
            if (e.action == android.view.KeyEvent.ACTION_DOWN && e.repeatCount == 0) aksi()
            return true
        }
        return super.dispatchKeyEvent(e)
    }

    override fun onActivityResult(kode: Int, hasil: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(kode, hasil, data)
        if (kode == K_SUARA) {
            val f = padaSuaraCari
            padaSuaraCari = null
            if (hasil == RESULT_OK) f?.invoke(data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull())
            return
        }
        if (hasil != RESULT_OK) return
        val u = data?.data ?: return
        when (kode) {
            K_BERKAS -> {
                izinTetap(u)
                muatBuku(u, namaBerkas(u), "", -1)
            }
            K_FOLDER, K_FOLDER_CARI -> {
                izinTetap(u)
                prefs.edit().putString("folder_dok", u.toString()).apply()
                val akar = SimpulDok.akar(u)
                if (kode == K_FOLDER) pindah { layarFolder(akar) } else pindah { layarCariFolder(akar) }
            }
            K_VOLUME -> {
                izinTetap(u)
                val p = penyimpananMenunggu
                penyimpananMenunggu = null
                val s = SimpulDok.akar(u)
                val nama = p?.nama ?: s.nama
                if (p != null) prefs.edit().putString("pohon_" + p.kunci, u.toString()).apply()
                if (menungguUntukCari) pindah { layarCariFolder(s, nama) } else pindah { layarFolder(s, nama) }
            }
            K_SIMPAN_TXT -> {
                val isi = berkasUntukDisimpan
                if (isi != null) tulisBytesKe(u, isi, t("simpan.berkas_berhasil")) else tulisKe(u, teksUntukDisimpan, t("simpan.txt_berhasil"))
                berkasUntukDisimpan = null
            }
            K_SIMPAN_CADANGAN -> tulisKe(u, Simpan.cadangan(this), t("cadangan.berhasil"))
            K_BENDA_SIMPAN -> tulisBytesKe(u, BendaSaya.keJson(BendaSaya.daftar(this)).toByteArray(Charsets.UTF_8), t("benda.cadangan_berhasil"))
            K_BENDA_BACA -> try {
                val n = BendaSaya.pulihkan(this, String(bacaByte(u), Charsets.UTF_8))
                pesan(t("benda.judul"), t("benda.dipulihkan", n))
            } catch (e: Throwable) {
                pesan(t("umum.gagal"), t("benda.pulihkan_gagal"))
            }
            K_BACA_CADANGAN -> try {
                val n = Simpan.pulihkan(this, Logika.dekodeTeks(bacaByte(u)))
                pesan(t("cadangan.dipulihkan"), t("cadangan.dipulihkan_isi", n))
            } catch (e: Throwable) {
                pesan(t("umum.gagal"), pesanGalat(e))
            }
        }
    }

    private fun izinTetap(u: Uri) {
        try {
            contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: Exception) {
        }
    }

    private fun tulisBytesKe(u: Uri, isi: ByteArray, berhasil: String) {
        try {
            contentResolver.openOutputStream(u, "w")?.use { it.write(isi) } ?: throw FileNotFoundException()
            umumkan(berhasil)
        } catch (e: Throwable) {
            pesan(t("umum.gagal"), pesanGalat(e))
        }
    }

    private fun tulisKe(u: Uri, teks: String, berhasil: String) {
        try {
            contentResolver.openOutputStream(u, "w")?.use { it.write(teks.toByteArray(Charsets.UTF_8)) } ?: throw FileNotFoundException()
            umumkan(berhasil)
        } catch (e: Throwable) {
            pesan(t("umum.gagal"), pesanGalat(e))
        }
    }

    fun namaBerkas(u: Uri): String {
        if (u.scheme == "file") return File(u.path ?: "buku").name
        try {
            contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.let { if (it != "") return it }
            }
        } catch (e: Exception) {
        }
        return Uri.decode(u.lastPathSegment ?: "buku").substringAfterLast('/')
    }

    fun bacaByte(u: Uri): ByteArray {
        if (u.scheme == "file") {
            val f = File(u.path ?: "")
            if (!f.exists()) throw FileNotFoundException()
            if (f.length() > BATAS_UKURAN) throw IllegalArgumentException(t("galat.terlalu_besar"))
            return f.readBytes()
        }
        try {
            contentResolver.query(u, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0) && c.getLong(0) > BATAS_UKURAN) throw IllegalArgumentException(t("galat.terlalu_besar"))
            }
        } catch (e: IllegalArgumentException) {
            throw e
        } catch (e: Exception) {
        }
        return contentResolver.openInputStream(u)?.use { it.readBytes() } ?: throw FileNotFoundException()
    }

    fun pesanGalat(e: Throwable): String = when {
        e is PdfTerkunci -> t("galat.pdf_kunci")
        e.message == "DRM" -> t("galat.drm")
        e is SecurityException -> t("galat.izin_hilang")
        e is FileNotFoundException -> t("galat.tidak_ada")
        e is OutOfMemoryError -> t("galat.terlalu_besar")
        e is java.util.zip.ZipException -> t("galat.rusak")
        else -> e.message ?: t("umum.gagal")
    }

    // =====================================================================
    // Membuka buku
    // =====================================================================

    fun muatBuku(u: Uri, nama: String, entri: String, baris: Int, kata: String = "") {
        val j = Logika.jenis(if (entri != "") entri else nama)
        if (j in Logika.JENIS_BELUM) {
            pesan(t("galat.belum_judul"), t("galat.belum_isi", j.uppercase()))
            return
        }
        val d = tunggu(t("buka.tunggu"))
        val kunci = Simpan.kunci(u.toString(), entri)
        Thread {
            try {
                val data = bacaByte(u)
                if (j == "zip" && entri == "") {
                    val daftar = Logika.zipDaftar(data).filter { Logika.jenis(it) in Logika.JENIS_BUKU }
                    runOnUiThread {
                        d.dismiss()
                        if (daftar.isEmpty()) pesan(t("zip.kosong_judul"), t("zip.kosong_isi")) else pindah { layarIsiZip(u, nama, daftar) }
                    }
                    return@Thread
                }
                if (j !in Logika.JENIS_BUKU && j != "zip" && Logika.biner(data)) throw IllegalArgumentException(t("galat.belum_isi", j.uppercase()))
                val isiData = if (entri != "") Logika.zipAmbil(data) { it == entri }[entri] ?: throw FileNotFoundException() else data
                if (j == "pdf") {
                    val pdf = PdfBaca.ambilSimpanan(this, kunci, isiData.size) ?: PdfBaca.baca(this, isiData).also {
                        PdfBaca.simpan(this, kunci, isiData.size, it)
                    }
                    val kosong = pdf.halamanKosong
                    if (Ai.aktif(this) && kosong.isNotEmpty()) {
                        val bisaBaca = pdf.halaman.size - kosong.size
                        if (bisaBaca == 0) {
                            // Semua halaman berupa gambar: beberapa halaman awal dibaca AI dulu, sisanya di latar.
                            val awal = PdfBaca.halamanRusak(pdf).take(2)
                            runOnUiThread {
                                d.dismiss()
                                jalankanAi(u, nama, entri, isiData, pdf, awal, -1)
                            }
                            return@Thread
                        }
                        selesaiMuat(u, nama, entri, PdfBaca.keIsi(pdf), "pdf", baris, kata, d)
                        return@Thread
                    }
                    if (!pdf.sudahOcr && kosong.size >= maxOf(2, pdf.halaman.size / 5)) {
                        runOnUiThread {
                            d.dismiss()
                            tanyaOcr(u, nama, entri, isiData, pdf, baris, kata)
                        }
                        return@Thread
                    }
                    selesaiMuat(u, nama, entri, PdfBaca.keIsi(pdf), "pdf", baris, kata, d)
                    return@Thread
                }
                selesaiMuat(u, nama, entri, Logika.dariByte(if (entri != "") entri else nama, isiData), j, baris, kata, d)
            } catch (e: Throwable) {
                runOnUiThread {
                    d.dismiss()
                    pesan(t("buka.gagal"), pesanGalat(e))
                }
            }
        }.start()
    }

    // Dijalankan di utas latar: merapikan, mengenali bahasa utama, lalu membuka layar baca.
    private fun selesaiMuat(u: Uri, nama: String, entri: String, isi: Isi, jenis: String, barisMinta: Int, kata: String, d: AlertDialog?, asliBaris: Int = -1) {
        val kunci = Simpan.kunci(u.toString(), entri)
        val tampil = if (prefs.getBoolean("rapikan", true)) Format.rapikanIsi(isi, jenis in JENIS_SAMBUNG) else isi
        // asliBaris: baris di teks asli yang harus dituju, dicari padanannya di teks yang sudah dirapikan.
        val baris = if (asliBaris >= 0 && asliBaris < isi.baris.size && tampil.baris.isNotEmpty()) {
            val kira = (asliBaris.toLong() * tampil.baris.size / maxOf(1, isi.baris.size)).toInt()
            Format.relokasi(tampil.baris, kira, isi.baris[asliBaris].trim().take(30))
        } else barisMinta
        val bahasa = Simpan.bahasaBuku(this, kunci).ifEmpty { Kenali.bahasaBuku(tampil.baris, Teks.kode) }
        runOnUiThread {
            d?.dismiss()
            if (tampil.baris.isEmpty()) pesan(t("buka.kosong_judul"), t("buka.kosong_isi"))
            else bukaIsi(u, nama, entri, isi, tampil, jenis, bahasa, baris, kata)
        }
    }

    fun bukaIsi(u: Uri, nama: String, entri: String, asli: Isi, isi: Isi, jenis: String, bahasa: String, baris: Int, kata: String) {
        val kunci = Simpan.kunci(u.toString(), entri)
        if (LayananBaca.berjalan && LayananBaca.kunciBuku != kunci) LayananBaca.kirim(this, LayananBaca.BERHENTI)
        val cat = Catatan(kunci, nama, u.toString(), entri, isi.baris.size, System.currentTimeMillis())
        val baru = BukuAktif(cat, asli, isi, jenis, bahasa)
        Buku.aktif = baru
        Thread { baru.bahasaAda = Kenali.bahasaDalam(isi.baris, bahasa) }.start()
        Simpan.catatRiwayat(this, cat)
        posBaca = when {
            baris >= 0 -> baris
            LayananBaca.berjalan && LayananBaca.kunciBuku == kunci -> LayananBaca.posisi
            else -> Format.relokasi(isi.baris, Simpan.posisi(this, kunci), Simpan.posisiTeks(this, kunci))
        }.coerceIn(0, isi.baris.size - 1)
        kataCari = kata
        hasilCari = if (kata != "") Logika.cari(isi.baris, kata) else emptyList()
        indeksCari = hasilCari.indexOfFirst { it.baris == posBaca }
        bukaLayarBuku()
    }

    fun bukaCatatan(c: Catatan, baris: Int) {
        val a = Buku.aktif
        if (a != null && a.kunci == c.kunci) {
            Simpan.catatRiwayat(this, Catatan(c.kunci, c.nama, c.uri, c.entri, a.isi.baris.size, System.currentTimeMillis()))
            posBaca = when {
                baris >= 0 -> baris
                LayananBaca.berjalan && LayananBaca.kunciBuku == c.kunci -> LayananBaca.posisi
                else -> Format.relokasi(a.isi.baris, Simpan.posisi(this, c.kunci), Simpan.posisiTeks(this, c.kunci))
            }.coerceIn(0, a.isi.baris.size - 1)
            bukaLayarBuku()
            return
        }
        muatBuku(Uri.parse(c.uri), c.nama, c.entri, baris)
    }

    fun layarIsiZip(u: Uri, nama: String, daftar: List<String>) {
        tampilDaftar(t("zip.judul", nama), daftar.sortedWith(Format.urutAlami).map { e ->
            Baris(e, { muatBuku(u, nama, e, -1) }, ucap = e + ", " + Logika.jenis(e).uppercase(), ikon = R.drawable.ic_dokumen)
        }, saring = true)
    }

    // ---------- PDF hasil scan ----------

    fun tanyaOcr(u: Uri, nama: String, entri: String, data: ByteArray, pdf: HasilPdf, baris: Int, kata: String) {
        val kosong = pdf.halamanKosong.size
        val n = pdf.halaman.size
        val isi = ArrayList<Pilihan>()
        isi.add(Pilihan(R.drawable.ic_ai, t("ai.baca_dengan_ai")) {
            if (!Ai.ada(this)) {
                pesan(t("ai.belum_ada_kunci"), t("ai.belum_ada_kunci_isi")) { pindah { layarAi() } }
            } else jalankanAi(u, nama, entri, data, pdf, PdfBaca.halamanRusak(pdf), -1)
        })
        PdfBaca.SKRIP.forEach { s -> isi.add(Pilihan(R.drawable.ic_rapikan, t("ocr.skrip_$s")) { jalankanOcr(u, nama, entri, data, pdf, s, baris, kata) }) }
        if (kosong < n) isi.add(Pilihan(R.drawable.ic_buku, t("ocr.tanpa")) {
            Thread { selesaiMuat(u, nama, entri, PdfBaca.keIsi(pdf), "pdf", baris, kata, null) }.start()
        })
        pesan(t("ocr.judul"), t("ocr.penjelasan", kosong, n)) { menu(t("ocr.pilih_tulisan"), isi) }
    }

    fun jalankanOcr(u: Uri, nama: String, entri: String, data: ByteArray, pdf: HasilPdf, skrip: String, baris: Int, kata: String) {
        val kunci = Simpan.kunci(u.toString(), entri)
        var batal = false
        val tv = TextView(this)
        tv.textSize = 18f
        tv.setPadding(dp(24), dp(16), dp(24), dp(8))
        tv.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        tv.text = t("ocr.mulai")
        val d = AlertDialog.Builder(this).setTitle(t("ocr.judul")).setView(tv).setCancelable(false)
            .setNegativeButton(t("umum.batal")) { _, _ -> batal = true }.show()
        var terakhir = 0L
        Thread {
            try {
                val berkas = PdfBaca.berkasUntuk(this, if (entri == "") u else Uri.EMPTY, data)
                PdfBaca.ocr(berkas, pdf, skrip, { k ->
                    val kini = System.currentTimeMillis()
                    if (kini - terakhir > 3000 || k.ke == 1) {
                        terakhir = kini
                        runOnUiThread { tv.text = if (k.menunggu) t("ocr.unduh") else t("ocr.kemajuan", k.ke, k.dari) }
                    }
                }, { batal })
                if (batal) {
                    runOnUiThread { umumkan(t("ocr.dibatalkan")) }
                    return@Thread
                }
                pdf.sudahOcr = true
                PdfBaca.simpan(this, kunci, data.size, pdf)
                runOnUiThread { d.dismiss() }
                selesaiMuat(u, nama, entri, PdfBaca.keIsi(pdf), "pdf", baris, kata, null)
            } catch (e: Throwable) {
                runOnUiThread {
                    d.dismiss()
                    pesan(t("ocr.gagal"), t("ocr.gagal_isi") + "\n\n" + (e.message ?: ""))
                }
            }
        }.start()
    }

    // ---------- Bantuan AI (Gemini atau Groq) ----------

    // ---------- AI di latar: halaman rusak diperbaiki sambil buku dibaca ----------

    private var statusAi: TextView? = null
    private val aiSudahCek = HashSet<String>()
    @Volatile
    private var aiLatarId = 0
    @Volatile
    private var aiLatarKunci = ""
    @Volatile
    private var aiLatarKe = 0
    @Volatile
    private var aiLatarDari = 0
    @Volatile
    private var aiLatarTunggu = 0

    fun labelSakelarAi() = t("ai.sakelar") + ": " + (if (Ai.nyala(this) && Ai.ada(this)) t("umum.nyala") else t("umum.mati"))

    private fun teksAiLatar(b: BukuAktif): String =
        if (aiLatarKunci == b.kunci && aiLatarDari > 0) t("ai.latar_status", aiLatarKe, aiLatarDari) +
            (if (aiLatarTunggu > 0) ". " + t("ai.menunggu_kuota", aiLatarTunggu) else "") else ""

    private fun segarkanStatusAi() {
        val b = Buku.aktif ?: return
        statusAi?.let {
            val s = teksAiLatar(b)
            it.text = s
            it.visibility = if (s.isEmpty()) View.GONE else View.VISIBLE
        }
    }

    fun sakelarAi() {
        if (Ai.nyala(this) && Ai.ada(this)) {
            Ai.aturNyala(this, false)
            aiLatarId++
            aiLatarKunci = ""
            umumkan(t("ai.sakelar_mati"))
            if (layarBacaAktif) segarkan()
            return
        }
        if (!Ai.ada(this)) {
            Ai.aturNyala(this, true)
            pesan(t("ai.belum_ada_kunci"), t("ai.belum_ada_kunci_isi")) { pindah { layarAi() } }
            return
        }
        Ai.aturNyala(this, true)
        aiSudahCek.clear()
        umumkan(t("ai.sakelar_nyala"))
        if (layarBacaAktif) segarkan()
    }

    // Dipanggil saat layar baca tampil: bila AI menyala, halaman rusak buku PDF ini dikerjakan di latar.
    private fun cobaAiLatar() {
        val b = Buku.aktif ?: return
        if (b.jenis != "pdf") return
        val perluPeta = petaHal?.kunci != b.kunci
        val perluAi = Ai.aktif(this) && b.kunci !in aiSudahCek && aiLatarKunci != b.kunci
        if (!perluPeta && !perluAi) return
        if (perluAi) aiSudahCek.add(b.kunci)
        Thread {
            try {
                val data = dataBukuAktif(b)
                val pdf = PdfBaca.ambilSimpanan(this, b.kunci, data.size) ?: PdfBaca.baca(this, data)
                aturPeta(b.kunci, pdf)
                runOnUiThread { if (Buku.aktif?.kunci == b.kunci) infoPosisi?.text = teksInfo(b) }
                if (!perluAi) return@Thread
                val daftar = PdfBaca.halamanRusak(pdf)
                if (daftar.isNotEmpty()) runOnUiThread {
                    if (Buku.aktif?.kunci == b.kunci) mulaiAiLatar(Uri.parse(b.catatan.uri), b.catatan.entri, data, pdf, daftar)
                }
            } catch (e: Throwable) {
            }
        }.start()
    }

    private fun mulaiAiLatar(u: Uri, entri: String, data: ByteArray, pdf: HasilPdf, daftar: List<Int>, hanya: String? = null, manual: Boolean = false) {
        val kunci = Simpan.kunci(u.toString(), entri)
        val id = ++aiLatarId
        aiLatarKunci = kunci
        aiLatarKe = 0
        aiLatarDari = daftar.size
        umumkan(t("ai.latar_mulai", daftar.size))
        segarkanStatusAi()
        Thread {
            var jadi = 0
            var galat: Throwable? = null
            var terakhirSusun = 0L
            var tanpaTulisan = 0
            var dipakai = ""
            try {
                val berkas = PdfBaca.berkasUntuk(this, if (entri == "") u else Uri.EMPTY, data)
                jadi = PdfBaca.ai(this, berkas, pdf, daftar, { k ->
                    if (k.penyedia != "") dipakai = k.penyedia
                    if (k.tungguDetik < 0) {
                        tanpaTulisan++
                        return@ai
                    }
                    aiLatarKe = k.ke
                    aiLatarTunggu = k.tungguDetik
                    runOnUiThread { segarkanStatusAi() }
                }, { id != aiLatarId }, {
                    PdfBaca.simpan(this, kunci, data.size, pdf)
                    val kini = System.currentTimeMillis()
                    if (kini - terakhirSusun > 15000) {
                        terakhirSusun = kini
                        perbaruiBuku(kunci, pdf)
                    }
                }, hanya)
            } catch (e: Throwable) {
                galat = e
            }
            val masih = id == aiLatarId
            if (masih) aiLatarKunci = ""
            if (jadi > 0) perbaruiBuku(kunci, pdf)
            runOnUiThread {
                segarkanStatusAi()
                if (masih) {
                    val g = galat
                    if (manual) {
                        // Dijalankan sendiri oleh pengguna: hasilnya selalu dilaporkan dalam jendela, termasuk pesan galat lengkap.
                        when {
                            g != null -> pesan(t("ai.gagal"), pesanGalatAi(g))
                            jadi == 0 && tanpaTulisan > 0 -> pesan(t("ai.judul_proses"), t("ai.tanpa_tulisan", Ai.nama(dipakai.ifEmpty { hanya ?: Ai.utama(this) })))
                            else -> pesan(t("ai.judul_proses"), t("ai.manual_selesai", jadi, Ai.nama(dipakai.ifEmpty { hanya ?: Ai.utama(this) })) +
                                (if (tanpaTulisan > 0) " " + t("ai.tanpa_tulisan_n", tanpaTulisan) else ""))
                        }
                    } else if (g != null) umumkan(t("ai.latar_gagal") + " " + pesanGalatAi(g).substringBefore("\n"))
                    else umumkan(t("ai.latar_selesai", jadi))
                }
            }
        }.start()
    }

    // Menyusun ulang buku yang sedang dibuka dari hasil AI, tanpa memutus bacaan: posisi dicari padanannya.
    private fun perbaruiBuku(kunci: String, pdf: HasilPdf) {
        aturPeta(kunci, pdf)
        val asli = PdfBaca.keIsi(pdf)
        val b0 = Buku.aktif ?: return
        if (b0.kunci != kunci) return
        val tampil = if (prefs.getBoolean("rapikan", true)) Format.rapikanIsi(asli, "pdf" in JENIS_SAMBUNG) else asli
        if (tampil.baris.isEmpty()) return
        runOnUiThread {
            val b = Buku.aktif ?: return@runOnUiThread
            if (b.kunci != kunci) return@runOnUiThread
            val lama = b.isi.baris
            fun pindahkan(p: Int): Int {
                if (lama.isEmpty()) return 0
                val x = p.coerceIn(0, lama.size - 1)
                val kira = (x.toLong() * tampil.baris.size / lama.size).toInt()
                return Format.relokasi(tampil.baris, kira, lama[x].trim().take(30))
            }
            val posBaru = pindahkan(posBaca)
            val suaraIni = LayananBaca.kunciBuku == kunci && (LayananBaca.berjalan || LayananBaca.bicara)
            val suaraBaru = if (suaraIni) pindahkan(LayananBaca.posisi) else -1
            b.isiAsli = asli
            b.isi = tampil
            posBaca = posBaru
            if (suaraIni) LayananBaca.posisi = suaraBaru.coerceIn(0, tampil.baris.size - 1)
            infoPosisi?.text = teksInfo(b)
        }
    }

    // Tombol "Pilih Penyimpanan" di bawah tombol Kembali pada layar baca.
    private fun pasangTombolPenyimpanan() {
        tambahKepala = { kepala ->
            kepala.addView(buatTombol(t("baca.pilih_penyimpanan"), W.KARTU, W.TEKS, R.drawable.ic_hp) {
                simpanPosisiBaca()
                keAwal { beranda() }
                if (Penyimpanan.izinSemua(this)) pindah { layarPenyimpanan() } else pindah { layarIzin() }
            }, jarak(6))
        }
    }

    // Data PDF buku yang sedang dibuka, beserta hasil bacaannya yang tersimpan.
    private fun dataBukuAktif(b: BukuAktif): ByteArray {
        val u = Uri.parse(b.catatan.uri)
        val data = bacaByte(u)
        return if (b.catatan.entri != "") Logika.zipAmbil(data) { it == b.catatan.entri }[b.catatan.entri] ?: throw FileNotFoundException() else data
    }

    // Perkiraan nomor halaman PDF (mulai 0) dari baris yang sedang dibaca.
    private fun halamanKini(b: BukuAktif, pdf: HasilPdf): Int = halamanPada(b, posBaca, Format.gabungHalaman(pdf.halaman).second).coerceAtLeast(0)

    // Nomor halaman PDF (mulai 0) untuk baris tampilan ke-pos; -1 bila tidak diketahui.
    private fun halamanPada(b: BukuAktif, pos: Int, awal: IntArray): Int {
        val asli = b.isiAsli.baris
        if (asli.isEmpty() || b.isi.baris.isEmpty() || awal.isEmpty()) return -1
        val p = pos.coerceIn(0, b.isi.baris.size - 1)
        val kira = (p.toLong() * asli.size / b.isi.baris.size).toInt()
        val i = Format.relokasi(asli, kira, b.isi.baris[p].trim().take(20))
        var hal = 0
        for (x in awal.indices) if (awal[x] <= i) hal = x
        return hal
    }

    private class PetaHal(val kunci: String, val awal: IntArray, val ai: Set<Int>)

    @Volatile
    private var petaHal: PetaHal? = null

    private fun aturPeta(kunci: String, pdf: HasilPdf) {
        petaHal = PetaHal(kunci, Format.gabungHalaman(pdf.halaman).second, HashSet(pdf.halamanAi))
    }

    // ---------- membandingkan tulisan asli dan hasil AI ----------

    private var bandingData: ByteArray? = null
    private var bandingPdf: HasilPdf? = null

    fun bukaHalamanAi() {
        val b = Buku.aktif ?: return
        val d = tunggu(t("buka.tunggu"))
        Thread {
            try {
                val data = dataBukuAktif(b)
                val pdf = PdfBaca.ambilSimpanan(this, b.kunci, data.size) ?: PdfBaca.baca(this, data)
                runOnUiThread {
                    d.dismiss()
                    bandingData = data
                    bandingPdf = pdf
                    if (pdf.halamanAi.isEmpty() && pdf.tolakAi.isEmpty()) pesan(t("ai.diperbaiki_judul"), t("ai.diperbaiki_kosong"))
                    else pindah { layarHalamanAi() }
                }
            } catch (e: Throwable) {
                runOnUiThread {
                    d.dismiss()
                    pesan(t("buka.gagal"), pesanGalat(e))
                }
            }
        }.start()
    }

    fun layarHalamanAi() {
        val pdf = bandingPdf ?: return
        val semua = (pdf.halamanAi + pdf.tolakAi).sorted()
        tampilDaftar(t("ai.diperbaiki_judul"), semua.map { h ->
            val ket = if (h in pdf.halamanAi) t("ai.diperbaiki_oleh", Ai.nama(pdf.penyediaAi[h] ?: Ai.GEMINI)) else t("ai.dikembalikan")
            val label = t("baca.halaman_pdf", h + 1) + ", " + ket
            Baris(label, { pindah { layarBanding(h) } }, ucap = label, ikon = R.drawable.ic_ai)
        }) {
            teks(t("ai.diperbaiki_petunjuk"), W.REDUP, 15f)
        }
    }

    fun ucapkanBaris(baris: List<String>) = ucapkan(baris)

    private fun ucapkan(baris: List<String>) {
        if (baris.none { it.isNotBlank() }) {
            umumkan(t("ai.halaman_kosong"))
            return
        }
        LayananBaca.teksUcap = baris
        mintaIzinNotif()
        if (LayananBaca.bicara) {
            LayananBaca.kirim(this, LayananBaca.JEDA)
            tangan.postDelayed({ LayananBaca.kirim(this, LayananBaca.UCAP) }, 400)
        } else LayananBaca.kirim(this, LayananBaca.UCAP)
    }

    fun layarBanding(h: Int) {
        val b = Buku.aktif ?: return
        val pdf = bandingPdf ?: return
        val data = bandingData ?: return
        val diAi = h in pdf.halamanAi
        tampil(t("ai.banding_judul", h + 1)) {
            teks(if (diAi) t("ai.banding_info_ai", Ai.nama(pdf.penyediaAi[h] ?: Ai.GEMINI)) else t("ai.banding_info_asli"), W.TEKS, 17f)
            fun asli(lalu: (List<String>) -> Unit) {
                val d = tunggu(t("buka.tunggu"))
                Thread {
                    val x = try {
                        PdfBaca.bacaHalamanAsli(this@MainActivity, data, h)
                    } catch (e: Throwable) {
                        emptyList()
                    }
                    runOnUiThread {
                        d.dismiss()
                        lalu(x)
                    }
                }.start()
            }
            tombolUtama(t("ai.dengar_ai"), R.drawable.ic_main) { ucapkan(pdf.halaman[h]) }
            tombol(t("ai.dengar_asli"), R.drawable.ic_main) { asli { ucapkan(it) } }
            tombol(t("ai.henti_dengar"), R.drawable.ic_jeda) { LayananBaca.kirim(this@MainActivity, LayananBaca.JEDA) }
            tombol(t("ai.lihat_ai"), R.drawable.ic_buku) { lihatBaris(t("ai.lihat_ai") + ", " + t("baca.halaman_pdf", h + 1), pdf.halaman[h]) }
            tombol(t("ai.lihat_asli"), R.drawable.ic_dokumen) { asli { x -> lihatBaris(t("ai.lihat_asli") + ", " + t("baca.halaman_pdf", h + 1), x) } }
            if (diAi) tombol(t("ai.kembalikan"), R.drawable.ic_pulihkan) {
                pilih(t("ai.kembalikan") + "?", listOf(t("ai.ya_kembalikan"), t("umum.batal"))) { k ->
                    if (k != 0) return@pilih
                    asli { x ->
                        pdf.halaman[h] = x
                        pdf.halamanAi.remove(h)
                        pdf.penyediaAi.remove(h)
                        pdf.tolakAi.add(h)
                        Thread {
                            PdfBaca.simpan(this@MainActivity, b.kunci, data.size, pdf)
                            perbaruiBuku(b.kunci, pdf)
                        }.start()
                        umumkan(t("ai.dikembalikan_ok"))
                        segarkan()
                    }
                }
            }
            if (Ai.punya(this@MainActivity, Ai.GEMINI) && pdf.penyediaAi[h] != Ai.GEMINI_TELITI) {
                tombol(t("ai.coba_dengan", Ai.nama(Ai.GEMINI_TELITI)), R.drawable.ic_ai) {
                    mulaiAiLatar(Uri.parse(b.catatan.uri), b.catatan.entri, data, pdf, listOf(h), Ai.GEMINI_TELITI, manual = true)
                    umumkan(t("ai.coba_mulai", Ai.nama(Ai.GEMINI_TELITI)))
                }
            }
            for (p in Ai.PENYEDIA) {
                if (!Ai.punya(this@MainActivity, p)) continue
                if (diAi && pdf.penyediaAi[h] == p) continue
                tombol(t("ai.coba_dengan", Ai.nama(p)), R.drawable.ic_ai) {
                    mulaiAiLatar(Uri.parse(b.catatan.uri), b.catatan.entri, data, pdf, listOf(h), p, manual = true)
                    umumkan(t("ai.coba_mulai", Ai.nama(p)))
                }
            }
        }
    }

    // Menampilkan baris-baris teks supaya bisa diraba satu per satu.
    fun lihatBaris(judul: String, baris: List<String>) {
        val isi = baris.filter { it.isNotBlank() }
        if (isi.isEmpty()) pesan(judul, t("ai.halaman_kosong"))
        else pindah { tampilDaftar(judul, isi.map { x -> Baris(x, null, ucap = x) }) }
    }

    fun menuAiBuku() {
        val b = Buku.aktif ?: return
        if (!Ai.ada(this)) {
            pesan(t("ai.belum_ada_kunci"), t("ai.belum_ada_kunci_isi")) { pindah { layarAi() } }
            return
        }
        val d = tunggu(t("buka.tunggu"))
        Thread {
            try {
                val data = dataBukuAktif(b)
                val pdf = PdfBaca.ambilSimpanan(this, b.kunci, data.size) ?: PdfBaca.baca(this, data)
                val kini = halamanKini(b, pdf)
                val n = pdf.halaman.size
                val rusak = PdfBaca.halamanRusak(pdf)
                runOnUiThread {
                    d.dismiss()
                    val u = Uri.parse(b.catatan.uri)
                    val e = b.catatan.entri
                    fun jalan(daftar: List<Int>) = mulaiAiLatar(u, e, data, pdf, daftar, manual = true)
                    menu(t("ai.menu_baca_ulang"), listOf(
                        Pilihan(R.drawable.ic_ai, t("ai.halaman_ini", kini + 1, n)) { jalan(listOf(kini)) },
                        Pilihan(R.drawable.ic_lompat, t("ai.halaman_lain")) {
                            masukan(t("ai.halaman_lain"), t("ai.halaman_lain_isi", n), "", false) { s ->
                                val daftar = Logika.tafsirHalaman(s, n)
                                if (daftar.isEmpty()) umumkan(t("umum.tidak_dikenali")) else jalan(daftar)
                            }
                        },
                        Pilihan(R.drawable.ic_rapikan, t("ai.halaman_rusak", rusak.size)) {
                            if (rusak.isEmpty()) umumkan(t("ai.tidak_ada_rusak")) else jalan(rusak)
                        },
                        Pilihan(R.drawable.ic_buku, t("ai.seluruh_buku", n)) {
                            val sisa = pdf.halaman.indices.filter { it !in pdf.halamanAi }
                            pesan(t("ai.seluruh_buku", n), t("ai.seluruh_peringatan", sisa.size, (sisa.size * 13 + 59) / 60)) { jalan(sisa) }
                        },
                        Pilihan(R.drawable.ic_daftar, t("ai.diperbaiki_judul")) { bukaHalamanAi() },
                        Pilihan(R.drawable.ic_pengaturan, t("ai.judul")) { pindah { layarAi() } },
                    ) + (if (aiLatarKunci == b.kunci) listOf(Pilihan(R.drawable.ic_henti, t("ai.hentikan")) {
                        aiLatarId++
                        aiLatarKunci = ""
                        segarkanStatusAi()
                        umumkan(t("ai.dihentikan"))
                    }) else emptyList()
                    ))
                }
            } catch (e: Throwable) {
                runOnUiThread {
                    d.dismiss()
                    pesan(t("buka.gagal"), pesanGalat(e))
                }
            }
        }.start()
    }

    private fun pesanGalatAi(e: Throwable): String = if ((e as? GalatAi)?.jenis == "mati") e.message ?: "" else when ((e as? GalatAi)?.jenis) {
        "kunci" -> t("ai.galat_kunci")
        "kuota" -> t("ai.galat_kuota")
        "bayar" -> t("ai.galat_bayar")
        "jaringan" -> t("ai.galat_jaringan")
        else -> t("ai.galat_lain")
    } + (e.message?.takeIf { it.isNotBlank() }?.let { "\n\n" + it } ?: "")

    // Menjalankan AI pada halaman-halaman PDF, lalu membuka ulang buku di halaman tujuan.
    fun jalankanAi(u: Uri, nama: String, entri: String, data: ByteArray, pdf: HasilPdf, daftar: List<Int>, tujuan: Int) {
        val kunci = Simpan.kunci(u.toString(), entri)
        if (LayananBaca.berjalan && LayananBaca.kunciBuku == kunci) LayananBaca.kirim(this, LayananBaca.JEDA)
        // Pekerjaan AI di latar untuk buku ini dihentikan dulu; dilanjutkan lagi setelah buku dibuka ulang.
        if (aiLatarKunci == kunci) {
            aiLatarId++
            aiLatarKunci = ""
        }
        aiSudahCek.remove(kunci)
        var batal = false
        val tv = TextView(this)
        tv.textSize = 18f
        tv.setPadding(dp(24), dp(16), dp(24), dp(8))
        tv.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        tv.text = t("ai.mulai")
        val d = AlertDialog.Builder(this).setTitle(t("ai.judul_proses")).setView(tv).setCancelable(false)
            .setNegativeButton(t("ai.hentikan")) { _, _ -> batal = true }.show()
        var terakhir = 0L
        Thread {
            var jadi = 0
            var galat: Throwable? = null
            try {
                val berkas = PdfBaca.berkasUntuk(this, if (entri == "") u else Uri.EMPTY, data)
                jadi = PdfBaca.ai(this, berkas, pdf, daftar, { k ->
                    val kini = System.currentTimeMillis()
                    if (k.tungguDetik > 0 || k.ke == 1 || kini - terakhir > 4000) {
                        terakhir = kini
                        runOnUiThread {
                            tv.text = if (k.tungguDetik > 0) t("ai.menunggu_kuota", k.tungguDetik) else t("ai.kemajuan", k.ke, k.dari)
                        }
                    }
                }, { batal }, { PdfBaca.simpan(this, kunci, data.size, pdf) })
            } catch (e: Throwable) {
                galat = e
            }
            runOnUiThread { d.dismiss() }
            if (jadi > 0) {
                val isi = PdfBaca.keIsi(pdf)
                val awal = Format.gabungHalaman(pdf.halaman).second
                val asliBaris = if (tujuan in awal.indices) awal[tujuan].coerceIn(0, maxOf(0, isi.baris.size - 1)) else -1
                runOnUiThread { umumkan(t("ai.selesai", jadi)) }
                Buku.aktif = null
                selesaiMuat(u, nama, entri, isi, "pdf", -1, "", null, asliBaris)
            }
            val g = galat
            runOnUiThread {
                when {
                    g != null -> pesan(t("ai.gagal"), pesanGalatAi(g))
                    batal && jadi == 0 -> umumkan(t("ai.dihentikan"))
                    jadi == 0 && !batal -> umumkan(t("ai.tidak_ada_rusak"))
                }
            }
        }.start()
    }

    // Halaman Pengaturan AI: penyedia, kunci, uji, dan petunjuk mengambil kunci.
    fun layarAi(): Unit = tampil(t("ai.judul")) {
        teks(t("ai.penjelasan"), W.REDUP, 15f)
        var tNyala: Button? = null
        tNyala = tombolUtama(labelSakelarAi(), R.drawable.ic_ai) {
            sakelarAi()
            tNyala?.let { beriTeks(it, labelSakelarAi()) }
        }
        var tUtama: Button? = null
        fun labelUtama() = t("ai.penyedia_utama") + ": " + Ai.nama(Ai.utama(this@MainActivity))
        tUtama = tombol(labelUtama(), R.drawable.ic_ai) {
            pilih(t("ai.penyedia_utama"), Ai.PENYEDIA.map { t("ai.nama_$it") }) { k ->
                Ai.aturUtama(this@MainActivity, Ai.PENYEDIA[k])
                tUtama?.let { beriTeks(it, labelUtama()) }
                umumkan(t("umum.disimpan_nilai", t("ai.penyedia_utama"), Ai.nama(Ai.PENYEDIA[k])))
            }
        }
        var tCad: Button? = null
        fun labelCad() = t("ai.cadangan") + ": " + (if (Ai.cadangan(this@MainActivity)) t("umum.nyala") else t("umum.mati"))
        tCad = tombol(labelCad(), R.drawable.ic_centang) {
            Ai.aturCadangan(this@MainActivity, !Ai.cadangan(this@MainActivity))
            tCad?.let { beriTeks(it, labelCad()) }
            umumkan(t("umum.disimpan_nilai", t("ai.cadangan"), if (Ai.cadangan(this@MainActivity)) t("umum.nyala") else t("umum.mati")))
        }
        for (p in Ai.PENYEDIA) {
            bagian(t("ai.nama_$p"))
            teks(t("ai.status", if (Ai.punya(this@MainActivity, p)) t("ai.kunci_ada") else t("ai.kunci_belum")), W.TEKS, 16f)
            tombolUtama(t("ai.tempel_kunci"), R.drawable.ic_simpan) { tempelKunci(p) }
            tombol(t("ai.ketik_kunci"), R.drawable.ic_huruf) {
                masukan(t("ai.ketik_kunci"), t("ai.ketik_kunci_isi", Ai.nama(p)), "") { s -> ujiDanSimpan(p, s) }
            }
            if (Ai.punya(this@MainActivity, p)) {
                tombol(t("ai.uji_kunci"), R.drawable.ic_main) { ujiDanSimpan(p, Ai.kunci(this@MainActivity, p)) }
                tombol(t("ai.hapus_kunci"), R.drawable.ic_tutup) {
                    pilih(t("ai.hapus_kunci") + "?", listOf(t("ai.ya_hapus"), t("umum.batal"))) { k ->
                        if (k == 0) {
                            Ai.hapusKunci(this@MainActivity, p)
                            umumkan(t("ai.kunci_dihapus"))
                            segarkan()
                        }
                    }
                }
            }
            if (p == Ai.GEMINI) {
                var tMutu: Button? = null
                fun labelMutu() = t("ai.mutu") + ": " + (if (Ai.teliti(this@MainActivity)) t("ai.mutu_teliti") else t("ai.mutu_cepat"))
                tMutu = tombol(labelMutu(), R.drawable.ic_kecepatan) {
                    pilih(t("ai.mutu"), listOf(t("ai.mutu_cepat_isi"), t("ai.mutu_teliti_isi"))) { k ->
                        Ai.aturTeliti(this@MainActivity, k == 1)
                        tMutu?.let { beriTeks(it, labelMutu()) }
                        umumkan(t("umum.disimpan_nilai", t("ai.mutu"), if (k == 1) t("ai.mutu_teliti") else t("ai.mutu_cepat")))
                    }
                }
            }
            tombol(t("ai.cara_ambil"), R.drawable.ic_bantuan) { pesan(t("ai.cara_ambil") + " " + Ai.nama(p), t("ai.cara_$p")) }
            tombol(t("ai.buka_situs", Ai.nama(p)), R.drawable.ic_bagikan) {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(if (p == Ai.GROQ) "https://console.groq.com/keys" else "https://aistudio.google.com/apikey")))
                } catch (e: Exception) {
                    umumkan(t("umum.gagal"))
                }
            }
        }
        bagian(t("ai.privasi_judul"))
        teks(t("ai.privasi"), W.REDUP, 15f)
    }

    private fun tempelKunci(p: String) {
        val cm = getSystemService(android.content.ClipboardManager::class.java)
        val s = try {
            cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString() ?: ""
        } catch (e: Exception) {
            ""
        }
        if (s.isBlank()) pesan(t("ai.tempel_kunci"), t("ai.papan_kosong")) else ujiDanSimpan(p, s)
    }

    private fun ujiDanSimpan(p: String, mentah: String) {
        val k = mentah.trim().replace(Regex("\\s+"), "")
        if (k.length < 20) {
            pesan(t("ai.judul"), t("ai.kunci_pendek"))
            return
        }
        val d = tunggu(t("ai.menguji"))
        Thread {
            try {
                val model = Ai.uji(this, p, k)
                Ai.simpanKunci(this, p, k)
                Ai.aturNyala(this, true)
                aiSudahCek.clear()
                runOnUiThread {
                    d.dismiss()
                    val tambahan = if (p == Ai.GROQ) " " + t("ai.groq_batas") else ""
                    pesan(t("ai.kunci_berhasil"), t("ai.kunci_berhasil_isi", Ai.nama(p), model) + tambahan) { segarkan() }
                }
            } catch (e: Throwable) {
                runOnUiThread {
                    d.dismiss()
                    pesan(t("ai.kunci_gagal"), pesanGalatAi(e))
                }
            }
        }.start()
    }

    // =====================================================================
    // Penjelajah berkas sendiri
    // =====================================================================

    fun jelajah() {
        if (!Penyimpanan.izinSemua(this)) {
            pindah { layarIzin() }
            return
        }
        // Langsung ke folder terakhir; tombol Kembali naik satu folder demi satu folder sampai daftar Penyimpanan.
        val f = (prefs.getString("folder_berkas", "") ?: "").let { if (it != "") File(it) else null }
        val akar = if (f != null && Penyimpanan.bisaDibaca(f)) Penyimpanan.akarDari(this, f) else null
        if (f == null || akar == null || f == akar) {
            pindah { layarPenyimpanan() }
            return
        }
        tumpukan.add { layarPenyimpanan() }
        val rantai = ArrayList<File>()
        var x: File? = f.parentFile
        while (x != null && x.path.length >= akar.path.length) {
            rantai.add(0, x)
            if (x == akar) break
            x = x.parentFile
        }
        for (d in rantai) tumpukan.add { layarFolder(SimpulBerkas(d), judulFolder(d)) }
        pindah { layarFolder(SimpulBerkas(f), judulFolder(f)) }
    }

    fun judulFolder(f: File): String = Penyimpanan.judul(this, f)

    // Penyimpanan yang tidak bisa dibuka langsung (biasanya flashdisk) dibuka lewat jendela izin bawaan HP, cukup sekali.
    var penyimpananMenunggu: Penyimpanan? = null
    var menungguUntukCari = false

    fun bukaPenyimpanan(p: Penyimpanan, cari: Boolean) {
        val akar = p.akar
        if (akar != null) {
            if (cari) pindah { layarCariFolder(SimpulBerkas(akar), p.nama) } else pindah { layarFolder(SimpulBerkas(akar), p.nama) }
            return
        }
        val simpanan = prefs.getString("pohon_" + p.kunci, null)
        if (simpanan != null && punyaIzinDok(simpanan)) {
            val s = SimpulDok.akar(Uri.parse(simpanan))
            if (cari) pindah { layarCariFolder(s, p.nama) } else pindah { layarFolder(s, p.nama) }
            return
        }
        penyimpananMenunggu = p
        menungguUntukCari = cari
        val i = if (Build.VERSION.SDK_INT >= 29 && p.volume != null) p.volume.createOpenDocumentTreeIntent() else Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
        pesan(p.nama, t("simpan.izin_usb")) { mulaiAktivitas(i, K_VOLUME) }
    }

    fun layarIzin(): Unit = tampil(t("izin.judul")) {
        teks(t("izin.penjelasan"))
        tombolUtama(t("izin.tombol"), R.drawable.ic_centang) {
            menungguIzin = true
            if (Build.VERSION.SDK_INT >= 30) {
                try {
                    startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
                } catch (e: Exception) {
                    try {
                        startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                    } catch (x: Exception) {
                        umumkan(t("galat.pengaturan"))
                    }
                }
            } else requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE), K_IZIN)
        }
        teks(t("izin.atau"), W.REDUP, 15f)
        tombol(t("izin.pemilih_berkas"), R.drawable.ic_dokumen) { pilihBerkas() }
        tombol(t("izin.pemilih_folder"), R.drawable.ic_folder) {
            val f = prefs.getString("folder_dok", null)
            if (f != null && punyaIzinDok(f)) pindah { layarFolder(SimpulDok.akar(Uri.parse(f))) } else pilihFolder(K_FOLDER)
        }
    }

    fun punyaIzinDok(s: String) = contentResolver.persistedUriPermissions.any { it.uri.toString() == s && it.isReadPermission }

    fun layarPenyimpanan() {
        val item = Penyimpanan.daftar(this).map { p ->
            val ikon = when (p.jenis) {
                Penyimpanan.USB -> R.drawable.ic_usb
                Penyimpanan.KARTU -> R.drawable.ic_kartu
                else -> R.drawable.ic_hp
            }
            Baris(p.nama, { bukaPenyimpanan(p, false) }, ikon = ikon)
        }
        tampilDaftar(t("simpan.judul"), item) {
            teks(t("simpan.petunjuk"), W.REDUP, 15f)
        }
        layarSimpanAktif = true
        padaTutup = { layarSimpanAktif = false }
    }

    fun layarFolder(s: Simpul, judul: String = s.nama) {
        val isi = try {
            s.anak(this)
        } catch (e: Exception) {
            pesan(t("umum.gagal"), t("galat.folder"))
            emptyList()
        }
        if (s is SimpulBerkas) prefs.edit().putString("folder_berkas", s.f.absolutePath).apply()
        else prefs.edit().remove("folder_berkas").apply()
        val terpilih = isi.filter { !Penyimpanan.disembunyikan(it) && (it.folder || it.buku) }
            .sortedWith(compareBy<Simpul> { !it.folder }.thenComparator { a, b -> Format.urutAlami.compare(a.nama, b.nama) })
        val item = terpilih.map { e ->
            if (e.folder) Baris(e.nama, { pindah { layarFolder(e) } }, ucap = t("simpan.folder", e.nama), ikon = R.drawable.ic_folder)
            else Baris(
                e.nama, { muatBuku(e.uri, e.nama, "", -1) }, ucap = e.nama.substringBeforeLast('.') + ", " + e.jenis.uppercase(),
                ikon = if (e.jenis == "zip") R.drawable.ic_zip else R.drawable.ic_dokumen
            )
        }
        tampilDaftar(judul, item, t("simpan.kosong"), saring = true)
    }

    // =====================================================================
    // Layar baca
    // =====================================================================

    private var siapLacak = false
    private var infoPosisi: TextView? = null
    private var tombolSuara: Button? = null
    private val simpanTertunda = Runnable { simpanPosisiBaca() }

    fun simpanPosisiBaca() {
        val b = Buku.aktif ?: return
        val teks = b.isi.baris.getOrNull(posBaca) ?: return
        Simpan.simpanPosisi(this, b.kunci, posBaca, Format.cuplikan(teks))
    }

    private fun teksInfo(b: BukuAktif): String {
        val n = b.isi.baris.size
        var s = t("baca.posisi", posBaca + 1, n, Logika.persen(posBaca, n))
        Logika.babPada(b.isi.bab, posBaca)?.let { s += ". " + it.judul }
        val peta = petaHal
        if (b.jenis == "pdf" && peta != null && peta.kunci == b.kunci) {
            val h = halamanPada(b, posBaca, peta.awal)
            if (h >= 0) {
                s += ". " + t("baca.halaman_pdf", h + 1)
                if (h in peta.ai) s += ", " + t("ai.tanda_ai")
            }
        }
        return s
    }

    private fun catatPos(i: Int) {
        val b = Buku.aktif ?: return
        if (i < 0 || i >= b.isi.baris.size) return
        posBaca = i
        infoPosisi?.text = teksInfo(b)
        tangan.removeCallbacks(simpanTertunda)
        tangan.postDelayed(simpanTertunda, 800)
    }

    private fun aturTombolSuara() {
        val x = tombolSuara ?: return
        val b = Buku.aktif
        val sedang = LayananBaca.bicara && b != null && LayananBaca.kunciBuku == b.kunci
        beriTeks(x, if (sedang) t("umum.jeda") else t("baca.baca"))
        pasangIkon(x, if (sedang) R.drawable.ic_jeda else R.drawable.ic_main, x.currentTextColor)
    }

    // Buku dibuka di layar Pemutar, atau langsung di layar Teks bila pengguna memilihnya.
    fun bukaLayarBuku(): Unit = pindah { if (prefs.getBoolean("mode_teks", false)) layarTeks() else layarPemutar() }

    var pindahSuara = false
    private var statusPemutar: TextView? = null

    // Bila posisi dipindah lewat Lompat, Daftar Isi, Cari, atau Bookmark saat suara berjalan, suara ikut pindah.
    private fun ikutkanSuara() {
        val b = Buku.aktif ?: return
        if (pindahSuara) {
            pindahSuara = false
            if (LayananBaca.bicara && LayananBaca.kunciBuku == b.kunci && LayananBaca.posisi != posBaca) LayananBaca.kirim(this, LayananBaca.MULAI, posBaca)
        }
    }

    private fun teksStatus(b: BukuAktif): String =
        if (LayananBaca.bicara && LayananBaca.kunciBuku == b.kunci) LayananBaca.infoSuara.ifEmpty { t("notif.sedang") } else t("pemutar.dijeda")

    fun layarPemutar() {
        val b = Buku.aktif
        if (b == null) {
            keAwal { beranda() }
            return
        }
        posBaca = posBaca.coerceIn(0, b.isi.baris.size - 1)
        pasangTombolPenyimpanan()
        tampil(b.judul) {
            val info = teks(teksInfo(b), W.TEKS, 17f)
            info.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            val status = teks(teksStatus(b), W.EMAS, 16f)
            status.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            infoPosisi = info
            statusPemutar = status
            tombolSuara = tombolUtama(t("baca.baca"), R.drawable.ic_main) { tombolBaca() }
            fun dua(t1: String, i1: Int, a1: () -> Unit, t2: String, i2: Int, a2: () -> Unit) {
                val r = LinearLayout(this@MainActivity)
                r.orientation = LinearLayout.HORIZONTAL
                val x = buatTombol(t1, W.TOMBOL, W.TEKS, i1, a1)
                val y = buatTombol(t2, W.TOMBOL, W.TEKS, i2, a2)
                x.textSize = 16f
                y.textSize = 16f
                val l1 = LinearLayout.LayoutParams(0, WC, 1f)
                l1.marginEnd = dp(8)
                r.addView(x, l1)
                r.addView(y, LinearLayout.LayoutParams(0, WC, 1f))
                addView(r, jarak())
            }
            dua(t("pemutar.baris_sebelum"), R.drawable.ic_mundur, { geserPemutar(-1) }, t("pemutar.baris_berikut"), R.drawable.ic_maju, { geserPemutar(1) })
            dua(t("pemutar.bab_sebelum"), R.drawable.ic_mundur, { geserBabPemutar(-1) }, t("pemutar.bab_berikut"), R.drawable.ic_maju, { geserBabPemutar(1) })
            if (b.jenis == "pdf") {
                dua(labelSakelarAi(), R.drawable.ic_ai, { sakelarAi() }, t("ai.menu_baca_ulang"), R.drawable.ic_rapikan, { menuAiBuku() })
                val st = teks(teksAiLatar(b), W.REDUP, 15f)
                statusAi = st
                st.visibility = if (st.text.isEmpty()) View.GONE else View.VISIBLE
            }
            var tKec: Button? = null
            val baris7 = LinearLayout(this@MainActivity)
            baris7.orientation = LinearLayout.HORIZONTAL
            tKec = buatTombol(t("sbc.kecepatan_latin") + ": " + labelKali(MesinSuara.lajuLatin(this@MainActivity)), W.TOMBOL, W.TEKS, R.drawable.ic_kecepatan) { pilihLaju(tKec) }
            val tAtur = buatTombol(t("menu.pengaturan_suara"), W.TOMBOL, W.TEKS, R.drawable.ic_pengaturan) { menuSuara() }
            tKec.textSize = 16f
            tAtur.textSize = 16f
            val lk = LinearLayout.LayoutParams(0, WC, 1f)
            lk.marginEnd = dp(8)
            baris7.addView(tKec, lk)
            baris7.addView(tAtur, LinearLayout.LayoutParams(0, WC, 1f))
            addView(baris7, jarak())
            if (hasilCari.isNotEmpty()) dua(t("baca.hasil_sebelum"), R.drawable.ic_mundur, { lompatHasil(-1) }, t("baca.hasil_berikut"), R.drawable.ic_maju, { lompatHasil(1) })
            tombol(t("pemutar.tampilkan_teks"), R.drawable.ic_buku) { pindah { layarTeks() } }
            BukuKamera.milik(this@MainActivity, b.catatan.uri)?.let { id ->
                tombol(t("kamera.lanjut_foto"), R.drawable.ic_kamera) {
                    simpanPosisiBaca()
                    mulaiKamera(MODE_SIMPAN, id)
                }
            }
            tombol(t("isi.judul"), R.drawable.ic_daftar) { daftarIsi() }
            tombol(t("baca.cari"), R.drawable.ic_cari) { pindah { layarCari() } }
            tombol(t("menu.lompat"), R.drawable.ic_lompat) { lompat() }
            tombol(t("menu.tandai"), R.drawable.ic_bookmark) { tandai(posBaca) }
            tombol(t("menu.daftar_bookmark"), R.drawable.ic_daftar) { pindah { layarTanda() } }
            tombol(t("menu.timer"), R.drawable.ic_timer) { menuTidur() }
            tombol(t("menu.simpan_txt"), R.drawable.ic_simpan) { menuSimpanTxt(posBaca) }
            if (hasilCari.isNotEmpty()) tombol(t("menu.tutup_cari"), R.drawable.ic_tutup) {
                hasilCari = emptyList()
                indeksCari = -1
                segarkan()
            }
        }
        aturTombolSuara()
        layarBacaAktif = true
        ikutkanSuara()
        cobaAiLatar()
        LayananBaca.padaUbah = {
            runOnUiThread {
                val a = Buku.aktif
                if (layarBacaAktif && a != null) {
                    if (LayananBaca.kunciBuku == a.kunci && (LayananBaca.bicara || LayananBaca.berjalan)) {
                        posBaca = LayananBaca.posisi.coerceIn(0, a.isi.baris.size - 1)
                        infoPosisi?.text = teksInfo(a)
                    }
                    statusPemutar?.text = teksStatus(a)
                    aturTombolSuara()
                }
            }
        }
        padaTutup = {
            simpanPosisiBaca()
            layarBacaAktif = false
            LayananBaca.padaUbah = null
            infoPosisi = null
            tombolSuara = null
            statusPemutar = null
            statusAi = null
        }
    }

    private fun geserKe(baru: Int) {
        val b = Buku.aktif ?: return
        val p = baru.coerceIn(0, b.isi.baris.size - 1)
        catatPos(p)
        mintaIzinNotif()
        if (LayananBaca.bicara && LayananBaca.kunciBuku == b.kunci) LayananBaca.kirim(this, LayananBaca.MULAI, p)
        else LayananBaca.kirim(this, LayananBaca.SEKALI, p)
    }

    fun geserPemutar(d: Int) = geserKe(posBaca + d)

    fun geserBabPemutar(d: Int) {
        val b = Buku.aktif ?: return
        val bab = b.isi.bab
        if (bab.isEmpty()) {
            geserKe(posBaca + d * 10)
            return
        }
        val tujuan = if (d > 0) bab.firstOrNull { it.baris > posBaca }?.baris else bab.lastOrNull { it.baris < posBaca }?.baris
        geserKe(tujuan ?: if (d > 0) b.isi.baris.size - 1 else 0)
    }

    fun fokusBaris(lv: ListView, pos: Int, tunda: Long) {
        tangan.postDelayed({
            lv.getChildAt(pos - lv.firstVisiblePosition)?.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null)
            siapLacak = true
        }, tunda)
    }

    // Bagian berhuruf Arab, Cina, dan lainnya diberi tanda bahasa, supaya pembaca layar yang mendukung bisa ikut berganti lafal.
    private fun bertandaBahasa(s: String): CharSequence {
        if (s.all { it.code < 0x0370 }) return s
        val p = Format.pecahAksara(s)
        if (p.size <= 1 && p.firstOrNull()?.aksara == "latn") return s
        val sp = SpannableString(s)
        var awal = 0
        for (x in p) {
            val i = s.indexOf(x.teks, awal)
            if (i < 0) continue
            val kode = Format.bahasaAksara(x.aksara, x.teks)
            if (kode != null) sp.setSpan(LocaleSpan(Locale.forLanguageTag(kode)), i, i + x.teks.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            awal = i + x.teks.length
        }
        return sp
    }

    fun layarTeks() {
        val b = Buku.aktif
        if (b == null) {
            keAwal { beranda() }
            return
        }
        pasangTombolPenyimpanan()
        cobaAiLatar()
        val luar = kerangka(b.judul, fokusJudul = false)
        layarBacaAktif = true
        siapLacak = false
        posBaca = posBaca.coerceIn(0, b.isi.baris.size - 1)
        val am = getSystemService(AccessibilityManager::class.java)
        val ukuran = prefs.getInt("ukuran", 20).toFloat()
        val terang = prefs.getBoolean("terang", false)
        val awalBab = HashSet<Int>()
        b.isi.bab.forEach { awalBab.add(it.baris) }

        val kepala = LinearLayout(this)
        kepala.orientation = LinearLayout.VERTICAL
        kepala.setPadding(dp(12), 0, dp(12), 0)
        fun barisTombol(): LinearLayout {
            val r = LinearLayout(this)
            r.orientation = LinearLayout.HORIZONTAL
            kepala.addView(r, jarak(6))
            return r
        }
        fun LinearLayout.kecil(teks: String, ikon: Int, aksi: () -> Unit): Button {
            val x = buatTombol(teks, W.TOMBOL, W.TEKS, ikon, aksi)
            x.textSize = 14f
            x.setPadding(dp(8), dp(8), dp(4), dp(8))
            x.compoundDrawablePadding = dp(4)
            val lp = LinearLayout.LayoutParams(0, WC, 1f)
            lp.marginEnd = dp(4)
            addView(x, lp)
            return x
        }
        val r1 = barisTombol()
        tombolSuara = r1.kecil(t("baca.baca"), R.drawable.ic_main) { tombolBaca() }
        aturTombolSuara()
        r1.kecil(t("baca.cari"), R.drawable.ic_cari) { pindah { layarCari() } }
        r1.kecil(t("baca.isi"), R.drawable.ic_daftar) { daftarIsi() }
        r1.kecil(t("baca.menu"), R.drawable.ic_menu) { menuBaca() }
        if (hasilCari.isNotEmpty()) {
            val r2 = barisTombol()
            r2.kecil(t("baca.hasil_sebelum"), R.drawable.ic_mundur) { lompatHasil(-1) }
            r2.kecil(t("baca.hasil_berikut"), R.drawable.ic_maju) { lompatHasil(1) }
        }
        val info = TextView(this)
        info.setTextColor(W.REDUP)
        info.textSize = 15f
        info.text = teksInfo(b)
        kepala.addView(info, jarak(4))
        infoPosisi = info
        luar.addView(kepala)

        val lv = ListView(this)
        lv.isFastScrollEnabled = true
        if (terang) lv.setBackgroundColor(W.KERTAS)
        lv.adapter = object : BaseAdapter() {
            override fun getCount() = b.isi.baris.size
            override fun getItem(i: Int): Any = b.isi.baris[i]
            override fun getItemId(i: Int) = i.toLong()
            override fun getView(i: Int, v: View?, p: ViewGroup?): View {
                val x = (v as? TextView) ?: barisBaca(ukuran, terang)
                x.tag = i
                x.text = bertandaBahasa(b.isi.baris[i])
                val judul = i in awalBab
                x.setTypeface(null, if (judul) Typeface.BOLD else Typeface.NORMAL)
                if (Build.VERSION.SDK_INT >= 28) x.isAccessibilityHeading = judul
                return x
            }
        }
        lv.setOnItemClickListener { _, _, i, _ ->
            catatPos(i)
            menuBaris(i)
        }
        lv.setOnItemLongClickListener { _, _, i, _ ->
            catatPos(i)
            tandaiCepat(i)
            true
        }
        lv.setOnScrollListener(object : AbsListView.OnScrollListener {
            override fun onScrollStateChanged(v: AbsListView?, s: Int) {}
            override fun onScroll(v: AbsListView?, awal: Int, terlihat: Int, total: Int) {
                if (siapLacak && !am.isTouchExplorationEnabled) catatPos(awal)
            }
        })
        luar.addView(lv, LinearLayout.LayoutParams(LP, 0, 1f))
        pasang(luar)
        lv.setSelection(posBaca)
        if (am.isEnabled) fokusBaris(lv, posBaca, 600) else tangan.postDelayed({ siapLacak = true }, 600)
        ikutkanSuara()

        LayananBaca.padaUbah = {
            runOnUiThread {
                val a = Buku.aktif
                if (layarBacaAktif && a != null && LayananBaca.kunciBuku == a.kunci) {
                    if (LayananBaca.bicara) {
                        posBaca = LayananBaca.posisi.coerceIn(0, a.isi.baris.size - 1)
                        infoPosisi?.text = teksInfo(a)
                    }
                    aturTombolSuara()
                }
            }
        }
        padaTutup = {
            simpanPosisiBaca()
            layarBacaAktif = false
            LayananBaca.padaUbah = null
            infoPosisi = null
            tombolSuara = null
        }
    }

    fun barisBaca(ukuran: Float, terang: Boolean): TextView {
        val x = TextView(this)
        x.textSize = ukuran
        x.setTextColor(if (terang) W.TINTA else W.TEKS)
        x.setPadding(dp(16), dp(8), dp(16), dp(8))
        x.setLineSpacing(0f, 1.25f)
        x.minHeight = dp(48)
        x.setAccessibilityDelegate(object : View.AccessibilityDelegate() {
            override fun sendAccessibilityEvent(host: View, jenis: Int) {
                super.sendAccessibilityEvent(host, jenis)
                if (jenis == AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED && siapLacak) (host.tag as? Int)?.let { catatPos(it) }
            }
        })
        return x
    }

    fun mintaIzinNotif() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !prefs.getBoolean("izin_notif_ditanya", false)
        ) {
            prefs.edit().putBoolean("izin_notif_ditanya", true).apply()
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 9)
        }
    }

    fun tombolBaca() {
        val b = Buku.aktif ?: return
        if (LayananBaca.bicara && LayananBaca.kunciBuku == b.kunci) {
            LayananBaca.kirim(this, LayananBaca.JEDA)
            return
        }
        // Pertama kali: minta pengguna memilih mesin suara sendiri, supaya tidak berebut dengan pembaca layar.
        if (!prefs.getBoolean("mesin_ditanya", false)) {
            prefs.edit().putBoolean("mesin_ditanya", true).apply()
            val paket = MesinSuara.daftarPaket(this)
            if (paket.size > 1 && MesinSuara.mesinLatin(this) == "") {
                pesan(t("mesin.pilih_judul"), t("mesin.penjelasan")) { pilihMesin(null) { mulaiBacaSekarang() } }
                return
            }
            if (paket.size <= 1) {
                val adaGoogle = MesinSuara.GOOGLE in paket
                menu(t("mesin.satu"), listOf(
                    if (adaGoogle) Pilihan(R.drawable.ic_pengaturan, t("periksa.pengaturan_hp")) { bukaPengaturanTts() }
                    else Pilihan(R.drawable.ic_simpan, t("periksa.pasang_google")) { bukaPlayStore(MesinSuara.GOOGLE) },
                    Pilihan(R.drawable.ic_main, t("mesin.lanjut_saja")) { mulaiBacaSekarang() }
                ))
                return
            }
        }
        mulaiBacaSekarang()
    }

    fun mulaiBacaSekarang() {
        mintaIzinNotif()
        LayananBaca.kirim(this, LayananBaca.MULAI, posBaca)
    }

    // ---------- pengaturan suara yang dipakai bersama layar baca dan Pengaturan ----------

    fun terapkan(label: String, nilai: String) {
        umumkan(t("umum.disimpan_nilai", label, nilai))
        LayananBaca.kirim(this, LayananBaca.TERAPKAN)
    }

    fun labelMesin(paket: String): String = if (paket == "") MesinSuara.labelPaket(this, "")
    else MesinSuara.label(this, paket) + (if (paket == MesinSuara.bawaan(this)) " (" + t("lanjut.dipakai_hp") + ")" else "")

    // Memilih mesin Latin atau Arab. kunci = "mesin_latin" atau "mesin_arab".
    fun pilihMesinUntuk(kunci: String, judul: String, tombol: Button?, lalu: (() -> Unit)? = null) {
        val pil = listOf("") + MesinSuara.daftarPaket(this)
        pilih(judul, pil.map { labelMesin(it) }) { k ->
            prefs.edit().putString(kunci, pil[k]).remove(if (kunci == "mesin_latin") "suara_latin" else "suara_arab").apply()
            tombol?.let { beriTeks(it, judul + ": " + labelMesin(pil[k])) }
            terapkan(judul, labelMesin(pil[k]))
            lalu?.invoke()
        }
    }

    fun pilihMesin(tombol: Button?, lalu: (() -> Unit)? = null) = pilihMesinUntuk("mesin_latin", t("sbc.mesin_latin"), tombol, lalu)

    fun pilihTanda(tombol: Button?) {
        val nilai = listOf(1, 2, 0)
        pilih(t("atur.tanda"), nilai.map { labelTanda(it) + ". " + t("atur.tanda_ket_$it") }) { k ->
            prefs.edit().putInt("tanda_baca", nilai[k]).apply()
            tombol?.let { beriTeks(it, t("atur.tanda") + ": " + labelTanda(nilai[k])) }
            terapkan(t("atur.tanda"), labelTanda(nilai[k]))
        }
    }

    fun ringkasanSuara(): String = t(
        "sbc.ringkasan", labelMesin(MesinSuara.mesinLatin(this)), labelKali(MesinSuara.lajuLatin(this)), labelKali(MesinSuara.nadaLatin(this)),
        labelMesin(MesinSuara.mesinArab(this)), labelKali(MesinSuara.lajuArab(this)), labelKali(MesinSuara.nadaArab(this)), labelTanda(prefs.getInt("tanda_baca", 1))
    )

    fun menuSuara() {
        menu(t("menu.pengaturan_suara"), listOf(
            Pilihan(R.drawable.ic_daftar, t("atur.tanda") + ": " + labelTanda(prefs.getInt("tanda_baca", 1))) { pilihTanda(null) },
            Pilihan(R.drawable.ic_kecepatan, t("sbc.kecepatan_latin") + ": " + labelKali(MesinSuara.lajuLatin(this))) { pilihLaju(null) },
            Pilihan(R.drawable.ic_kecepatan, t("sbc.kecepatan_arab") + ": " + labelKali(MesinSuara.lajuArab(this))) { pilihAngka("laju_arab", t("sbc.kecepatan_arab"), (50..300 step 25).toList(), MesinSuara.lajuArab(this), null) },
            Pilihan(R.drawable.ic_bahasa, t("sb.judul")) { pindah { layarSuaraBacaan() } },
            Pilihan(R.drawable.ic_rapikan, if (prefs.getBoolean("rapikan", true)) t("menu.rapikan_matikan") else t("menu.rapikan_nyalakan")) { ubahRapikan() },
            Pilihan(R.drawable.ic_pengaturan, t("menu.buka_pengaturan")) { pindah { layarPengaturan() } }
        ))
    }

    fun lompatHasil(arah: Int) {
        if (hasilCari.isEmpty()) return
        indeksCari = if (indeksCari < 0) {
            if (arah > 0) hasilCari.indexOfFirst { it.baris > posBaca }.let { if (it < 0) 0 else it }
            else hasilCari.indexOfLast { it.baris < posBaca }.let { if (it < 0) hasilCari.size - 1 else it }
        } else (indeksCari + arah + hasilCari.size) % hasilCari.size
        posBaca = hasilCari[indeksCari].baris
        pindahSuara = true
        umumkan(t("cari.hasil_ke", indeksCari + 1, hasilCari.size))
        segarkan()
    }

    fun menuBaris(i: Int) {
        val b = Buku.aktif ?: return
        val teks = b.isi.baris[i]
        menu(t("baca.baris", i + 1), listOf(
            Pilihan(R.drawable.ic_main, t("baris.bacakan")) {
                posBaca = i
                mintaIzinNotif()
                LayananBaca.kirim(this, LayananBaca.MULAI, i)
            },
            Pilihan(R.drawable.ic_bookmark, t("baris.tandai")) { tandai(i) },
            Pilihan(R.drawable.ic_salin, t("baris.salin")) {
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("baris", teks))
                umumkan(t("baris.disalin"))
            },
            Pilihan(R.drawable.ic_bagikan, t("baris.bagikan")) {
                try {
                    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, teks), t("baris.bagikan")))
                } catch (e: Exception) {
                }
            },
            Pilihan(R.drawable.ic_simpan, t("baris.simpan_txt")) { menuSimpanTxt(i) },
            Pilihan(R.drawable.ic_posisi, t("baca.posisi_judul")) { pesan(t("baca.posisi_judul"), teksInfo(b)) }
        ))
    }

    fun menuBaca() {
        val b = Buku.aktif ?: return
        val isi = ArrayList<Pilihan>()
        isi.add(Pilihan(R.drawable.ic_lompat, t("menu.lompat")) { lompat() })
        isi.add(Pilihan(R.drawable.ic_bookmark, t("menu.tandai")) { tandai(posBaca) })
        isi.add(Pilihan(R.drawable.ic_daftar, t("menu.daftar_bookmark")) { pindah { layarTanda() } })
        isi.add(Pilihan(R.drawable.ic_posisi, t("baca.posisi_judul")) { pesan(t("baca.posisi_judul"), teksInfo(b)) })
        if (LayananBaca.berjalan && LayananBaca.kunciBuku == b.kunci) {
            isi.add(Pilihan(R.drawable.ic_suara, t("menu.ke_suara")) {
                posBaca = LayananBaca.posisi
                segarkan()
            })
            isi.add(Pilihan(R.drawable.ic_henti, t("beranda.hentikan")) { LayananBaca.kirim(this, LayananBaca.BERHENTI) })
        }
        isi.add(Pilihan(R.drawable.ic_pengaturan, t("menu.pengaturan_suara")) { menuSuara() })
        isi.add(Pilihan(R.drawable.ic_timer, t("menu.timer")) { menuTidur() })
        isi.add(Pilihan(R.drawable.ic_bahasa, t("menu.bahasa_buku", Teks.namaBahasa(b.bahasa))) { pilihBahasaBuku() })
        isi.add(Pilihan(R.drawable.ic_simpan, t("menu.simpan_txt")) { menuSimpanTxt(posBaca) })
        if (b.jenis == "pdf") isi.add(Pilihan(R.drawable.ic_ai, t("ai.menu_baca_ulang")) { menuAiBuku() })
        isi.add(Pilihan(R.drawable.ic_huruf, t("atur.ukuran")) { pilihUkuran { segarkan() } })
        if (hasilCari.isNotEmpty()) isi.add(Pilihan(R.drawable.ic_tutup, t("menu.tutup_cari")) {
            hasilCari = emptyList()
            indeksCari = -1
            segarkan()
        })
        menu(t("menu.judul"), isi)
    }

    fun ubahRapikan() {
        val b = Buku.aktif ?: return
        val nyala = !prefs.getBoolean("rapikan", true)
        prefs.edit().putBoolean("rapikan", nyala).apply()
        val cup = Format.cuplikan(b.isi.baris.getOrNull(posBaca) ?: "")
        b.isi = if (nyala) Format.rapikanIsi(b.isiAsli, b.jenis in JENIS_SAMBUNG) else b.isiAsli
        posBaca = Format.relokasi(b.isi.baris, posBaca, cup)
        if (LayananBaca.berjalan && LayananBaca.kunciBuku == b.kunci) LayananBaca.kirim(this, LayananBaca.MULAI, posBaca)
        umumkan(if (nyala) t("menu.rapikan_nyala") else t("menu.rapikan_mati"))
        segarkan()
    }

    fun daftarBahasaUmum(): List<String> = listOf(
        "id", "en", "ar", "ms", "es", "fr", "pt", "tr", "ur", "hi", "zh", "ja", "ko", "ru", "de", "it", "nl", "fa", "th", "bn", "vi", "fil", "sw", "he"
    )

    fun pilihBahasaBuku() {
        val b = Buku.aktif ?: return
        val kode = daftarBahasaUmum()
        pilih(t("menu.bahasa_pilih"), kode.map { Teks.namaBahasa(it) }) { k ->
            b.bahasa = kode[k]
            Simpan.aturBahasaBuku(this, b.kunci, kode[k])
            if (LayananBaca.bicara && LayananBaca.kunciBuku == b.kunci) LayananBaca.kirim(this, LayananBaca.MULAI, LayananBaca.posisi)
            umumkan(t("menu.bahasa_diatur", Teks.namaBahasa(kode[k])))
        }
    }

    fun lompat() {
        val b = Buku.aktif ?: return
        masukan(t("menu.lompat"), t("lompat.petunjuk", b.isi.baris.size), "", true) { s ->
            val p = Logika.tafsirLompat(s, b.isi.baris.size)
            if (p == null) umumkan(t("umum.tidak_dikenali")) else {
                posBaca = p
                pindahSuara = true
                segarkan()
            }
        }
    }

    fun tandai(i: Int) {
        val b = Buku.aktif ?: return
        val awal = t("baca.baris", i + 1) + ": " + Logika.potong(b.isi.baris[i], 40)
        masukan(t("tanda.baru"), t("tanda.beri_nama"), awal) { s ->
            Simpan.tambahTanda(this, b.catatan, Tanda(s.trim().ifEmpty { awal }, i, System.currentTimeMillis(), Format.cuplikan(b.isi.baris[i])))
            umumkan(t("tanda.disimpan"))
        }
    }

    fun tandaiCepat(i: Int) {
        val b = Buku.aktif ?: return
        Simpan.tambahTanda(this, b.catatan, Tanda(t("baca.baris", i + 1) + ": " + Logika.potong(b.isi.baris[i], 40), i, System.currentTimeMillis(), Format.cuplikan(b.isi.baris[i])))
        umumkan(t("tanda.disimpan_di", i + 1))
    }

    fun menuTidur() {
        val pilihan = listOf(0, 15, 30, 45, 60, 90, -1)
        val label = pilihan.map {
            when (it) {
                0 -> t("tidur.matikan")
                -1 -> t("tidur.akhir_bab_pilih")
                else -> t("tidur.menit", it)
            }
        }
        val kini = LayananBaca.infoTidur()
        pilih(if (kini == "") t("menu.timer") else t("menu.timer") + ". " + kini, label) { k ->
            val m = pilihan[k]
            LayananBaca.tidurBab = m == -1
            LayananBaca.tidurSampai = if (m > 0) System.currentTimeMillis() + m * 60000L else 0L
            umumkan(if (m == 0) t("tidur.dimatikan") else if (m == -1) t("tidur.akhir_bab_aktif") else t("tidur.sisa", m))
        }
    }

    private fun namaFormat(f: Ekspor.Format): String = t("ekspor.f_" + f.kode)

    // Simpan Sebagai: pilih format dulu (yang terakhir dipakai di atas), lalu pilih bagian buku.
    fun menuSimpanTxt(dari: Int) {
        val terakhir = prefs.getString("format_simpan", "txt") ?: "txt"
        val urut = Ekspor.SEMUA.sortedBy { if (it.kode == terakhir) 0 else 1 }
        menu(t("ekspor.judul"), urut.map { f ->
            Pilihan(R.drawable.ic_simpan, namaFormat(f) + (if (f.kode == terakhir) ", " + t("ekspor.terakhir") else "")) {
                prefs.edit().putString("format_simpan", f.kode).apply()
                pilihBagianSimpan(dari, f)
            }
        })
    }

    private fun pilihBagianSimpan(dari: Int, f: Ekspor.Format) {
        val b = Buku.aktif ?: return
        val n = b.isi.baris.size
        val akhirBab = Logika.akhirBab(b.isi.bab, dari, n)
        fun simpanRentang(r: IntRange) {
            val nama = b.judul + (if (r.first == 0 && r.last == n - 1) "" else " " + (r.first + 1) + "-" + (r.last + 1)) + "." + f.ekstensi
            val bagian = Ekspor.potong(b.judul, b.isi, r, b.bahasa.ifEmpty { "id" })
            val d = tunggu(t("ekspor.membuat", namaFormat(f)))
            Thread {
                val hasil = try {
                    if (f.kode == "pdf") EksporPdf.buat(bagian) else Ekspor.buat(f, bagian)
                } catch (e: Throwable) {
                    runOnUiThread {
                        d.dismiss()
                        pesan(t("umum.gagal"), pesanGalat(e))
                    }
                    return@Thread
                }
                runOnUiThread {
                    d.dismiss()
                    berkasUntukDisimpan = hasil
                    buatBerkas(K_SIMPAN_TXT, f.mime, nama)
                }
            }.start()
        }
        menu(t("ekspor.bagian", namaFormat(f)), listOf(
            Pilihan(R.drawable.ic_buku, t("txt.semua")) { simpanRentang(0 until n) },
            Pilihan(R.drawable.ic_simpan, t("txt.sampai_bab", dari + 1, akhirBab + 1)) { simpanRentang(dari..akhirBab) },
            Pilihan(R.drawable.ic_simpan, t("txt.sampai_akhir", dari + 1)) { simpanRentang(dari until n) },
            Pilihan(R.drawable.ic_lompat, t("txt.atur")) {
                masukan(t("txt.atur"), t("txt.atur_petunjuk"), "" + (dari + 1) + "-" + minOf(n, dari + 100), true) { s ->
                    val r = Logika.tafsirRentang(s, n)
                    if (r == null) umumkan(t("umum.tidak_dikenali")) else simpanRentang(r)
                }
            }
        ))
    }

    // =====================================================================
    // Cari, daftar isi, bookmark
    // =====================================================================

    fun layarCari() {
        val b = Buku.aktif ?: return
        val luar = kerangka(t("cari.judul"))
        val kepala = LinearLayout(this)
        kepala.orientation = LinearLayout.VERTICAL
        kepala.setPadding(dp(16), 0, dp(16), 0)
        val e = EditText(this)
        gayaIsian(e)
        e.hint = t("cari.petunjuk")
        e.contentDescription = t("cari.kata")
        e.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        kepala.addView(e, jarak(4))
        val jumlah = TextView(this)
        jumlah.setTextColor(W.REDUP)
        jumlah.textSize = 15f
        jumlah.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        kepala.addView(jumlah, jarak(4))
        luar.addView(kepala)
        val lv = ListView(this)
        val ad = Penyesuai(emptyList())
        lv.adapter = ad
        var hasil: List<Temuan> = emptyList()
        var kata = ""
        fun jalankan(q: String) {
            kata = q.trim()
            hasil = Logika.cari(b.isi.baris, kata)
            ad.isi = hasil.map { Baris(t("baca.baris", it.baris + 1) + ": " + it.cuplikan) }
            ad.notifyDataSetChanged()
            jumlah.text = when {
                kata.length < 2 -> t("cari.minimal")
                hasil.isEmpty() -> t("cari.tidak_ada")
                hasil.size >= 1000 -> t("cari.terlalu_banyak")
                else -> t("cari.jumlah", hasil.size)
            }
        }
        var tugas: Runnable? = null
        saatDiketik(e) { q ->
            tugas?.let { tangan.removeCallbacks(it) }
            val r = Runnable { jalankan(q) }
            tugas = r
            tangan.postDelayed(r, 450)
        }
        lv.setOnItemClickListener { _, _, i, _ ->
            val x = hasil.getOrNull(i) ?: return@setOnItemClickListener
            kataCari = kata
            hasilCari = hasil
            indeksCari = i
            posBaca = x.baris
            pindahSuara = true
            kembali()
        }
        luar.addView(lv, LinearLayout.LayoutParams(LP, 0, 1f))
        pasang(luar)
        if (kataCari != "") {
            e.setText(kataCari)
            e.setSelection(e.text.length)
        } else jalankan("")
    }

    fun daftarIsi() {
        val b = Buku.aktif ?: return
        if (b.isi.bab.isEmpty()) {
            pesan(t("isi.judul"), t("isi.tidak_ada"))
            return
        }
        val kini = Logika.babPada(b.isi.bab, posBaca)
        pindah {
            tampilDaftar(t("isi.judul"), b.isi.bab.map { bab ->
                Baris(bab.judul + (if (bab == kini) ", " + t("isi.sedang") else ""), {
                    posBaca = bab.baris
                    pindahSuara = true
                    kembali()
                }, ikon = if (bab == kini) R.drawable.ic_posisi else 0)
            }, saring = true)
        }
    }

    fun layarTanda() {
        val b = Buku.aktif ?: return
        val daftar = Simpan.tanda(this, b.kunci)
        tampilDaftar(t("tanda.judul_buku"), daftar.map { x ->
            val baris = Format.relokasi(b.isi.baris, x.baris, x.cup)
            Baris(x.nama + ", " + t("baca.baris", baris + 1), {
                menu(x.nama, listOf(
                    Pilihan(R.drawable.ic_buku, t("tanda.buka")) {
                        posBaca = baris
                        pindahSuara = true
                        kembali()
                    },
                    Pilihan(R.drawable.ic_huruf, t("tanda.ubah_nama")) {
                        masukan(t("tanda.ubah_nama"), t("tanda.nama_baru"), x.nama) { nm ->
                            Simpan.tulisTanda(this, b.catatan, daftar.map { if (it === x) Tanda(nm.trim().ifEmpty { x.nama }, x.baris, x.waktu, x.cup) else it })
                            segarkan()
                        }
                    },
                    Pilihan(R.drawable.ic_hapus, t("umum.hapus")) {
                        Simpan.tulisTanda(this, b.catatan, daftar.filter { it !== x })
                        umumkan(t("tanda.dihapus"))
                        segarkan()
                    }
                ))
            }, ikon = R.drawable.ic_bookmark)
        }, t("tanda.kosong")) {
            tombol(t("tanda.tambah"), R.drawable.ic_tambah) { tandai(posBaca) }
        }
    }

    fun layarRiwayat() {
        val r = Simpan.riwayat(this)
        tampilDaftar(t("beranda.riwayat"), r.map { c ->
            val p = Logika.persen(Simpan.posisi(this, c.kunci), c.total)
            Baris(t("beranda.lanjutkan_isi", c.judul, p), { bukaCatatan(c, -1) }, {
                tanya(t("riwayat.hapus_judul"), t("riwayat.hapus_isi", c.judul), t("umum.hapus")) {
                    Simpan.hapusRiwayat(this, c.kunci)
                    segarkan()
                }
            }, ikon = R.drawable.ic_buku)
        }, t("riwayat.kosong")) {
            if (r.isNotEmpty()) {
                teks(t("riwayat.petunjuk"), W.REDUP, 15f)
                tombolBahaya(t("riwayat.hapus_semua"), R.drawable.ic_hapus) {
                    tanya(t("riwayat.hapus_semua"), t("riwayat.hapus_semua_isi"), t("umum.hapus")) {
                        Simpan.kosongkanRiwayat(this@MainActivity)
                        segarkan()
                    }
                }
            }
        }
    }

    fun layarSemuaTanda() {
        val s = Simpan.semuaTanda(this)
        tampilDaftar(t("beranda.bookmark"), s.map { (c, x) ->
            Baris(c.judul + ": " + x.nama, { bukaCatatan(c, x.baris) }, ikon = R.drawable.ic_bookmark)
        }, t("tanda.kosong_semua"), saring = true)
    }

    // =====================================================================
    // Cari kata di satu folder
    // =====================================================================

    fun mulaiCariFolder() {
        if (Penyimpanan.izinSemua(this)) {
            val ada = (prefs.getString("folder_berkas", "") ?: "").let { if (it != "" && Penyimpanan.bisaDibaca(File(it))) File(it) else null }
            val isi = ArrayList<Pilihan>()
            if (ada != null) isi.add(Pilihan(R.drawable.ic_riwayat, t("simpan.terakhir", judulFolder(ada))) { pindah { layarCariFolder(SimpulBerkas(ada), judulFolder(ada)) } })
            for (p in Penyimpanan.daftar(this)) {
                val ikon = if (p.jenis == Penyimpanan.USB) R.drawable.ic_usb else if (p.jenis == Penyimpanan.KARTU) R.drawable.ic_kartu else R.drawable.ic_hp
                isi.add(Pilihan(ikon, p.nama) { bukaPenyimpanan(p, true) })
            }
            menu(t("carif.pilih_folder"), isi)
            return
        }
        val f = prefs.getString("folder_dok", null)
        if (f != null && punyaIzinDok(f)) pindah { layarCariFolder(SimpulDok.akar(Uri.parse(f))) }
        else pesan(t("carif.pilih_folder"), t("carif.pilih_folder_isi")) { pilihFolder(K_FOLDER_CARI) }
    }

    class TemuanFolder(val s: Simpul, val t: Temuan)

    fun layarCariFolder(akar: Simpul, judul: String = akar.nama) {
        val luar = kerangka(t("carif.judul", judul))
        val kepala = LinearLayout(this)
        kepala.orientation = LinearLayout.VERTICAL
        kepala.setPadding(dp(16), 0, dp(16), 0)
        val e = EditText(this)
        gayaIsian(e)
        e.hint = t("cari.petunjuk")
        e.contentDescription = t("cari.kata")
        e.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        kepala.addView(e, jarak(6))
        val status = TextView(this)
        status.setTextColor(W.REDUP)
        status.textSize = 15f
        status.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        status.text = t("carif.keterangan")
        val lv = ListView(this)
        val ad = Penyesuai(emptyList())
        lv.adapter = ad
        var hasil: List<TemuanFolder> = emptyList()
        var batal = false
        var kataJalan = ""
        val mulai = buatTombol(t("carif.mulai"), W.EMAS, W.NAVY, R.drawable.ic_cari) {}
        mulai.setOnClickListener {
            val k = e.text.toString().trim()
            if (k.length < 2) {
                umumkan(t("cari.minimal"))
                return@setOnClickListener
            }
            sembunyikanPapanKetik()
            kataJalan = k
            mulai.isEnabled = false
            status.text = t("carif.mencari")
            Thread {
                val kumpul = ArrayList<TemuanFolder>()
                var berkas = 0
                var umumTerakhir = System.currentTimeMillis()
                fun jelajahi(s: Simpul, dalam: Int) {
                    if (batal || kumpul.size >= 500) return
                    val anak = try {
                        s.anak(this)
                    } catch (x: Exception) {
                        emptyList()
                    }
                    for (a in anak.sortedWith { p, q -> Format.urutAlami.compare(p.nama, q.nama) }) {
                        if (batal || kumpul.size >= 500) return
                        if (Penyimpanan.disembunyikan(a)) continue
                        if (a.folder) {
                            if (dalam < 6) jelajahi(a, dalam + 1)
                            continue
                        }
                        if (a.jenis !in Logika.JENIS_BUKU || a.ukuran > 40L * 1024 * 1024) continue
                        berkas++
                        try {
                            val data = bacaByte(a.uri)
                            val isi = if (a.jenis == "pdf") {
                                val kunci = Simpan.kunci(a.uri.toString(), "")
                                PdfBaca.keIsi(PdfBaca.ambilSimpanan(this, kunci, data.size) ?: PdfBaca.baca(this, data))
                            } else Logika.dariByte(a.nama, data)
                            Logika.cari(isi.baris, k, 50).forEach { kumpul.add(TemuanFolder(a, it)) }
                        } catch (x: Throwable) {
                        }
                        val kini = System.currentTimeMillis()
                        if (kini - umumTerakhir > 4000) {
                            umumTerakhir = kini
                            val n = berkas
                            val m = kumpul.size
                            runOnUiThread { if (!batal) status.text = t("carif.kemajuan", n, m) }
                        }
                    }
                }
                jelajahi(akar, 0)
                runOnUiThread {
                    if (batal) return@runOnUiThread
                    mulai.isEnabled = true
                    hasil = kumpul
                    ad.isi = kumpul.map { Baris(it.s.nama + ", " + t("baca.baris", it.t.baris + 1) + ": " + it.t.cuplikan, ikon = R.drawable.ic_dokumen) }
                    ad.notifyDataSetChanged()
                    status.text = if (kumpul.isEmpty()) t("carif.selesai_kosong", berkas) else t("carif.selesai", berkas, kumpul.size)
                }
            }.start()
        }
        kepala.addView(mulai, jarak(6))
        kepala.addView(status, jarak(4))
        luar.addView(kepala)
        lv.setOnItemClickListener { _, _, i, _ ->
            val x = hasil.getOrNull(i) ?: return@setOnItemClickListener
            muatBuku(x.s.uri, x.s.nama, "", x.t.baris, kataJalan)
        }
        luar.addView(lv, LinearLayout.LayoutParams(LP, 0, 1f))
        pasang(luar)
        padaTutup = { batal = true }
    }

    // =====================================================================
    // Pengaturan (simpel) dan Pengaturan Lanjutan
    // =====================================================================

    fun labelKali(v: Int): String = String.format(Locale.US, "%.2f", v / 100f).trimEnd('0').trimEnd('.').let {
        if (Teks.kode == "en") it else it.replace('.', ',')
    }.let { t("atur.kali", it) }

    // Memilih angka (kecepatan atau nada) dan langsung menerapkannya.
    fun pilihAngka(kunci: String, judul: String, nilai: List<Int>, kini: Int, tombol: Button?) {
        pilih(judul + ": " + labelKali(kini), nilai.map { labelKali(it) + (if (it == 100) ", " + t("atur.normal") else "") }) { k ->
            prefs.edit().putInt(kunci, nilai[k]).apply()
            tombol?.let { beriTeks(it, judul + ": " + labelKali(nilai[k])) }
            terapkan(judul, labelKali(nilai[k]))
        }
    }

    fun pilihLaju(tombol: Button?) {
        val nilai = (50..300 step 25).toList()
        pilih(t("sbc.kecepatan_latin") + ": " + labelKali(MesinSuara.lajuLatin(this)), nilai.map { labelKali(it) + (if (it == 100) ", " + t("atur.normal") else "") }) { k ->
            prefs.edit().putInt("laju_latin", nilai[k]).apply()
            tombol?.let { beriTeks(it, t("sbc.kecepatan_latin") + ": " + labelKali(nilai[k])) }
            terapkan(t("atur.kecepatan"), labelKali(nilai[k]))
        }
    }

    fun pilihUkuran(lalu: () -> Unit) {
        val nilai = (14..36 step 2).toList()
        pilih(t("atur.ukuran") + ": " + prefs.getInt("ukuran", 20), nilai.map { "" + it + (if (it == 20) ", " + t("atur.bawaan") else "") }) { k ->
            prefs.edit().putInt("ukuran", nilai[k]).apply()
            lalu()
        }
    }

    private fun labelTanda(v: Int) = when (v) {
        0 -> t("atur.tanda_semua")
        2 -> t("atur.tanda_tidak")
        else -> t("atur.tanda_sebagian")
    }

    fun layarPengaturan(): Unit = tampil(t("beranda.pengaturan")) {
        var tLaju: Button? = null
        tLaju = tombol(t("sbc.kecepatan_latin") + ": " + labelKali(MesinSuara.lajuLatin(this@MainActivity)), R.drawable.ic_kecepatan) { pilihLaju(tLaju) }
        tombol(t("atur.uji"), R.drawable.ic_suara) { ujiSuara() }
        tombol(t("sb.judul"), R.drawable.ic_bahasa) { pindah { layarSuaraBacaan() } }
        tombol(t("ai.judul"), R.drawable.ic_ai) { pindah { layarAi() } }
        tombol(t("pembaruan.periksa"), R.drawable.ic_unduh) { periksaPembaruan(false) }
        var tUji: Button? = null
        fun labelUji() = t("pembaruan.ikut_uji") + ": " + (if (Pembaruan.ikutUji(this@MainActivity)) t("umum.nyala") else t("umum.mati"))
        tUji = tombol(labelUji(), R.drawable.ic_centang) {
            val baru = !Pembaruan.ikutUji(this@MainActivity)
            Pembaruan.aturIkutUji(this@MainActivity, baru)
            tUji?.let { beriTeks(it, labelUji()) }
            if (baru) pesan(t("pembaruan.ikut_uji"), t("pembaruan.ikut_uji_isi")) else umumkan(labelUji())
        }
        var tRapi: Button? = null
        fun labelRapi() = t("atur.rapikan") + ": " + (if (prefs.getBoolean("rapikan", true)) t("umum.nyala") else t("umum.mati"))
        tRapi = tombol(labelRapi(), R.drawable.ic_rapikan) {
            prefs.edit().putBoolean("rapikan", !prefs.getBoolean("rapikan", true)).apply()
            tRapi?.let { beriTeks(it, labelRapi()) }
            umumkan(t("umum.disimpan_nilai", t("atur.rapikan"), if (prefs.getBoolean("rapikan", true)) t("umum.nyala") else t("umum.mati")))
            Buku.aktif?.let { b ->
                b.isi = if (prefs.getBoolean("rapikan", true)) Format.rapikanIsi(b.isiAsli, b.jenis in JENIS_SAMBUNG) else b.isiAsli
                if (LayananBaca.berjalan && LayananBaca.kunciBuku == b.kunci) LayananBaca.kirim(this@MainActivity, LayananBaca.MULAI, LayananBaca.posisi.coerceIn(0, b.isi.baris.size - 1))
            }
        }
        var tTanda: Button? = null
        tTanda = tombol(t("atur.tanda") + ": " + labelTanda(prefs.getInt("tanda_baca", 1)), R.drawable.ic_daftar) { pilihTanda(tTanda) }
        var tUk: Button? = null
        tUk = tombol(t("atur.ukuran") + ": " + prefs.getInt("ukuran", 20), R.drawable.ic_huruf) {
            pilihUkuran { tUk?.let { beriTeks(it, t("atur.ukuran") + ": " + prefs.getInt("ukuran", 20)) } }
        }
        tombol(t("atur.bahasa_ui") + ": " + (Teks.NAMA_ASLI[Teks.kode] ?: Teks.kode), R.drawable.ic_bahasa) {
            val kode = listOf("") + Teks.BAHASA
            pilih(t("atur.bahasa_ui"), kode.map { if (it == "") t("atur.ikut_hp") else Teks.NAMA_ASLI[it] ?: it }) { k ->
                prefs.edit().putString("bahasa_ui", kode[k]).apply()
                Teks.muat(this@MainActivity)
                keAwal { beranda() }
                pindah { layarPengaturan() }
            }
        }
        tombol(t("atur.lanjutan"), R.drawable.ic_pengaturan) { pindah { layarLanjutan() } }
    }

    fun ujiSuara() {
        if (LayananBaca.bicara) {
            umumkan(t("atur.uji_jeda_dulu"))
            return
        }
        LayananBaca.kirim(this, LayananBaca.UJI)
    }

    fun layarLanjutan(): Unit = tampil(t("atur.lanjutan")) {
        bagian(t("lanjut.suara"))
        tombol(t("sb.judul"), R.drawable.ic_bahasa) { pindah { layarSuaraBacaan() } }
        var tJeda: Button? = null
        fun labelJeda(v: Int) = if (v == 0) t("lanjut.jeda_tanpa") else t("lanjut.jeda_detik", String.format(Locale.US, "%.1f", v / 1000f))
        tJeda = tombol(t("lanjut.jeda") + ": " + labelJeda(prefs.getInt("jeda_paragraf", 0)), R.drawable.ic_timer) {
            val nilai = listOf(0, 300, 700, 1200, 2000)
            pilih(t("lanjut.jeda"), nilai.map { labelJeda(it) }) { k ->
                prefs.edit().putInt("jeda_paragraf", nilai[k]).apply()
                tJeda?.let { beriTeks(it, t("lanjut.jeda") + ": " + labelJeda(nilai[k])) }
                terapkan(t("lanjut.jeda"), labelJeda(nilai[k]))
            }
        }
        fun pilihanCentang(kunci: String, bawaan: Boolean, label: String) {
            centang(label, prefs.getBoolean(kunci, bawaan)) {
                prefs.edit().putBoolean(kunci, it).apply()
                terapkan(label, if (it) t("umum.nyala") else t("umum.mati"))
            }
        }
        pilihanCentang("lafal_otomatis", true, t("lanjut.lafal_otomatis"))
        pilihanCentang("lewati_arab_rusak", true, t("lanjut.lewati_arab_rusak"))
        pilihanCentang("abaikan_suara_lain", true, t("lanjut.abaikan_suara_lain"))
        teks(t("lanjut.abaikan_ket"), W.REDUP, 15f)
        pilihanCentang("lewati_emoji", true, t("lanjut.lewati_emoji"))
        pilihanCentang("tautan_pendek", true, t("lanjut.tautan_pendek"))
        pilihanCentang("kamus_aktif", true, t("lanjut.kamus_aktif"))
        tombol(t("lanjut.kamus_atur"), R.drawable.ic_daftar) { pindah { layarKamus() } }
        tombolUtama(t("lanjut.simpan_uji"), R.drawable.ic_centang) {
            pesan(t("lanjut.simpan_uji"), ringkasanSuara()) { ujiSuara() }
        }

        bagian(t("lanjut.tampilan"))
        centang(t("lanjut.mode_teks"), prefs.getBoolean("mode_teks", false)) {
            prefs.edit().putBoolean("mode_teks", it).apply()
            umumkan(t("umum.disimpan_nilai", t("lanjut.mode_teks"), if (it) t("umum.nyala") else t("umum.mati")))
        }
        centang(t("lanjut.terang"), prefs.getBoolean("terang", false)) { prefs.edit().putBoolean("terang", it).apply() }

        bagian(t("lanjut.cadangan"))
        teks(t("lanjut.cadangan_ket"), W.REDUP, 15f)
        tombol(t("lanjut.cadangan_simpan"), R.drawable.ic_simpan) { buatBerkas(K_SIMPAN_CADANGAN, "application/json", "joni-pembaca-ebook-cadangan.json") }
        tombol(t("lanjut.cadangan_pulihkan"), R.drawable.ic_pulihkan) {
            mulaiAktivitas(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), K_BACA_CADANGAN)
        }
    }

    // ---------- Suara per Bahasa (seperti Pelita Muslim, tapi untuk semua bahasa) ----------


    // Pengaturan Suara Bacaan, mencontoh Pelita Muslim: mesin, suara, kecepatan, dan nada untuk Latin dan untuk Arab.
    fun layarSuaraBacaan(): Unit = tampil(t("sb.judul")) {
        teks(t("sbc.petunjuk"), W.REDUP, 15f)
        bagian(t("sbc.latin"))
        var tMl: Button? = null
        tMl = tombol(t("sbc.mesin_latin") + ": " + labelMesin(MesinSuara.mesinLatin(this@MainActivity)), R.drawable.ic_suara) {
            pilihMesinUntuk("mesin_latin", t("sbc.mesin_latin"), tMl) { segarkan() }
        }
        tombol(t("sbc.suara_latin") + ": " + labelVarian("suara_latin"), R.drawable.ic_bahasa) {
            pilihVarian(MesinSuara.mesinLatin(this@MainActivity), "suara_latin", t("sbc.suara_latin"), false)
        }
        var tLl: Button? = null
        tLl = tombol(t("sbc.kecepatan_latin") + ": " + labelKali(MesinSuara.lajuLatin(this@MainActivity)), R.drawable.ic_kecepatan) {
            pilihAngka("laju_latin", t("sbc.kecepatan_latin"), (50..300 step 25).toList(), MesinSuara.lajuLatin(this@MainActivity), tLl)
        }
        var tNl: Button? = null
        tNl = tombol(t("sbc.nada_latin") + ": " + labelKali(MesinSuara.nadaLatin(this@MainActivity)), R.drawable.ic_suara) {
            pilihAngka("nada_latin", t("sbc.nada_latin"), (50..200 step 10).toList(), MesinSuara.nadaLatin(this@MainActivity), tNl)
        }
        bagian(t("sbc.arab"))
        var tMa: Button? = null
        tMa = tombol(t("sbc.mesin_arab") + ": " + labelMesin(MesinSuara.mesinArab(this@MainActivity)), R.drawable.ic_suara) {
            pilihMesinUntuk("mesin_arab", t("sbc.mesin_arab"), tMa) { segarkan() }
        }
        tombol(t("sbc.suara_arab") + ": " + labelVarian("suara_arab"), R.drawable.ic_bahasa) {
            pilihVarian(MesinSuara.mesinArab(this@MainActivity), "suara_arab", t("sbc.suara_arab"), true)
        }
        var tLa: Button? = null
        tLa = tombol(t("sbc.kecepatan_arab") + ": " + labelKali(MesinSuara.lajuArab(this@MainActivity)), R.drawable.ic_kecepatan) {
            pilihAngka("laju_arab", t("sbc.kecepatan_arab"), (50..300 step 25).toList(), MesinSuara.lajuArab(this@MainActivity), tLa)
        }
        var tNa: Button? = null
        tNa = tombol(t("sbc.nada_arab") + ": " + labelKali(MesinSuara.nadaArab(this@MainActivity)), R.drawable.ic_suara) {
            pilihAngka("nada_arab", t("sbc.nada_arab"), (50..200 step 10).toList(), MesinSuara.nadaArab(this@MainActivity), tNa)
        }
        bagian(t("sbc.umum"))
        tombolUtama(t("sbc.uji"), R.drawable.ic_main) {
            if (LayananBaca.bicara) umumkan(t("atur.uji_jeda_dulu")) else pesan(t("lanjut.simpan_uji"), ringkasanSuara()) { ujiSuara() }
        }
        tombol(t("sbc.normal"), R.drawable.ic_pulihkan) {
            prefs.edit().putInt("laju_latin", 100).putInt("laju_arab", 100).putInt("nada_latin", 100).putInt("nada_arab", 100).apply()
            terapkan(t("sbc.normal"), labelKali(100))
            segarkan()
        }
        tombol(t("periksa.pengaturan_hp"), R.drawable.ic_pengaturan) { bukaPengaturanTts() }
    }

    private fun labelVarian(kunci: String): String {
        val n = prefs.getString(kunci, "") ?: ""
        return if (n == "") t("sbc.otomatis") else prefs.getString(kunci + "_label", n) ?: n
    }

    // Daftar varian suara dari mesin yang dipilih: untuk Arab hanya suara Arab, untuk Latin suara Indonesia, Melayu, dan Inggris.
    private fun pilihVarian(paket: String, kunci: String, judul: String, arab: Boolean) {
        umumkan(t("sbc.mencari_suara"))
        var tt: android.speech.tts.TextToSpeech? = null
        val dengar = android.speech.tts.TextToSpeech.OnInitListener { st ->
            val daftar = try {
                if (st == android.speech.tts.TextToSpeech.SUCCESS) tt?.voices?.filter { v ->
                    val l = v.locale.language
                    val cocok = if (arab) l == "ar" else l in setOf("id", "in", "ms", "en")
                    cocok && !v.features.contains(android.speech.tts.TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
                }?.sortedWith(compareBy({ it.locale.language }, { it.locale.country }, { it.name })) ?: emptyList() else emptyList()
            } catch (e: Exception) {
                emptyList()
            }
            try {
                tt?.shutdown()
            } catch (e: Exception) {
            }
            runOnUiThread {
                if (daftar.isEmpty()) {
                    pesan(judul, if (arab) t("sbc.tidak_ada_arab") else t("sbc.tidak_ada_latin"))
                    return@runOnUiThread
                }
                val label = daftar.mapIndexed { i, v ->
                    v.locale.getDisplayName(Teks.lokal()) + ", " + t("periksa.varian", i + 1) +
                        (if (v.isNetworkConnectionRequired) ", " + t("periksa.butuh_internet") else "")
                }
                pilih(judul, listOf(t("sbc.otomatis")) + label) { w ->
                    if (w == 0) prefs.edit().remove(kunci).remove(kunci + "_label").apply()
                    else prefs.edit().putString(kunci, daftar[w - 1].name).putString(kunci + "_label", label[w - 1]).apply()
                    terapkan(judul, if (w == 0) t("sbc.otomatis") else label[w - 1])
                    segarkan()
                }
            }
        }
        tt = if (paket == "") android.speech.tts.TextToSpeech(this, dengar) else android.speech.tts.TextToSpeech(this, dengar, paket)
    }

    fun bukaUnduhSuara(paket: String) {
        try {
            startActivity(Intent(android.speech.tts.TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).setPackage(paket).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            bukaPengaturanTts()
        }
    }

    fun bukaPengaturanTts() {
        try {
            startActivity(Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            umumkan(t("galat.pengaturan"))
        }
    }

    fun bukaPlayStore(paket: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$paket")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$paket")))
            } catch (x: Exception) {
                umumkan(t("umum.gagal"))
            }
        }
    }

    fun layarKamus(): Unit = tampil(t("lanjut.kamus_atur")) {
        teks(t("kamus.petunjuk1"), W.REDUP, 15f)
        teks(t("kamus.petunjuk2"), W.REDUP, 15f)
        val e = isian(t("kamus.isi"), prefs.getString("kamus", Logika.KAMUS_BAWAAN) ?: "", banyak = true)
        tombolUtama(t("kamus.simpan"), R.drawable.ic_simpan) {
            prefs.edit().putString("kamus", e.text.toString()).apply()
            umumkan(t("kamus.disimpan", Logika.bacaKamus(e.text.toString()).size))
            LayananBaca.kirim(this@MainActivity, LayananBaca.TERAPKAN)
        }
        tombol(t("kamus.bawaan"), R.drawable.ic_pulihkan) {
            tanya(t("kamus.bawaan"), t("kamus.bawaan_isi"), t("umum.ganti")) {
                prefs.edit().putString("kamus", Logika.KAMUS_BAWAAN).apply()
                segarkan()
            }
        }
    }

    // =====================================================================
    // Petunjuk dan tentang
    // =====================================================================

    fun layarPetunjuk(): Unit = tampil(t("beranda.petunjuk")) {
        for (i in 1..7) {
            bagian(t("petunjuk.judul$i"))
            teks(t("petunjuk.isi$i"))
        }
    }

    fun layarTentang(): Unit = tampil(t("beranda.tentang")) {
        kartu("JONI Pembaca Ebook", t("tentang.versi", BuildConfig.VERSION_NAME), R.drawable.ic_buku)
        tombol(t("pembaruan.periksa"), R.drawable.ic_unduh) { periksaPembaruan(false) }
        if (Awan.masuk(this@MainActivity)) tombol(t("laporan.kirim_masalah"), R.drawable.ic_email) { pindah { layarKirimMasalah(null) } }
        teks(t("tentang.isi"))
        teks(t("tentang.pembuat"))
        teks(t("tentang.saran"))
        teks("marjoni.rizki@gmail.com")
        tombolUtama(t("tentang.email"), R.drawable.ic_email) {
            val i = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:marjoni.rizki@gmail.com"))
                .putExtra(Intent.EXTRA_SUBJECT, "JONI Pembaca Ebook " + BuildConfig.VERSION_NAME)
                .putExtra(Intent.EXTRA_TEXT, "\n\n---\nJONI Pembaca Ebook " + BuildConfig.VERSION_NAME + ", Android " + Build.VERSION.RELEASE + ", " + Build.MANUFACTURER + " " + Build.MODEL)
            try {
                startActivity(i)
            } catch (e: Exception) {
                umumkan(t("tentang.tanpa_email"))
            }
        }
    }
}
