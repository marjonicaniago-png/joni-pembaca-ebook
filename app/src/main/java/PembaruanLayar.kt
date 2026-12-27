package com.bangjoni.pembacaebook

import android.app.AlertDialog
import java.io.File

// Tampilan Periksa Pembaruan: menawarkan versi baru, mengunduh, memeriksa, lalu membuka layar pemasangan Android.

private var menungguIzinPasang: File? = null
@Volatile private var sedangMemeriksa = false

private fun MainActivity.pesanGagalPembaruan(e: Throwable): String = when ((e as? Pembaruan.GagalPembaruan)?.jenis) {
    "jaringan" -> t("pembaruan.gagal_jaringan")
    "putus" -> t("pembaruan.gagal_putus")
    "server" -> t("pembaruan.gagal_server")
    "ruang" -> t("pembaruan.gagal_ruang", e.message ?: "")
    "sidik_jari" -> t("pembaruan.gagal_sidik")
    "tanda_tangan" -> t("pembaruan.gagal_tanda")
    "rusak" -> t("pembaruan.gagal_rusak")
    "batal" -> t("pembaruan.dibatalkan")
    else -> t("pembaruan.gagal_jaringan")
}

// Catatan pembaruan disimpan sementara, supaya bisa dikirim ke pembuat bila pembaruan gagal.
private val catatanPembaruan = java.util.Collections.synchronizedList(ArrayList<String>())

private fun catat(s: String) {
    android.util.Log.i("JONIPEMBARUAN", s)
    catatanPembaruan.add(java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT).format(java.util.Date()) + " " + s)
    while (catatanPembaruan.size > 200) catatanPembaruan.removeAt(0)
}

// Pesan gagal pembaruan, dengan tombol untuk mengirim catatannya ke pembuat (bila sudah masuk akun).
private fun MainActivity.pesanGagalDenganLaporan(e: Throwable) {
    val isi = pesanGagalPembaruan(e)
    val b = AlertDialog.Builder(this).setTitle(t("pembaruan.judul")).setMessage(isi).setNegativeButton(t("umum.tutup"), null)
    if ((e as? Pembaruan.GagalPembaruan)?.jenis != "batal" && Awan.masuk(this))
        b.setPositiveButton(t("pembaruan.kirim_laporan")) { _, _ ->
            val catatan = synchronized(catatanPembaruan) { catatanPembaruan.joinToString("\n") }
            kirimLaporanMasalah("Pembaruan gagal: " + (e.message ?: e.toString()), "--- Catatan Pembaruan ---\n" + catatan) {}
        }
    b.show()
}

// diam = true: pemeriksaan otomatis saat aplikasi dibuka; tidak ada pesan bila sudah terbaru atau gagal.
fun MainActivity.periksaPembaruan(diam: Boolean) {
    if (sedangMemeriksa) return
    sedangMemeriksa = true
    if (!diam) umumkan(t("pembaruan.memeriksa"))
    Thread {
        try {
            val i = Pembaruan.periksa(this)
            catat("periksa: " + (i?.let { "versi ${it.nama} (${it.kode}) saluran ${it.saluran}" } ?: "sudah terbaru"))
            val r = i?.let { Pembaruan.rencana(this, it) }
            if (r != null) catat("rencana: " + (if (r.tambalan != null) "tambalan" else "APK utuh") + " untuk ${r.ke}, ukuran unduhan ${r.ukuranUnduh} bita")
            runOnUiThread {
                val perlu = Pembaruan.perluAndroid
                if (i != null && r != null) tawarkanPembaruan(i, r)
                else if (perlu > 0) {
                    // Sekali saja saat pemeriksaan otomatis, supaya tidak mengganggu setiap hari.
                    if (!diam || !prefs.getBoolean("pesan_android_$perlu", false)) {
                        prefs.edit().putBoolean("pesan_android_$perlu", true).apply()
                        pesan(t("pembaruan.judul"), t("pembaruan.perlu_android", Pembaruan.namaAndroid(perlu)))
                    }
                }
                else if (!diam) pesan(t("pembaruan.judul"), t("pembaruan.terbaru", BuildConfig.VERSION_NAME))
            }
        } catch (e: Throwable) {
            catat("periksa gagal: " + (e.message ?: e.toString()))
            if (!diam) runOnUiThread { pesan(t("pembaruan.judul"), pesanGagalPembaruan(e)) }
        } finally {
            sedangMemeriksa = false
        }
    }.start()
}

// Ukuran dalam MB dengan satu angka di belakang koma, misalnya 4,2 MB.
fun ukuranMb(b: Long): String = String.format(java.util.Locale.forLanguageTag(Teks.kode), "%.1f MB", b / 1_000_000.0)

fun MainActivity.tawarkanPembaruan(i: Pembaruan.Info, r: Pembaruan.Rencana) {
    val ukuran = if (r.ukuranUnduh > 0) "\n" + (if (r.tambalan != null) t("pembaruan.ukuran_tambalan", ukuranMb(r.ukuranUnduh), ukuranMb(r.penuh.ukuran))
        else t("pembaruan.ukuran", ukuranMb(r.ukuranUnduh))) else ""
    val isi = t("pembaruan.tersedia", i.nama, BuildConfig.VERSION_NAME) + ukuran +
        (if (i.saluran == "uji") "\n" + t("pembaruan.versi_uji") else "") +
        (if (i.catatan.isNotBlank()) "\n\n" + t("pembaruan.apa_baru") + "\n" + i.catatan else "")
    AlertDialog.Builder(this).setTitle(t("pembaruan.judul")).setMessage(isi)
        .setPositiveButton(t("pembaruan.unduh_pasang")) { _, _ -> unduhPembaruan(i, r) }
        .setNegativeButton(t("pembaruan.nanti"), null).show()
}

private fun MainActivity.unduhPembaruan(i: Pembaruan.Info, r: Pembaruan.Rencana) {
    var batal = false
    val tampil = android.widget.TextView(this)
    tampil.setPadding(dp(24), dp(12), dp(24), dp(12))
    tampil.textSize = 17f
    tampil.text = t("pembaruan.mengunduh", 0)
    val dialog = AlertDialog.Builder(this).setTitle(t("pembaruan.judul")).setView(tampil)
        .setNegativeButton(t("umum.batal")) { _, _ -> batal = true }.setCancelable(false).show()
    var diumumkan = -1
    Thread {
        try {
            catat("unduh " + (r.tambalan?.url ?: r.penuh.url))
            val f = Pembaruan.unduh(this, i, r, { p ->
                runOnUiThread { tampil.text = t("pembaruan.mengunduh", p) }
                // Pembaca layar diberi tahu setiap 25 persen.
                if (p / 25 != diumumkan) {
                    diumumkan = p / 25
                    if (p in 1..99) runOnUiThread { umumkan(t("pembaruan.mengunduh", p)) }
                }
            }, { batal }, { catat(it) })
            catat("sidik jari cocok, tanda tangan cocok")
            runOnUiThread {
                dialog.dismiss()
                lanjutPasang(f)
            }
        } catch (e: Throwable) {
            catat("unduh gagal: " + (e.message ?: e.toString()) + " jenis=" + (e as? Pembaruan.GagalPembaruan)?.jenis)
            runOnUiThread {
                dialog.dismiss()
                pesanGagalDenganLaporan(e)
            }
        }
    }.start()
}

private fun MainActivity.lanjutPasang(f: File) {
    if (!Pembaruan.bolehPasang(this)) {
        menungguIzinPasang = f
        catat("perlu izin pasang dari sumber ini")
        AlertDialog.Builder(this).setTitle(t("pembaruan.judul")).setMessage(t("pembaruan.izin_isi"))
            .setPositiveButton(t("pembaruan.buka_izin")) { _, _ -> Pembaruan.bukaIzinPasang(this) }
            .setNegativeButton(t("umum.batal")) { _, _ -> menungguIzinPasang = null }.show()
        return
    }
    catat("membuka pemasang Android")
    try {
        Pembaruan.pasang(this, f)
    } catch (e: Throwable) {
        catat("pemasang gagal dibuka: " + (e.message ?: e.toString()))
        pesan(t("pembaruan.judul"), t("pembaruan.gagal_pasang"))
    }
}

// Dipanggil saat aplikasi kembali ke depan: bila izin pasang baru saja diberikan, lanjutkan pemasangan.
fun MainActivity.lanjutPembaruanSetelahIzin() {
    val f = menungguIzinPasang ?: return
    if (!Pembaruan.bolehPasang(this)) return
    menungguIzinPasang = null
    if (f.exists()) lanjutPasang(f)
}
