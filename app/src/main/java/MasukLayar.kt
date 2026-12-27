package com.bangjoni.pembacaebook

import android.os.CancellationSignal
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CredentialManagerCallback
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetCredentialResponse
import androidx.credentials.exceptions.ClearCredentialException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential

// ---------- Masuk dengan akun Google (wajib, cukup sekali saat ada internet) ----------

fun MainActivity.layarMasuk(): Unit = tampil(t("masuk.judul")) {
    kartu("JONI Pembaca Ebook", t("masuk.sambutan"), R.drawable.ic_buku)
    teks(t("masuk.alasan"))
    tombolUtama(t("masuk.tombol"), R.drawable.ic_kartu) { mulaiMasuk() }
    teks(t("masuk.internet"), W.REDUP, 15f)
    teks(t("masuk.privasi"), W.REDUP, 15f)
    tombol(t("beranda.tentang"), R.drawable.ic_info) { pindah { layarTentang() } }
}

fun MainActivity.mulaiMasuk() {
    val cm = CredentialManager.create(this)
    val opsi = GetSignInWithGoogleOption.Builder(Awan.KLIEN_WEB).build()
    val minta = GetCredentialRequest.Builder().addCredentialOption(opsi).build()
    umumkan(t("masuk.membuka"))
    cm.getCredentialAsync(this, minta, CancellationSignal(), mainExecutor,
        object : CredentialManagerCallback<GetCredentialResponse, GetCredentialException> {
            override fun onResult(result: GetCredentialResponse) {
                val k = result.credential
                if (k is CustomCredential && k.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val tokenGoogle = try {
                        GoogleIdTokenCredential.createFrom(k.data).idToken
                    } catch (e: Exception) {
                        pesan(t("masuk.gagal"), t("masuk.gagal_isi", e.message ?: ""))
                        return
                    }
                    val d = tunggu(t("masuk.memeriksa"))
                    Thread {
                        val galat = try {
                            Awan.masukGoogle(this@mulaiMasuk, tokenGoogle)
                            null
                        } catch (e: Exception) {
                            e
                        }
                        runOnUiThread {
                            d.dismiss()
                            if (galat == null) setelahMasuk(true)
                            else pesan(t("masuk.gagal"), if (galat is java.io.IOException) t("masuk.tanpa_internet") else t("masuk.gagal_isi", galat.message ?: ""))
                        }
                    }.start()
                } else pesan(t("masuk.gagal"), t("masuk.gagal_isi", k.type))
            }

            override fun onError(e: GetCredentialException) {
                when (e) {
                    is GetCredentialCancellationException -> umumkan(t("masuk.dibatalkan"))
                    is NoCredentialException -> pesan(t("masuk.gagal"), t("masuk.tanpa_akun"))
                    else -> pesan(t("masuk.gagal"), if ((e.message ?: "").contains("network", true)) t("masuk.tanpa_internet") else t("masuk.gagal_isi", e.message ?: e.type))
                }
            }
        })
}

// Setelah masuk: beranda, lalu layanan latar (pengaturan dari jauh, laporan tertunda, antrean bantuan).
fun MainActivity.setelahMasuk(baru: Boolean) {
    if (baru) {
        umumkan(t("masuk.berhasil", Awan.email(this).ifBlank { Awan.nama(this) }))
        keAwal { beranda() }
        niatTertunda?.let {
            niatTertunda = null
            tanganiNiatLuar(it)
        }
    }
    mulaiLayananAwan()
}

fun MainActivity.mulaiLayananAwan() {
    if (!Awan.masuk(this)) return
    Thread {
        val ok = Pusat.segarkan(this)
        Laporan.kirimTertunda(this)
        Bantu.kirimAntrean(this)
        if (ok) runOnUiThread { tampilkanPengumuman() }
    }.start()
}

fun MainActivity.tampilkanPengumuman() {
    // Versi terlalu lama (misalnya ada perbaikan penting): minta perbarui.
    if (Pusat.versiMinimal(this) > BuildConfig.VERSION_CODE) {
        tanya(t("pusat.perlu_baru"), t("pusat.perlu_baru_isi"), t("pembaruan.periksa")) { periksaPembaruan(false) }
        return
    }
    val (id, teks) = Pusat.pengumumanBaru(this) ?: return
    Pusat.tandaiDibaca(this, id)
    pesan(t("pusat.pengumuman"), teks)
}

// ---------- Perjanjian pemakaian (wajib sekali, setelah masuk) ----------

fun MainActivity.layarPerjanjian(): Unit = tampil(t("perjanjian.judul")) {
    teks(t("perjanjian.pembuka"))
    bagian(t("perjanjian.yang_dikirim"))
    teks(t("perjanjian.dikirim_isi"))
    bagian(t("perjanjian.tidak_dikirim"))
    teks(t("perjanjian.tidak_isi"))
    bagian(t("perjanjian.manfaat"))
    teks(t("perjanjian.manfaat_isi"))
    bagian(t("perjanjian.hak"))
    teks(t("perjanjian.hak_isi"))
    tombolUtama(t("perjanjian.setuju"), R.drawable.ic_centang) {
        Bantu.aturSetuju(this@layarPerjanjian, true)
        android.util.Log.i("JONIAWAN", "perjanjian disetujui")
        umumkan(t("perjanjian.terima_kasih"))
        Bantu.kirimAntrean(this@layarPerjanjian)
        keAwal { beranda() }
        niatTertunda?.let {
            niatTertunda = null
            tanganiNiatLuar(it)
        }
    }
    tombol(t("perjanjian.tidak_setuju"), R.drawable.ic_tutup) {
        tanya(t("perjanjian.tidak_setuju"), t("perjanjian.tidak_setuju_isi"), t("akun.keluar")) {
            Awan.keluar(this@layarPerjanjian)
            keAwal { beranda() }
        }
    }
}

// Tarik persetujuan: pengiriman berhenti, permintaan hapus data dikirim (atau ditunda bila tanpa internet),
// lalu perjanjian ditampilkan lagi; aplikasi baru bisa dipakai bila pengguna setuju kembali.
fun MainActivity.tarikPersetujuan() {
    Bantu.aturSetuju(this, false)
    Bantu.hapusAntrean(this)
    android.util.Log.i("JONIAWAN", "persetujuan ditarik, permintaan hapus data dikirim")
    Laporan.simpanTertunda(this, "hapus", Laporan.kepala() + "\nPermintaan menarik persetujuan dan menghapus semua contoh akun ini.")
    Laporan.kirimTertunda(this, paksa = true)
    pesan(t("bantu.tarik"), t("bantu.tarik_selesai")) { keAwal { beranda() } }
}

// ---------- Akun dan bantuan ----------

fun MainActivity.layarAkun(): Unit = tampil(t("akun.judul")) {
    if (Awan.masuk(this@layarAkun)) kartu(t("akun.masuk_sebagai"), Awan.email(this@layarAkun).ifBlank { Awan.nama(this@layarAkun) }, R.drawable.ic_kartu)
    bagian(t("bantu.judul"))
    teks(t("bantu.status_wajib"), W.REDUP, 15f)
    teks(t("bantu.terkirim_hari_ini", Awan.terkirimHariIni(this@layarAkun, "contoh"), Bantu.BATAS_HARIAN), W.REDUP, 15f)
    if (!Pusat.boleh(this@layarAkun, "bantu")) teks(t("bantu.dijeda_pusat"), W.REDUP, 15f)
    teks(t("bantu.belajar_sendiri", BelajarSendiri.jumlah(this@layarAkun)), W.REDUP, 15f)
    teks(t("bantu.dilewati", Bantu.jumlahLewat(this@layarAkun)), W.REDUP, 15f)
    val tStat = teks(Pusat.statistikTeks(this@layarAkun), W.REDUP, 15f)
    Thread {
        if (Pusat.segarkanStatistik(this@layarAkun)) runOnUiThread { tStat.text = Pusat.statistikTeks(this@layarAkun) }
    }.start()
    var tTulisan: android.widget.Button? = null
    fun labelTulisan() = t("bantu.tulisan") + ": " + (if (Bantu.tulisanDiizinkan(this@layarAkun)) t("umum.nyala") else t("umum.mati"))
    tTulisan = tombol(labelTulisan(), R.drawable.ic_centang) {
        if (Bantu.tulisanDiizinkan(this@layarAkun)) {
            Bantu.aturTulisan(this@layarAkun, false)
            tTulisan?.let { beriTeks(it, labelTulisan()) }
            umumkan(labelTulisan())
        } else tanya(t("bantu.tulisan"), t("bantu.tulisan_isi"), t("bantu.setuju")) {
            Bantu.aturTulisan(this@layarAkun, true)
            tTulisan?.let { beriTeks(it, labelTulisan()) }
            umumkan(labelTulisan())
        }
    }
    tombolBahaya(t("bantu.tarik"), R.drawable.ic_tutup) {
        tanya(t("bantu.tarik"), t("bantu.tarik_isi"), t("bantu.tarik_ya")) { tarikPersetujuan() }
    }
    bagian(t("laporan.judul"))
    var tLap: android.widget.Button? = null
    fun labelLap() = t("laporan.otomatis") + ": " + (if (Laporan.otomatis(this@layarAkun)) t("umum.nyala") else t("umum.mati"))
    tLap = tombol(labelLap(), R.drawable.ic_centang) {
        Laporan.aturOtomatis(this@layarAkun, !Laporan.otomatis(this@layarAkun))
        tLap?.let { beriTeks(it, labelLap()) }
        umumkan(labelLap())
    }
    teks(t("laporan.otomatis_isi"), W.REDUP, 15f)
    tombol(t("laporan.kirim_masalah"), R.drawable.ic_email) { pindah { layarKirimMasalah(null) } }
    val umum = Pusat.pengumumanTerakhir(this@layarAkun)
    if (umum.isNotBlank()) tombol(t("pusat.pengumuman"), R.drawable.ic_notif) { pesan(t("pusat.pengumuman"), umum) }
    bagian(t("akun.judul"))
    teks(t("akun.pengenal_belajar", Otak.also { it.muat(this@layarAkun) }.keterangan), W.REDUP, 15f)
    tombolBahaya(t("akun.keluar"), R.drawable.ic_tutup) {
        tanya(t("akun.keluar"), t("akun.keluar_isi"), t("akun.keluar")) {
            Awan.keluar(this@layarAkun)
            try {
                CredentialManager.create(this@layarAkun).clearCredentialStateAsync(ClearCredentialStateRequest(), null, mainExecutor,
                    object : CredentialManagerCallback<Void?, ClearCredentialException> {
                        override fun onResult(result: Void?) {}
                        override fun onError(e: ClearCredentialException) {}
                    })
            } catch (e: Exception) {
            }
            keAwal { beranda() }
        }
    }
}

// Laporan masalah: tulisan pengguna, boleh disertai laporan kamera terakhir. Dibaca pembuat di Firebase.
fun MainActivity.layarKirimMasalah(laporanKamera: String?): Unit = tampil(t("laporan.kirim_masalah")) {
    teks(t("laporan.masalah_petunjuk"), W.REDUP, 15f)
    val e = isian(t("laporan.masalah_isi"), "", banyak = true)
    var sertakan = laporanKamera != null
    if (laporanKamera != null) centang(t("laporan.sertakan_kamera"), true) { sertakan = it }
    tombolUtama(t("laporan.kirim"), R.drawable.ic_email) {
        val tulisan = e.text.toString().trim()
        if (tulisan.isEmpty() && !sertakan) {
            umumkan(t("laporan.masalah_kosong"))
            return@tombolUtama
        }
        kirimLaporanMasalah(tulisan, if (sertakan) laporanKamera else null) { ok -> if (ok) kembali() }
    }
}

fun MainActivity.kirimLaporanMasalah(tulisan: String, laporanKamera: String?, lalu: (Boolean) -> Unit) {
    if (!Awan.masuk(this)) {
        pesan(t("laporan.gagal"), t("laporan.perlu_masuk"))
        lalu(false)
        return
    }
    val teks = Laporan.kepala() + "\n\n" + tulisan + (if (laporanKamera != null) "\n\n--- Laporan Kamera ---\n" + laporanKamera.takeLast(24000) else "")
    val d = tunggu(t("laporan.mengirim"))
    Thread {
        val ok = try {
            Laporan.kirim(this, "masalah", teks)
        } catch (e: Exception) {
            android.util.Log.i("JONIAWAN", "laporan masalah gagal: ${e.message}")
            false
        }
        android.util.Log.i("JONIAWAN", "laporan masalah " + if (ok) "terkirim" else "gagal")
        runOnUiThread {
            d.dismiss()
            if (ok) pesan(t("laporan.terkirim"), t("laporan.terkirim_isi")) { lalu(true) }
            else {
                pesan(t("laporan.gagal"), t("laporan.gagal_isi"))
                lalu(false)
            }
        }
    }.start()
}

// Untuk tombol di layar kamera: kirim laporan kamera dengan catatan singkat (boleh kosong).
fun MainActivity.kirimLaporanKamera(laporan: String) {
    masukan(t("laporan.kirim_kamera"), t("laporan.catatan_kamera"), "") { catatan ->
        kirimLaporanMasalah(catatan.trim(), laporan) {}
    }
}

// Saklar fitur dari jauh: bila fitur sedang dimatikan, pengguna diberi tahu dan fitur tidak dibuka.
fun MainActivity.fiturBoleh(fitur: String): Boolean {
    if (Pusat.boleh(this, fitur)) return true
    pesan(t("pusat.fitur_mati"), Pusat.pesanMati(this))
    return false
}
