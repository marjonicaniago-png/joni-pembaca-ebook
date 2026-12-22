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

// ---------- Akun dan bantuan ----------

fun MainActivity.layarAkun(): Unit = tampil(t("akun.judul")) {
    if (Awan.masuk(this@layarAkun)) kartu(t("akun.masuk_sebagai"), Awan.email(this@layarAkun).ifBlank { Awan.nama(this@layarAkun) }, R.drawable.ic_kartu)
    bagian(t("bantu.judul"))
    teks(t("bantu.ringkas"), W.REDUP, 15f)
    var tBantu: android.widget.Button? = null
    fun labelBantu() = t("bantu.judul") + ": " + (if (Bantu.diizinkan(this@layarAkun)) t("umum.nyala") else t("umum.mati"))
    tBantu = tombol(labelBantu(), R.drawable.ic_centang) {
        if (Bantu.diizinkan(this@layarAkun)) {
            Bantu.atur(this@layarAkun, false)
            tBantu?.let { beriTeks(it, labelBantu()) }
            umumkan(labelBantu())
        } else tanya(t("bantu.judul"), t("bantu.penjelasan"), t("bantu.setuju")) {
            Bantu.atur(this@layarAkun, true)
            tBantu?.let { beriTeks(it, labelBantu()) }
            umumkan(labelBantu())
            Bantu.kirimAntrean(this@layarAkun)
        }
    }
    if (Bantu.diizinkan(this@layarAkun)) teks(t("bantu.terkirim_hari_ini", Awan.terkirimHariIni(this@layarAkun, "contoh"), Bantu.BATAS_HARIAN), W.REDUP, 15f)
    if (!Pusat.boleh(this@layarAkun, "bantu")) teks(t("bantu.dijeda_pusat"), W.REDUP, 15f)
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
