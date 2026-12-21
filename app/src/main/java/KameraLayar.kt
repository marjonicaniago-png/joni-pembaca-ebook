package com.bangjoni.pembacaebook

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.camera.view.PreviewView
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Layar Baca dari Kamera: Baca Langsung, Bacakan Saja, Bacakan dan Simpan, dan Kenali Uang.

const val MODE_LANGSUNG = "langsung"
const val MODE_SAJA = "saja"
const val MODE_SIMPAN = "simpan"
const val MODE_UANG = "uang"
val MODE_KAMERA = listOf(MODE_LANGSUNG, MODE_SAJA, MODE_SIMPAN, MODE_UANG)

// Keadaan satu kali membuka kamera.
class SesiKamera(val mode: String, var bukuId: String?) {
    @Volatile var dijeda = false
    @Volatile var sedangProses = false
    @Volatile var terakhirDiucap = ""
    var barisTerakhir: List<String> = emptyList()
    @Volatile var tulisanFotoTerakhir = ""
    @Volatile var gantiTerakhir = false

    // Panduan arah
    var arahTerakhir = ""
    var waktuArah = 0L
    var pasBerturut = 0
    var waktuMulai = System.currentTimeMillis()

    // Baca Langsung
    var calon = ""
    var calonBerturut = 0

    // Uang
    var uangCalon: Int? = null
    var uangBerturut = 0
    var uangDisebut: Int? = null
    var waktuUangTerlihat = 0L
    var waktuTanpaUang = System.currentTimeMillis()
    @Volatile var tanyaAiBerjalan = false
    var waktuTanyaAi = 0L
    var jumlahkan = false
    var total = 0L

    // Laporan langkah demi langkah, bisa disalin pengguna untuk dikirim ke pembuat aplikasi.
    private val laporan = ArrayList<String>()
    private val awal = System.currentTimeMillis()
    var bingkai = 0
    var bingkaiTulisan = 0
    var waktuGalatTulisan = 0L
    fun catat(s: String) = synchronized(laporan) {
        if (laporan.size > 300) laporan.removeAt(0)
        laporan.add("%.1f s: %s".format((System.currentTimeMillis() - awal) / 1000.0, s))
    }
    fun teksLaporan(): String = synchronized(laporan) { laporan.joinToString("\n") }
}

// Suara arahan kamera: memakai mesin suara Latin pilihan pengguna, terpisah dari pembaca layar.
class SuaraKamera(c: android.content.Context) {
    private var tts: TextToSpeech? = null
    @Volatile private var siap = false
    @Volatile private var tertunda: String? = null
    var catat: ((String) -> Unit)? = null

    init {
        val paket = MesinSuara.mesinLatin(c)
        val laju = MesinSuara.lajuLatin(c) / 100f
        val dengar = TextToSpeech.OnInitListener { st ->
            val t = tts
            if (st == TextToSpeech.SUCCESS && t != null) {
                val bhs = if (Teks.kode == "id") Locale("id", "ID") else Locale.forLanguageTag(Teks.kode)
                val r = t.setLanguage(bhs)
                if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) t.setLanguage(Locale("id", "ID"))
                t.setSpeechRate(laju.coerceIn(0.5f, 3f))
                siap = true
                catat?.invoke("suara arahan siap")
                tertunda?.let { ucap(it) }
                tertunda = null
            } else catat?.invoke("suara arahan gagal dibuat: status $st")
        }
        tts = if (paket == "") TextToSpeech(c, dengar) else TextToSpeech(c, dengar, paket)
    }

    fun ucap(s: String) {
        if (!siap) {
            tertunda = s
            return
        }
        try {
            tts?.speak(s, TextToSpeech.QUEUE_FLUSH, null, "arah")
        } catch (e: Throwable) {
        }
    }

    fun diam() {
        try {
            tts?.stop()
        } catch (e: Throwable) {
        }
    }

    fun matikan() {
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (e: Throwable) {
        }
        tts = null
    }
}

private var sesiKamera: SesiKamera? = null
private var kameraTertunda: (() -> Unit)? = null
const val K_IZIN_KAMERA = 77

fun MainActivity.namaModeKamera(m: String): String = t("kamera.mode_$m")

// Menu pilihan cara membaca dari kamera.
fun MainActivity.layarKameraMenu(): Unit = tampil(t("kamera.judul")) {
    teks(t("kamera.penjelasan"), W.REDUP, 15f)
    val akhir = prefs.getString("mode_kamera", "") ?: ""
    if (akhir in MODE_KAMERA) {
        tombolUtama(t("kamera.lanjutkan", namaModeKamera(akhir)), R.drawable.ic_main) { mulaiKamera(akhir, null) }
    }
    kartu(namaModeKamera(MODE_LANGSUNG), t("kamera.ket_langsung"), R.drawable.ic_cari) { mulaiKamera(MODE_LANGSUNG, null) }
    kartu(namaModeKamera(MODE_SAJA), t("kamera.ket_saja"), R.drawable.ic_kamera) { mulaiKamera(MODE_SAJA, null) }
    kartu(namaModeKamera(MODE_SIMPAN), t("kamera.ket_simpan"), R.drawable.ic_simpan) { pilihBukuKamera() }
    kartu(namaModeKamera(MODE_UANG), t("kamera.ket_uang"), R.drawable.ic_uang) { mulaiKamera(MODE_UANG, null) }
    tombol(t("kamera.petunjuk"), R.drawable.ic_bantuan) { pesan(t("kamera.petunjuk"), t("kamera.petunjuk_isi")) }
    val daftar = BukuKamera.daftar(this@layarKameraMenu)
    if (daftar.isNotEmpty()) {
        bagian(t("kamera.buku_saya"))
        for (b in daftar.take(20)) {
            kartu(b.judul, t("kamera.jumlah_halaman", b.halaman), R.drawable.ic_buku) { menuBukuKamera(b) }
        }
    }
}

private fun MainActivity.menuBukuKamera(b: BukuKamera.Info) {
    menu(b.judul, listOf(
        Pilihan(R.drawable.ic_buku, t("kamera.buka_buku")) { bukaBukuKamera(b.id) },
        Pilihan(R.drawable.ic_main, t("kamera.lanjut_foto")) { mulaiKamera(MODE_SIMPAN, b.id) },
        Pilihan(R.drawable.ic_tutup, t("kamera.hapus_buku")) {
            pilih(t("kamera.hapus_buku") + "?", listOf(t("ai.ya_hapus"), t("umum.batal"))) { k ->
                if (k == 0) {
                    BukuKamera.hapus(this, b.id)
                    umumkan(t("kamera.buku_dihapus"))
                    segarkan()
                }
            }
        }
    ))
}

// Bacakan dan Simpan: beri nama buku baru (boleh dilewati) atau lanjutkan buku yang ada.
private fun MainActivity.pilihBukuKamera() {
    val ada = BukuKamera.daftar(this)
    val awal = t("kamera.nama_otomatis", SimpleDateFormat("d MMM yyyy HH.mm", Locale.getDefault()).format(Date()))
    fun bukuBaru() = masukan(t("kamera.nama_buku"), t("kamera.nama_buku_isi"), awal) { s ->
        val b = BukuKamera.baru(this, s.ifBlank { awal })
        mulaiKamera(MODE_SIMPAN, b.id)
    }
    if (ada.isEmpty()) {
        bukuBaru()
        return
    }
    menu(namaModeKamera(MODE_SIMPAN), listOf(Pilihan(R.drawable.ic_simpan, t("kamera.buku_baru")) { bukuBaru() }) +
        ada.take(10).map { b -> Pilihan(R.drawable.ic_buku, t("kamera.lanjut_buku", b.judul, b.halaman)) { mulaiKamera(MODE_SIMPAN, b.id) } })
}

fun MainActivity.bukaBukuKamera(id: String) {
    val f = BukuKamera.bangun(this, id)
    muatBuku(Uri.fromFile(f), f.name, "", -1)
}

fun MainActivity.mulaiKamera(mode: String, bukuId: String?) {
    if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
        kameraTertunda = { mulaiKamera(mode, bukuId) }
        requestPermissions(arrayOf(Manifest.permission.CAMERA), K_IZIN_KAMERA)
        return
    }
    prefs.edit().putString("mode_kamera", mode).apply()
    pindah { layarKamera(mode, bukuId) }
}

// Dipanggil MainActivity setelah pengguna menjawab izin kamera.
fun MainActivity.hasilIzinKamera(diberi: Boolean) {
    val f = kameraTertunda
    kameraTertunda = null
    if (diberi) f?.invoke() else pesan(t("kamera.judul"), t("kamera.izin_ditolak"))
}

private fun MainActivity.getar(ms: Long) {
    try {
        val v: Vibrator? = if (Build.VERSION.SDK_INT >= 31) getSystemService(VibratorManager::class.java)?.defaultVibrator
        else @Suppress("DEPRECATION") getSystemService(Vibrator::class.java)
        v?.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
    } catch (e: Throwable) {
    }
}

private val nada by lazy {
    try {
        ToneGenerator(AudioManager.STREAM_MUSIC, 80)
    } catch (e: Throwable) {
        null
    }
}

private fun bunyi(jenis: Int, ms: Int) {
    try {
        nada?.startTone(jenis, ms)
    } catch (e: Throwable) {
    }
}

fun MainActivity.layarKamera(mode: String, bukuId: String?) {
    val sesi = SesiKamera(mode, bukuId)
    sesiKamera = sesi
    sesi.catat("buka layar kamera, cara $mode, Android ${Build.VERSION.SDK_INT}, ${Build.MANUFACTURER} ${Build.MODEL}")
    sesi.catat("Bantuan AI: " + (if (Ai.aktif(this)) "menyala" else "mati"))
    val suara = SuaraKamera(this)
    suara.catat = { sesi.catat(it) }
    val judul = if (mode == MODE_SIMPAN && bukuId != null) BukuKamera.info(this, bukuId)?.judul ?: namaModeKamera(mode) else namaModeKamera(mode)
    val luar = kerangka(judul)
    val isi = LinearLayout(this)
    isi.orientation = LinearLayout.VERTICAL
    isi.setPadding(dp(16), 0, dp(16), dp(16))
    luar.addView(isi, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

    val status = TextView(this)
    status.textSize = 16f
    status.setTextColor(W.TEKS)
    fun aturStatus(s: String) = runOnUiThread { status.text = s }
    isi.addView(status, jarak(8))
    if (mode == MODE_SIMPAN && bukuId != null) {
        aturStatus(t("kamera.status_buku", judul, (BukuKamera.info(this, bukuId)?.halaman ?: 0) + 1))
    } else aturStatus(t("kamera.menyiapkan"))

    val pratinjau = PreviewView(this)
    pratinjau.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    isi.addView(pratinjau, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(220)).apply { bottomMargin = dp(10) })

    val tombolBawah = LinearLayout(this)
    tombolBawah.orientation = LinearLayout.VERTICAL
    isi.addView(tombolBawah)

    val kamera = Kamera(this)
    kameraAktif = kamera
    padaTutup = {
        sesi.dijeda = true
        suara.matikan()
        kamera.berhenti()
        if (kameraAktif === kamera) kameraAktif = null
        if (sesiKamera === sesi) sesiKamera = null
        if (LayananBaca.bicara) LayananBaca.kirim(this, LayananBaca.JEDA)
    }

    // Satu pengumuman lewat pembaca layar, tidak diulang terlalu sering.
    fun arahkan(kode: String, paksa: Boolean = false) {
        if (!paksa && LayananBaca.bicara) return
        val kini = System.currentTimeMillis()
        val beda = kode != sesi.arahTerakhir
        if (!paksa && !beda && kini - sesi.waktuArah < 3500) return
        if (!paksa && beda && kini - sesi.waktuArah < 1200) return
        sesi.arahTerakhir = kode
        sesi.waktuArah = kini
        sesi.catat("arahan: $kode")
        runOnUiThread { status.text = t("kamera.arah_$kode") }
        suara.ucap(t("kamera.arah_$kode"))
    }

    // Kalimat penting (siap, gagal, hasil uang) diucapkan dengan suara aplikasi dan ditulis di layar.
    fun bilang(s: String) {
        sesi.catat("ucap: $s")
        runOnUiThread { status.text = s }
        suara.ucap(s)
    }

    fun ucap(baris: List<String>) = runOnUiThread {
        suara.diam()
        sesi.catat("membacakan ${baris.size} baris")
        sesi.barisTerakhir = baris
        ucapkanBaris(baris)
    }

    // ---------- Membaca foto (Bacakan Saja, Bacakan dan Simpan) ----------
    fun bacaFoto(bmp: Bitmap, tulisanBingkai: String) {
        Thread {
            var baris: List<String> = emptyList()
            var pakaiAi = false
            if (Ai.aktif(this)) {
                aturStatus(t("kamera.membaca_ai"))
                try {
                    val h = Ai.bacaGambar(this, Kamera.jpeg(bmp), { d -> aturStatus(t("ai.menunggu_kuota", d)) }, { !kamera.aktif })
                    baris = Logika.pecahBaris(Format.normalkan(h.teks))
                    pakaiAi = true
                } catch (e: Throwable) {
                    sesi.catat("AI gagal: " + (e.message ?: e.toString()))
                }
            }
            if (baris.isEmpty()) {
                aturStatus(t("kamera.membaca_hp"))
                baris = Kamera.barisDari(Kamera.bacaTulisan(bmp))
                pakaiAi = false
            }
            bmp.recycle()
            if (!kamera.aktif) return@Thread
            if (baris.isEmpty()) {
                sesi.sedangProses = false
                sesi.catat("foto tidak terbaca" + (Kamera.galatTulisan?.let { ": $it" } ?: ""))
                bilang(t("kamera.tidak_terbaca"))
                return@Thread
            }
            sesi.tulisanFotoTerakhir = tulisanBingkai
            var pesanAwal = ""
            if (mode == MODE_SIMPAN) {
                val id = sesi.bukuId ?: BukuKamera.baru(this, t("kamera.nama_otomatis", SimpleDateFormat("d MMM yyyy HH.mm", Locale.getDefault()).format(Date()))).id.also { sesi.bukuId = it }
                val no = BukuKamera.tambah(this, id, baris, sesi.gantiTerakhir)
                sesi.gantiTerakhir = false
                pesanAwal = t("kamera.halaman_tersimpan", no)
                aturStatus(pesanAwal + " " + t("kamera.status_lanjut"))
            } else {
                aturStatus(t("kamera.selesai_dibaca") + (if (pakaiAi) " (AI)" else ""))
            }
            ucap(if (pesanAwal != "") listOf(pesanAwal) + baris else baris)
            // Foto berikutnya diambil sendiri setelah halaman berganti (tulisan di kamera berbeda).
            sesi.sedangProses = false
            sesi.pasBerturut = 0
        }.start()
    }

    fun potretSekarang() {
        if (sesi.sedangProses) return
        sesi.sedangProses = true
        sesi.catat("memotret")
        getar(150)
        bunyi(ToneGenerator.TONE_PROP_BEEP2, 250)
        bilang(t("kamera.memotret"))
        kamera.potret { b ->
            if (b == null) {
                sesi.sedangProses = false
                sesi.catat("potret gagal")
                bilang(t("kamera.gagal_potret"))
            } else {
                sesi.catat("foto diterima ${b.width}x${b.height}")
                bacaFoto(b, sesi.calon)
            }
        }
    }

    // ---------- Kenali Uang ----------
    fun sebutUang(nilai: Long, kode: String) {
        val kataNilai = if (kode == "IDR") {
            if (Teks.kode == "id") Kamera2.terbilang(nilai) + " rupiah" else NumberFormat.getIntegerInstance().format(nilai) + " rupiah"
        } else NumberFormat.getIntegerInstance().format(nilai) + " " + kode
        var kalimat = kataNilai
        if (sesi.jumlahkan && kode == "IDR") {
            sesi.total += nilai
            val kataTotal = if (Teks.kode == "id") Kamera2.terbilang(sesi.total) + " rupiah" else NumberFormat.getIntegerInstance().format(sesi.total) + " rupiah"
            kalimat += ". " + t("uang.total", kataTotal)
        }
        getar(120)
        bunyi(ToneGenerator.TONE_PROP_ACK, 120)
        bilang(kalimat)
    }

    fun tanyaAiUang(bmp: Bitmap) {
        if (sesi.tanyaAiBerjalan) {
            bmp.recycle()
            return
        }
        sesi.tanyaAiBerjalan = true
        sesi.waktuTanyaAi = System.currentTimeMillis()
        val jpeg = Kamera.jpeg(bmp, 1024)
        bmp.recycle()
        Thread {
            try {
                val h = Ai.bacaGambar(this, jpeg, {}, { !kamera.aktif }, perintah = Ai.PERINTAH_UANG)
                val u = Kamera2.uangDariAi(h.teks)
                if (u != null && kamera.aktif && !sesi.dijeda) {
                    sesi.uangDisebut = if (u.first == "IDR") u.second.toInt() else -1
                    sesi.waktuUangTerlihat = System.currentTimeMillis()
                    sebutUang(u.second, u.first)
                }
            } catch (e: Throwable) {
            } finally {
                sesi.tanyaAiBerjalan = false
            }
        }.start()
    }

    // ---------- Analisis setiap bingkai kamera ----------
    // Pengenal tulisan belum siap (misalnya modul masih diunduh): diberitahukan, tidak didiamkan.
    fun periksaGalatTulisan() {
        val g = Kamera.galatTulisan ?: return
        val kini = System.currentTimeMillis()
        if (kini - sesi.waktuGalatTulisan < 10000) return
        sesi.waktuGalatTulisan = kini
        sesi.catat("pengenal tulisan gagal: $g")
        bilang(if (g.contains("download", true) || g.contains("module", true)) t("kamera.ocr_diunduh") else t("kamera.ocr_gagal"))
    }

    val analis: (Bitmap) -> Unit = analis@{ bmp ->
        sesi.bingkai++
        if (sesi.bingkai == 1) sesi.catat("bingkai kamera pertama diterima ${bmp.width}x${bmp.height}")
        if (sesi.bingkai % 30 == 0) sesi.catat("bingkai ke-${sesi.bingkai}, ada tulisan di ${sesi.bingkaiTulisan} bingkai")
        if (sesi.dijeda) {
            bmp.recycle()
            return@analis
        }
        when (mode) {
            MODE_LANGSUNG -> {
                val hasil = Kamera.bacaTulisan(bmp)
                bmp.recycle()
                if (hasil == null) periksaGalatTulisan()
                val baris = Kamera.barisDari(hasil).filter { it.count { c -> c.isLetterOrDigit() } >= 2 }
                val gabung = baris.joinToString(" ")
                if (gabung.count { it.isLetter() } < 4) {
                    sesi.calonBerturut = 0
                    return@analis
                }
                if (Kamera2.mirip(gabung, sesi.calon) >= 0.6) sesi.calonBerturut++ else {
                    sesi.calon = gabung
                    sesi.calonBerturut = 1
                }
                if (sesi.calonBerturut >= 2 && Kamera2.mirip(gabung, sesi.terakhirDiucap) < 0.6 && !LayananBaca.bicara) {
                    sesi.terakhirDiucap = gabung
                    bunyi(ToneGenerator.TONE_PROP_ACK, 80)
                    aturStatus(gabung.take(200))
                    ucap(baris)
                }
            }
            MODE_SAJA, MODE_SIMPAN -> {
                if (sesi.sedangProses) {
                    bmp.recycle()
                    return@analis
                }
                val hasil = Kamera.bacaTulisan(bmp)
                if (hasil == null) periksaGalatTulisan()
                val kotak = Kamera.kotakDari(hasil)
                val arah = Kamera2.arah(kotak, bmp.width, bmp.height)
                if (arah != "kosong") {
                    sesi.bingkaiTulisan++
                    // Bunyi "tik" pelan: tulisan terlihat oleh kamera.
                    if (!LayananBaca.bicara) bunyi(ToneGenerator.TONE_PROP_PROMPT, 40)
                }
                val tulisan = hasil?.text ?: ""
                bmp.recycle()
                sesi.calon = tulisan
                // Setelah satu foto, tunggu halaman berganti dulu supaya halaman yang sama tidak difoto lagi.
                val samaDenganTadi = sesi.tulisanFotoTerakhir.isNotEmpty() && Kamera2.mirip(tulisan, sesi.tulisanFotoTerakhir) >= 0.5
                if (samaDenganTadi && !sesi.gantiTerakhir) {
                    sesi.pasBerturut = 0
                    if (arah != "kosong") arahkan("ganti_halaman")
                    return@analis
                }
                if (arah == "pas") {
                    sesi.pasBerturut++
                    if (sesi.pasBerturut == 1) arahkan("pas")
                    if (sesi.pasBerturut >= 2) potretSekarang()
                } else {
                    sesi.pasBerturut = 0
                    arahkan(arah)
                    if (arah != "kosong" && System.currentTimeMillis() - sesi.waktuMulai > 20000 && sesi.arahTerakhir == arah) {
                        sesi.waktuMulai = System.currentTimeMillis()
                        arahkan("saran_manual", true)
                    }
                }
            }
            MODE_UANG -> {
                val hasil = Kamera.bacaTulisan(bmp)
                if (hasil == null) periksaGalatTulisan()
                val n = Kamera2.nominal(hasil?.text ?: "")
                val kini = System.currentTimeMillis()
                if (n != null) {
                    sesi.waktuUangTerlihat = kini
                    sesi.waktuTanpaUang = kini
                    if (n == sesi.uangCalon) sesi.uangBerturut++ else {
                        sesi.uangCalon = n
                        sesi.uangBerturut = 1
                    }
                    if (sesi.uangBerturut >= 2 && n != sesi.uangDisebut) {
                        sesi.uangDisebut = n
                        sebutUang(n.toLong(), "IDR")
                    }
                    bmp.recycle()
                } else {
                    // Uang diangkat dari depan kamera: lembar berikutnya boleh disebut walau nominalnya sama.
                    if (kini - sesi.waktuUangTerlihat > 2500) {
                        sesi.uangDisebut = null
                        sesi.uangCalon = null
                    }
                    val lama = kini - sesi.waktuTanpaUang
                    if (lama > 5000 && Ai.aktif(this) && !sesi.tanyaAiBerjalan && kini - sesi.waktuTanyaAi > 10000) {
                        sesi.waktuTanpaUang = kini
                        tanyaAiUang(bmp)
                    } else bmp.recycle()
                }
            }
            else -> bmp.recycle()
        }
    }

    // ---------- Tombol ----------
    fun baris(vararg b: Button) {
        val l = LinearLayout(this)
        l.orientation = LinearLayout.HORIZONTAL
        for ((i, x) in b.withIndex()) {
            x.textSize = 16f
            val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            if (i < b.size - 1) lp.marginEnd = dp(8)
            l.addView(x, lp)
        }
        tombolBawah.addView(l, jarak(8))
    }
    var tJeda: Button? = null
    tJeda = buatTombol(t("kamera.jeda"), W.TOMBOL, W.TEKS, R.drawable.ic_jeda) {
        sesi.dijeda = !sesi.dijeda
        if (sesi.dijeda && LayananBaca.bicara) LayananBaca.kirim(this, LayananBaca.JEDA)
        tJeda?.let { beriTeks(it, if (sesi.dijeda) t("kamera.lanjut") else t("kamera.jeda")) }
        bilang(if (sesi.dijeda) t("kamera.dijeda") else t("kamera.dilanjutkan"))
    }
    val tUlang = buatTombol(t("kamera.ulangi"), W.TOMBOL, W.TEKS, R.drawable.ic_ulang) {
        if (mode == MODE_UANG) {
            val s = status.text.toString()
            if (s.isNotBlank()) bilang(s)
        } else if (sesi.barisTerakhir.isEmpty()) bilang(t("kamera.belum_ada")) else ucapkanBaris(sesi.barisTerakhir)
    }
    baris(tJeda, tUlang)
    // Lampu menyala sendiri saat kamera siap (bisa dimatikan; pilihan diingat).
    var lampu = prefs.getBoolean("kamera_lampu", true)
    var tLampu: Button? = null
    tLampu = buatTombol(if (lampu) t("kamera.lampu_nyala") else t("kamera.lampu_mati"), W.TOMBOL, W.TEKS, R.drawable.ic_lampu) {
        lampu = !lampu
        prefs.edit().putBoolean("kamera_lampu", lampu).apply()
        kamera.lampu(lampu)
        sesi.catat("lampu: $lampu")
        tLampu?.let { beriTeks(it, if (lampu) t("kamera.lampu_nyala") else t("kamera.lampu_mati")) }
        bilang(if (lampu) t("kamera.lampu_nyala") else t("kamera.lampu_mati"))
    }
    when (mode) {
        MODE_SAJA, MODE_SIMPAN -> {
            val tPotret = buatTombol(t("kamera.potret"), W.EMAS, W.LATAR, R.drawable.ic_kamera) {
                sesi.tulisanFotoTerakhir = ""
                potretSekarang()
            }
            baris(tPotret, tLampu)
            if (mode == MODE_SAJA) {
                val tSimpan = buatTombol(t("kamera.simpan_ini"), W.TOMBOL, W.TEKS, R.drawable.ic_simpan) {
                    if (sesi.barisTerakhir.isEmpty()) bilang(t("kamera.belum_ada"))
                    else {
                        val b = BukuKamera.baru(this, t("kamera.nama_otomatis", SimpleDateFormat("d MMM yyyy HH.mm", Locale.getDefault()).format(Date())))
                        BukuKamera.tambah(this, b.id, sesi.barisTerakhir, false)
                        bilang(t("kamera.disimpan_ke", b.judul))
                    }
                }
                val tBerikut = buatTombol(t("kamera.foto_berikut"), W.TOMBOL, W.TEKS, R.drawable.ic_maju) {
                    sesi.tulisanFotoTerakhir = ""
                    sesi.pasBerturut = 0
                    bilang(t("kamera.arahkan_lagi"))
                }
                baris(tSimpan, tBerikut)
            } else {
                val tUlangFoto = buatTombol(t("kamera.foto_ulang"), W.TOMBOL, W.TEKS, R.drawable.ic_ulang) {
                    if (sesi.bukuId == null || (BukuKamera.info(this, sesi.bukuId!!)?.halaman ?: 0) == 0) bilang(t("kamera.belum_ada"))
                    else {
                        sesi.gantiTerakhir = true
                        sesi.tulisanFotoTerakhir = ""
                        sesi.pasBerturut = 0
                        bilang(t("kamera.foto_ulang_siap"))
                    }
                }
                val tBuka = buatTombol(t("kamera.buka_buku"), W.TOMBOL, W.TEKS, R.drawable.ic_buku) {
                    val id = sesi.bukuId
                    if (id == null || (BukuKamera.info(this, id)?.halaman ?: 0) == 0) bilang(t("kamera.belum_ada"))
                    else {
                        padaTutup?.invoke()
                        padaTutup = null
                        bukaBukuKamera(id)
                    }
                }
                baris(tUlangFoto, tBuka)
            }
        }
        MODE_UANG -> {
            var tJumlah: Button? = null
            tJumlah = buatTombol(t("uang.jumlahkan_mati"), W.TOMBOL, W.TEKS, R.drawable.ic_centang) {
                sesi.jumlahkan = !sesi.jumlahkan
                tJumlah?.let { beriTeks(it, if (sesi.jumlahkan) t("uang.jumlahkan_nyala") else t("uang.jumlahkan_mati")) }
                bilang(if (sesi.jumlahkan) t("uang.jumlahkan_nyala") else t("uang.jumlahkan_mati"))
            }
            baris(tJumlah, tLampu)
            val tTotal = buatTombol(t("uang.sebut_total"), W.TOMBOL, W.TEKS, R.drawable.ic_info) {
                val kata = if (Teks.kode == "id") Kamera2.terbilang(sesi.total) + " rupiah" else NumberFormat.getIntegerInstance().format(sesi.total) + " rupiah"
                bilang(t("uang.total", kata))
            }
            val tNol = buatTombol(t("uang.nol"), W.TOMBOL, W.TEKS, R.drawable.ic_pulihkan) {
                sesi.total = 0
                bilang(t("uang.sudah_nol"))
            }
            baris(tTotal, tNol)
        }
        else -> baris(tLampu)
    }
    tombolBawah.addView(buatTombol(t("kamera.salin_laporan"), W.TOMBOL, W.TEKS, R.drawable.ic_salin) {
        val cm = getSystemService(android.content.ClipboardManager::class.java)
        cm?.setPrimaryClip(android.content.ClipData.newPlainText("Laporan Kamera", sesi.teksLaporan()))
        bilang(t("kamera.laporan_disalin"))
    }, jarak(8))
    tombolBawah.addView(buatTombol(t("kamera.selesai"), W.TOMBOL, W.TEKS, R.drawable.ic_tutup) { kembali() }, jarak(8))
    kamera.padaGalat = { e -> sesi.catat("analisis gagal: " + (e.message ?: e.toString())) }
    bilang(t("kamera.menyiapkan"))

    kamera.jedaAnalisis = if (mode == MODE_LANGSUNG || mode == MODE_UANG) 500L else 650L
    sesi.catat("memulai kamera")
    kamera.mulai(pratinjau, analis, {
        sesi.catat("kamera terpasang, lampu tersedia: ${kamera.punyaLampu()}")
        if (lampu && kamera.punyaLampu()) kamera.lampu(true)
        getar(200)
        bunyi(ToneGenerator.TONE_PROP_ACK, 200)
        bilang(t("kamera.siap_$mode"))
        // Bila setelah beberapa detik belum ada satu pun gambar dari kamera, beri tahu.
        tangan.postDelayed({
            if (sesiKamera === sesi && sesi.bingkai == 0) {
                sesi.catat("tidak ada gambar dari kamera setelah 4 detik")
                bilang(t("kamera.tidak_ada_gambar"))
            }
        }, 4000)
    }, { g ->
        sesi.catat("kamera gagal dibuka: $g")
        bilang(t("kamera.gagal_buka"))
        pesan(t("kamera.judul"), t("kamera.gagal_buka") + "\n\n" + g)
    })
}
