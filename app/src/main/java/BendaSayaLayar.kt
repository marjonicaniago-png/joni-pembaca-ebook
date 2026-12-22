package com.bangjoni.pembacaebook

import android.content.Intent
import android.graphics.Bitmap
import android.media.ToneGenerator
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.camera.view.PreviewView

// Tampilan Benda Saya: daftar benda/uang yang diajarkan, mengajari benda baru lewat kamera, Kamus Saya, cadangan.

const val JUMLAH_FOTO_AJARI = 6

fun MainActivity.layarBendaSaya(): Unit = tampil(t("benda.judul")) {
    teks(t("benda.penjelasan"), W.REDUP, 15f)
    tombolUtama(t("benda.tambah_benda"), R.drawable.ic_kamera) {
        masukan(t("benda.tambah_benda"), t("benda.nama_isi"), "") { n ->
            val nama = n.trim()
            if (nama.isEmpty()) return@masukan
            val i = BendaSaya.tambah(this@layarBendaSaya, nama, BendaSaya.JENIS_BENDA, 0.0, "IDR")
            mulaiAjari(i)
        }
    }
    tombol(t("benda.tambah_uang"), R.drawable.ic_uang) {
        masukan(t("benda.tambah_uang"), t("benda.nilai_isi"), "", angka = true) { n ->
            val nilai = n.filter { it.isDigit() }.toDoubleOrNull() ?: return@masukan
            if (nilai <= 0) return@masukan
            val i = BendaSaya.tambah(this@layarBendaSaya, Kamera2.kalimatUang(nilai, "IDR", Teks.kode), BendaSaya.JENIS_UANG, nilai, "IDR")
            mulaiAjari(i)
        }
    }
    val l = BendaSaya.daftar(this@layarBendaSaya).toList()
    if (l.isNotEmpty()) {
        bagian(t("benda.daftar"))
        for (i in l) {
            val ket = (if (i.jenis == BendaSaya.JENIS_UANG) t("benda.jenis_uang") else t("benda.jenis_benda")) + ", " + t("benda.jumlah_foto", i.sidik.size)
            kartu(i.nama, ket, if (i.jenis == BendaSaya.JENIS_UANG) R.drawable.ic_uang else R.drawable.ic_lihat) { menuBenda(i) }
        }
    }
    bagian(t("benda.lainnya"))
    tombol(t("kamus.judul"), R.drawable.ic_buku) { pindah { layarKamusSaya() } }
    tombol(t("benda.cadangkan"), R.drawable.ic_simpan) {
        if (BendaSaya.daftar(this@layarBendaSaya).isEmpty()) umumkan(t("benda.kosong"))
        else {
            val i = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json")
                .putExtra(Intent.EXTRA_TITLE, "Benda Saya JONI.json")
            @Suppress("DEPRECATION")
            startActivityForResult(i, MainActivity.K_BENDA_SIMPAN)
        }
    }
    tombol(t("benda.pulihkan"), R.drawable.ic_pulihkan) {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        @Suppress("DEPRECATION")
        startActivityForResult(i, MainActivity.K_BENDA_BACA)
    }
}

private fun MainActivity.menuBenda(i: BendaSaya.Item) {
    menu(i.nama, listOf(
        Pilihan(R.drawable.ic_kamera, t("benda.tambah_foto")) { mulaiAjari(i) },
        Pilihan(R.drawable.ic_centang, t("benda.ubah_nama")) {
            masukan(t("benda.ubah_nama"), t("benda.nama_isi"), i.nama) { n ->
                if (n.isNotBlank()) {
                    i.nama = n.trim()
                    BendaSaya.simpan(this)
                    segarkan()
                }
            }
        },
        Pilihan(R.drawable.ic_tutup, t("benda.hapus")) {
            pilih(t("benda.hapus") + ": " + i.nama + "?", listOf(t("ai.ya_hapus"), t("umum.batal"))) { k ->
                if (k == 0) {
                    BendaSaya.hapus(this, i)
                    umumkan(t("benda.dihapus"))
                    segarkan()
                }
            }
        }
    ))
}

fun MainActivity.layarKamusSaya(): Unit = tampil(t("kamus.judul")) {
    teks(t("kamus.penjelasan"), W.REDUP, 15f)
    tombolUtama(t("kamus.ubah"), R.drawable.ic_centang) {
        val baru = synchronized(KamusSaya.terakhir) { KamusSaya.terakhir.toList().reversed() }
        val pil = baru + t("kamus.ketik_sendiri")
        pilih(t("kamus.pilih_sebutan"), pil) { k ->
            fun lanjut(lama: String) {
                pilih(lama, listOf(t("kamus.ganti_nama"), t("kamus.sembunyikan"))) { a ->
                    if (a == 0) masukan(t("kamus.ganti_nama"), lama, lama) { b ->
                        if (b.isNotBlank()) {
                            KamusSaya.atur(this@layarKamusSaya, lama, b.trim())
                            segarkan()
                        }
                    } else {
                        KamusSaya.atur(this@layarKamusSaya, lama, "")
                        segarkan()
                    }
                }
            }
            if (k < baru.size) lanjut(baru[k])
            else masukan(t("kamus.ketik_sendiri"), t("kamus.sebutan_lama"), "") { s -> if (s.isNotBlank()) lanjut(s.trim().lowercase()) }
        }
    }
    val semua = KamusSaya.semua(this@layarKamusSaya)
    if (semua.isEmpty()) teks(t("kamus.kosong"), W.REDUP, 15f)
    for ((lama, baru) in semua) {
        kartu(lama, if (baru.isEmpty()) t("kamus.disembunyikan") else t("kamus.menjadi", baru), R.drawable.ic_centang) {
            pilih(lama, listOf(t("kamus.kembalikan"), t("umum.batal"))) { k ->
                if (k == 0) {
                    KamusSaya.hapus(this@layarKamusSaya, lama)
                    segarkan()
                }
            }
        }
    }
}

// Mengajari benda: kamera terbuka, pengguna memegang benda di depan kamera, aplikasi memotret beberapa kali dari sisi berbeda.
fun MainActivity.mulaiAjari(i: BendaSaya.Item) {
    if (checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
        kameraTertunda = { mulaiAjari(i) }
        requestPermissions(arrayOf(android.Manifest.permission.CAMERA), K_IZIN_KAMERA)
        return
    }
    pindah { layarAjari(i) }
}

private fun MainActivity.layarAjari(i: BendaSaya.Item) {
    val suara = SuaraKamera(this)
    val luar = kerangka(t("benda.ajari_judul", i.nama))
    val isi = LinearLayout(this)
    isi.orientation = LinearLayout.VERTICAL
    isi.setPadding(dp(16), dp(6), dp(16), dp(16))
    luar.addView(isi, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
    val status = TextView(this)
    status.textSize = 17f
    status.setTextColor(W.TEKS)
    status.text = t("benda.ajari_petunjuk")
    isi.addView(status, jarak(10))
    fun bilang(s: String) = runOnUiThread {
        status.text = s
        suara.ucap(s)
    }
    val kamera = Kamera(this)
    kameraAktif = kamera
    window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    val awal = i.sidik.size
    var diambil = 0
    var thumbSebelum: IntArray? = null
    var thumbFoto: IntArray? = null
    var diamSejak = System.currentTimeMillis()
    var waktuFoto = 0L
    var selesai = false
    padaTutup = {
        selesai = true
        suara.matikan()
        kamera.berhenti()
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (kameraAktif === kamera) kameraAktif = null
        if (diambil > 0) BendaSaya.simpan(this)
    }
    isi.addView(buatTombol(t("kamera.selesai"), W.TOMBOL, W.TEKS, R.drawable.ic_tutup) { kembali() }, jarak(14))
    val pratinjau = PreviewView(this)
    pratinjau.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    isi.addView(pratinjau, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(260)))
    pasang(luar)
    kamera.jedaAnalisis = 500L
    val analis: (Bitmap) -> Unit = analis@{ bmp ->
        if (selesai) {
            bmp.recycle()
            return@analis
        }
        val kecil = Bitmap.createScaledBitmap(bmp, 24, 32, true)
        val titik = IntArray(24 * 32)
        kecil.getPixels(titik, 0, 24, 0, 0, 24, 32)
        kecil.recycle()
        val thumb = Sekitar2.abuAbu(titik)
        val kini = System.currentTimeMillis()
        if (Sekitar2.beda(thumb, thumbSebelum) > 8) diamSejak = kini
        thumbSebelum = thumb
        if (Sekitar2.kecerahan(titik) < 35) {
            if (kini - waktuFoto > 4000) {
                waktuFoto = kini
                bilang(t("benda.terlalu_gelap"))
            }
            bmp.recycle()
            return@analis
        }
        // Foto diambil bila HP diam sebentar dan pemandangan cukup berbeda dari foto sebelumnya (sisi lain benda).
        val berbeda = thumbFoto == null || Sekitar2.beda(thumb, thumbFoto) > 5 || kini - waktuFoto > 5000
        if (kini - diamSejak > 700 && berbeda && kini - waktuFoto > 1500) {
            val s = Pengenal80.sidik(this, bmp)
            if (s != null) {
                synchronized(i) { i.sidik.add(s) }
                diambil++
                thumbFoto = thumb
                waktuFoto = kini
                bunyi(ToneGenerator.TONE_PROP_ACK, 120)
                getar(80)
                if (diambil >= JUMLAH_FOTO_AJARI) {
                    selesai = true
                    BendaSaya.simpan(this)
                    android.util.Log.i("JONIKAMERA", "ajari selesai: ${i.nama}, ${i.sidik.size} sidik")
                    bilang(t("benda.ajari_selesai", i.nama))
                    tangan.postDelayed({ kembali() }, 2500)
                } else bilang(t("benda.ajari_lanjut", diambil, JUMLAH_FOTO_AJARI))
            } else bilang(t("benda.ajari_gagal"))
        }
        bmp.recycle()
    }
    suara.ucap(t("benda.ajari_petunjuk"))
    pratinjau.post {
        kamera.mulai(pratinjau, analis, {
            android.util.Log.i("JONIKAMERA", "ajari mulai: ${i.nama}, sudah ada $awal sidik")
        }, { g ->
            bilang(t("kamera.gagal_buka"))
            pesan(t("kamera.judul"), t("kamera.gagal_buka") + "\n\n" + g)
        })
    }
}

// Hanya untuk uji otomatis di emulator: mengajari benda dari gambar (potongan sedikit berbeda), tanpa kamera.
fun MainActivity.ajariDariGambar(nama: String, b: Bitmap): Int {
    val i = BendaSaya.tambah(this, nama, BendaSaya.JENIS_BENDA, 0.0, "IDR")
    val w = b.width
    val h = b.height
    val potong = listOf(0.0 to 0.0, 0.04 to 0.0, 0.0 to 0.04, 0.03 to 0.03, 0.05 to 0.02, 0.02 to 0.05)
    for ((dx, dy) in potong) {
        val x = (w * dx).toInt()
        val y = (h * dy).toInt()
        val p = Bitmap.createBitmap(b, x, y, (w * 0.94).toInt(), (h * 0.94).toInt())
        Pengenal80.sidik(this, p)?.let { i.sidik.add(it) }
        p.recycle()
    }
    BendaSaya.simpan(this)
    return i.sidik.size
}
