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
const val MODE_SEKITAR = "sekitar"
val MODE_KAMERA = listOf(MODE_LANGSUNG, MODE_SAJA, MODE_SIMPAN, MODE_UANG, MODE_SEKITAR)

const val AI_MATI = "mati"
const val AI_OTOMATIS = "otomatis"
const val AI_SELALU = "selalu"
val AI_CARA = listOf(AI_OTOMATIS, AI_SELALU, AI_MATI)

// Hanya di emulator uji: memicu Tanya AI tanpa menekan tombol.
var ujiTanyaKamera: (() -> Unit)? = null
private var sudahBilangTanpaAi = false

// Keadaan satu kali membuka kamera.
class SesiKamera(val mode: String, var bukuId: String?) {
    @Volatile var dijeda = false
    @Volatile var sedangProses = false
    @Volatile var terakhirDiucap = ""
    var barisTerakhir: List<String> = emptyList()
    @Volatile var tulisanFotoTerakhir = ""
    @Volatile var gantiTerakhir = false
    // Berapa kali foto otomatis diulang karena kurang bagus (paling banyak 2 kali).
    @Volatile var ulangOtomatis = 0
    // Judul halaman sebelumnya (untuk membuang judul yang berulang di atas setiap halaman).
    var kepalaSebelum: String? = null
    var waktuBelumYakin = 0L
    @Volatile var terangBingkai = -1.0
    var milikCalon: String? = null
    var milikBerturut = 0

    // Bantuan AI kamera: "mati" (dibaca HP), "otomatis" (AI hanya bila perlu), "selalu".
    @Volatile var aiCara = AI_MATI
    @Volatile var jelaskanGambar = false
    // Baca Bergiliran: selama halaman dibacakan, kamera tidak memberi arahan; sesudahnya diminta balik halaman.
    @Volatile var giliranBaca = false
    @Volatile var sedangMembaca = false
    @Volatile var membacaSejak = 0L
    var diamBerturut = 0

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
    // Jawaban uang terakhir yang diucapkan (untuk tombol Jawaban Salah).
    var uangTerakhirLabel: String? = null
    var uangTerakhirSidik: FloatArray? = null
    var uangTerakhirDijumlah = false
    var waktuUangTerlihat = 0L
    var waktuTanpaUang = System.currentTimeMillis()
    @Volatile var tanyaAiBerjalan = false
    var waktuTanyaAi = 0L
    // Supaya uang yang sama tidak terus ditanyakan ke AI dan diulang-ulang.
    var teksUangAi = ""
    var uangAiTerakhir = ""
    var waktuUangAiTerakhir = 0L
    var jumlahkan = false
    // Total per mata uang, urut sesuai yang pertama dikenali.
    val total = LinkedHashMap<String, Double>()
    @Volatile var kurs = true

    // Laporan langkah demi langkah, bisa disalin pengguna untuk dikirim ke pembuat aplikasi.
    private val laporan = ArrayList<String>()
    private val awal = System.currentTimeMillis()
    var bingkai = 0
    var bingkaiTulisan = 0
    var waktuGalatTulisan = 0L
    fun catat(s: String) = synchronized(laporan) {
        if (laporan.size > 300) laporan.removeAt(0)
        laporan.add("%.1f s: %s".format((System.currentTimeMillis() - awal) / 1000.0, s))
        android.util.Log.i("JONIKAMERA", s)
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
var kameraTertunda: (() -> Unit)? = null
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
    kartu(namaModeKamera(MODE_SEKITAR), t("sekitar.ket"), R.drawable.ic_lihat) { mulaiKamera(MODE_SEKITAR, null) }
    kartu(namaModeKamera(MODE_CARI), t("kamera.ket_cari"), R.drawable.ic_cari) { if (fiturBoleh("cari")) pindah { layarCariMenu() } }
    kartu(t("benda.judul"), t("benda.ket"), R.drawable.ic_centang) { pindah { layarBendaSaya() } }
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

fun MainActivity.namaAiCara(c: String): String = when (c) {
    AI_OTOMATIS -> t("kamera.ai_otomatis")
    AI_SELALU -> t("kamera.ai_selalu", Ai.nama(Ai.utama(this)))
    else -> t("kamera.ai_mati")
}

fun MainActivity.mulaiKamera(mode: String, bukuId: String?, tanyaAi: Boolean = true) {
    if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
        kameraTertunda = { mulaiKamera(mode, bukuId, tanyaAi) }
        requestPermissions(arrayOf(Manifest.permission.CAMERA), K_IZIN_KAMERA)
        return
    }
    if (mode == MODE_UANG && !fiturBoleh("uang")) return
    if (mode == MODE_SEKITAR && !fiturBoleh("sekitar")) return
    prefs.edit().putString("mode_kamera", mode).apply()
    // Sebelum kamera mulai: pilih apakah AI ikut bekerja. Pilihan terakhir diletakkan paling atas.
    if (tanyaAi && Ai.ada(this)) {
        val akhir = prefs.getString("kamera_ai", AI_OTOMATIS) ?: AI_OTOMATIS
        val urut = listOf(akhir) + AI_CARA.filter { it != akhir }
        pilih(t("kamera.tanya_ai"), urut.map { namaAiCara(it) }) { i ->
            prefs.edit().putString("kamera_ai", urut[i]).apply()
            pindah { if (mode == MODE_SEKITAR) layarSekitar() else layarKamera(mode, bukuId) }
        }
        return
    }
    pindah { if (mode == MODE_SEKITAR) layarSekitar() else layarKamera(mode, bukuId) }
}

// Dipanggil MainActivity setelah pengguna menjawab izin kamera.
fun MainActivity.hasilIzinKamera(diberi: Boolean) {
    val f = kameraTertunda
    kameraTertunda = null
    if (diberi) f?.invoke() else pesan(t("kamera.judul"), t("kamera.izin_ditolak"))
}

fun MainActivity.getar(ms: Long) {
    try {
        val v: Vibrator? = if (Build.VERSION.SDK_INT >= 31) getSystemService(VibratorManager::class.java)?.defaultVibrator
        else @Suppress("DEPRECATION") getSystemService(Vibrator::class.java)
        v?.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
    } catch (e: Throwable) {
    }
}

// Getaran dengan pola (jeda, getar, jeda, getar, ...).
fun MainActivity.getarPola(pola: LongArray) {
    try {
        val v: Vibrator? = if (Build.VERSION.SDK_INT >= 31) getSystemService(VibratorManager::class.java)?.defaultVibrator
        else @Suppress("DEPRECATION") getSystemService(Vibrator::class.java)
        v?.vibrate(VibrationEffect.createWaveform(pola, -1))
    } catch (e: Throwable) {
    }
}

// Pola getar setiap arahan: kiri 1 pendek, kanan 2 pendek, atas 1 panjang, bawah 2 panjang, jauh/dekat 3 pendek.
fun polaArah(kode: String): LongArray? = when (kode) {
    "kiri" -> longArrayOf(0, 90)
    "kanan" -> longArrayOf(0, 90, 120, 90)
    "atas" -> longArrayOf(0, 350)
    "bawah" -> longArrayOf(0, 350, 150, 350)
    "jauh", "dekat" -> longArrayOf(0, 70, 90, 70, 90, 70)
    else -> null
}

// Tombol volume untuk memotret di layar kamera buku (diatur di MainActivity.dispatchKeyEvent).
var tombolVolumeKamera: (() -> Unit)? = null

private val nada by lazy {
    try {
        ToneGenerator(AudioManager.STREAM_MUSIC, 80)
    } catch (e: Throwable) {
        null
    }
}

fun bunyi(jenis: Int, ms: Int) {
    try {
        nada?.startTone(jenis, ms)
    } catch (e: Throwable) {
    }
}

fun MainActivity.layarKamera(mode: String, bukuId: String?) {
    val sesi = SesiKamera(mode, bukuId)
    sesiKamera = sesi
    val penilai = PenilaiHalaman()
    sesi.catat("buka layar kamera, cara $mode, Android ${Build.VERSION.SDK_INT}, ${Build.MANUFACTURER} ${Build.MODEL}")
    sesi.aiCara = if (!Ai.ada(this)) AI_MATI else (prefs.getString("kamera_ai", AI_OTOMATIS) ?: AI_OTOMATIS).takeIf { it in AI_CARA } ?: AI_OTOMATIS
    sesi.jelaskanGambar = prefs.getBoolean("kamera_gambar", false)
    sesi.kurs = prefs.getBoolean("uang_kurs", true)
    sesi.catat("Bantuan AI kamera: ${sesi.aiCara}" + (if (Ai.ada(this)) ", penyedia utama ${Ai.nama(Ai.utama(this))}" else ", kunci AI belum dipasang") +
        (if (sesi.jelaskanGambar) ", jelaskan gambar" else ""))
    val suara = SuaraKamera(this)
    suara.catat = { sesi.catat(it) }
    val modeFoto = mode == MODE_SAJA || mode == MODE_SIMPAN
    var tanyaDulu = prefs.getBoolean("kamera_tanya", false)
    var tanpaBaca = prefs.getBoolean("kamera_tanpa_baca", false)
    var lampu = prefs.getBoolean("kamera_lampu", true)

    // ---------- Susunan layar: status, tombol, laporan, selesai, lalu gambar kamera paling bawah ----------
    val judul = if (mode == MODE_SIMPAN && bukuId != null) BukuKamera.info(this, bukuId)?.judul ?: namaModeKamera(mode) else namaModeKamera(mode)
    val luar = kerangka(judul)
    val gulir = android.widget.ScrollView(this)
    gulir.isFillViewport = true
    val isi = LinearLayout(this)
    isi.orientation = LinearLayout.VERTICAL
    isi.setPadding(dp(16), dp(6), dp(16), dp(28))
    gulir.addView(isi)
    luar.addView(gulir, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

    val status = TextView(this)
    status.textSize = 17f
    status.setTextColor(W.TEKS)
    status.text = t("kamera.menyiapkan")
    isi.addView(status, jarak(10))
    fun aturStatus(s: String) = runOnUiThread { status.text = s }

    val kamera = Kamera(this)
    kameraAktif = kamera
    // Layar HP dijaga tetap menyala selama kamera dipakai.
    window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    val antrean = ArrayList<List<String>>()
    padaTutup = {
        sesi.dijeda = true
        suara.matikan()
        kamera.berhenti()
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        synchronized(antrean) { antrean.clear() }
        if (kameraAktif === kamera) kameraAktif = null
        if (sesiKamera === sesi) sesiKamera = null
        ujiTanyaKamera = null
        tombolVolumeKamera = null
        if (LayananBaca.bicara) LayananBaca.kirim(this, LayananBaca.JEDA)
    }

    fun bilang(s: String) {
        sesi.catat("ucap: $s")
        aturStatus(s)
        if (!LayananBaca.bicara) suara.ucap(s)
    }

    // Arahan singkat, tidak diulang terlalu sering, dan diam saat tulisan sedang dibacakan.
    fun arahkan(kode: String, paksa: Boolean = false) {
        val kini = System.currentTimeMillis()
        val beda = kode != sesi.arahTerakhir
        if (!paksa && !beda && kini - sesi.waktuArah < 6000) return
        if (!paksa && beda && kini - sesi.waktuArah < 1200) return
        sesi.arahTerakhir = kode
        sesi.waktuArah = kini
        sesi.catat("arahan: $kode")
        aturStatus(t("kamera.arah_$kode"))
        if (!LayananBaca.bicara) suara.ucap(t("kamera.arah_$kode"))
        if (prefs.getBoolean("pandu_getar", true)) polaArah(kode)?.let { getarPola(it) }
    }

    // Membacakan sesuatu. Di cara foto, kamera berhenti memberi arahan sampai bacaan selesai (Baca Bergiliran).
    fun mulaiMembaca(baris: List<String>) {
        suara.diam()
        sesi.sedangMembaca = true
        sesi.membacaSejak = System.currentTimeMillis()
        sesi.diamBerturut = 0
        if (modeFoto) sesi.giliranBaca = true
        ucapkanBaris(baris)
    }
    fun bacakan(baris: List<String>, simpanTerakhir: Boolean = true) {
        if (modeFoto) sesi.giliranBaca = true
        synchronized(antrean) { antrean.add(baris) }
        if (simpanTerakhir) sesi.barisTerakhir = baris
    }
    // Bacaan selesai: giliran arahan kamera. Bunyi, getar, lalu "Silakan balik halaman".
    fun selesaiMembaca() {
        sesi.sedangMembaca = false
        if (!modeFoto || !sesi.giliranBaca) return
        sesi.giliranBaca = false
        sesi.catat("bacaan selesai, giliran arahan kamera")
        bunyi(ToneGenerator.TONE_PROP_ACK, 150)
        getar(150)
        sesi.arahTerakhir = "ganti_halaman"
        sesi.waktuArah = System.currentTimeMillis() + 4000
        sesi.catat("arahan: balik")
        aturStatus(t("kamera.arah_balik"))
        suara.ucap(t("kamera.arah_balik"))
    }
    fun putarAntrean() {
        if (sesiKamera !== sesi) return
        if (!LayananBaca.bicara) {
            val berikut = synchronized(antrean) { if (antrean.isEmpty()) null else antrean.removeAt(0) }
            if (berikut != null) {
                sesi.catat("membacakan ${berikut.size} baris")
                mulaiMembaca(berikut)
            } else if (sesi.sedangMembaca && !sesi.dijeda && System.currentTimeMillis() - sesi.membacaSejak > 2500) {
                // Dua kali berturut-turut tidak bersuara (sekitar 1,4 detik) berarti bacaan benar-benar selesai.
                sesi.diamBerturut++
                if (sesi.diamBerturut >= 2) selesaiMembaca()
            }
        } else sesi.diamBerturut = 0
    }
    // Pemeriksa antrean, berjalan selama layar kamera terbuka.
    val periksaAntrean = object : Runnable {
        override fun run() {
            if (sesiKamera !== sesi) return
            putarAntrean()
            tangan.postDelayed(this, 700)
        }
    }

    // ---------- Membaca foto ----------
    fun bacaFoto(bmp: Bitmap, tulisanBingkai: String, manual: Boolean, percobaan: Int) {
        Thread {
            // Pemeriksaan foto di HP dulu: tulisan terpotong atau jauh lebih sedikit dari biasanya, foto diulang.
            val cek = Kamera.bacaTulisan(bmp)
            val cekTeks = cek?.text ?: ""
            if (modeFoto && !manual && cek != null && !penilai.fotoBagus(Kamera.kotakDari(cek), bmp.width, bmp.height, cekTeks) && percobaan < 2) {
                // Sebab foto kurang bagus: terlalu gelap, buram, atau tulisan terpotong.
                val kecil = Bitmap.createScaledBitmap(bmp, 120, 160, true)
                val titik = IntArray(120 * 160)
                kecil.getPixels(titik, 0, 120, 0, 0, 120, 160)
                kecil.recycle()
                val terang = Sekitar2.kecerahan(titik)
                val tajam = Pindai.ketajaman(Sekitar2.abuAbu(titik), 120, 160)
                val sebab = if (terang < 45) "kamera.foto_gelap" else if (tajam < 60) "kamera.foto_buram" else "kamera.foto_terpotong"
                sesi.catat("foto kurang bagus (percobaan ${percobaan + 1}, terang ${terang.toInt()}, tajam ${tajam.toInt()}), diulang")
                bmp.recycle()
                bilang(t(sebab))
                sesi.sedangProses = false
                sesi.ulangOtomatis = percobaan + 1
                return@Thread
            }
            sesi.ulangOtomatis = 0
            var baris: List<String> = emptyList()
            var oleh = ""
            // Siapa yang membaca: HP saja, AI bila hasil HP kurang baik (otomatis), atau selalu AI.
            // Bacakan Saja dipakai juga untuk papan, label, dan tabel; Bacakan dan Simpan khusus halaman buku.
            val tulisanUmum = mode == MODE_SAJA
            val panggilAi = Ai.ada(this) && when (sesi.aiCara) {
                AI_SELALU -> true
                AI_OTOMATIS -> Kamera2.perluAi(cekTeks) || (tulisanUmum && Kamera2.miripTabel(Logika.pecahBaris(cekTeks)))
                else -> false
            }
            if (sesi.aiCara == AI_OTOMATIS) sesi.catat(if (panggilAi) "hasil HP kurang baik, AI dipanggil" else "hasil HP baik, AI tidak dipanggil (hemat)")
            if (panggilAi) {
                aturStatus(t("kamera.membaca_ai"))
                try {
                    val h = Ai.bacaGambar(this, Kamera.jpeg(bmp), { d -> aturStatus(t("ai.menunggu_kuota", d)) }, { !kamera.aktif },
                        perintah = if (tulisanUmum) Ai.perintahTulisan(Teks.kode) else Ai.perintahKamera(sesi.jelaskanGambar, Teks.kode))
                    val b = Logika.pecahBaris(Format.normalkan(h.teks)).map { x ->
                        if (x.startsWith("[GAMBAR]")) t("kamera.awalan_gambar") + " " + x.removePrefix("[GAMBAR]").trim().trimStart(':').trim() else x
                    }.filter { it.isNotBlank() }
                    if (b.isEmpty()) sesi.catat("AI tidak menemukan tulisan")
                    else if (!(if (tulisanUmum) Kamera2.aiMasukAkalTulisan(cekTeks, h.teks) else Kamera2.aiMasukAkal(cekTeks, h.teks))) sesi.catat("hasil AI jauh berbeda dari tulisan yang terbaca HP, memakai hasil HP")
                    else {
                        baris = b
                        oleh = Ai.nama(h.penyedia)
                        // Bantu Tingkatkan Pengenal: kata yang salah dibaca HP dibanding bacaan AI (hanya kata yang berbeda).
                        if (Bantu.aktif(this) && cekTeks.isNotBlank()) {
                            // Kata yang sudah ada di kamus perbaikan tidak dikirim lagi.
                            val semuaPasangan = Awan2.pasanganKata(cekTeks, h.teks)
                            val pasangan = Saring.saringPasangan(semuaPasangan, Otak.kamusKata(this))
                            if (semuaPasangan.size > pasangan.size) Bantu.catatLewat(this, "tulisan", "${semuaPasangan.size - pasangan.size} pasangan", "sudah ada di kamus")
                            if (pasangan.isNotEmpty()) Bantu.kirim(this, "tulisan", "pasangan", "ai", pasangan.joinToString("\n") { it.first + "\t" + it.second })
                        }
                    }
                } catch (e: Throwable) {
                    sesi.catat("AI gagal: " + (e.message ?: e.toString()) + ", memakai hasil HP")
                }
            }
            if (baris.isEmpty()) {
                // Urutan baca: kolom kiri dulu lalu kanan (juga buku terbuka dua halaman), lalu halaman dibersihkan.
                val (urut, duaKolom) = Pindai.susun(Kamera.barisKotak(cek), bmp.width)
                if (duaKolom) sesi.catat("dua kolom atau dua halaman terdeteksi, dibaca kiri lalu kanan")
                val (bersih, kepala) = Pindai.bersihkan(urut, if (modeFoto) sesi.kepalaSebelum else null)
                if (bersih.size < urut.size) sesi.catat("dibersihkan: ${urut.size - bersih.size} baris (nomor halaman atau judul berulang) dibuang")
                if (modeFoto) sesi.kepalaSebelum = kepala
                baris = if (Otak.jumlahKamus(this) > 0) bersih.map { Otak.perbaiki(this, it) } else bersih
                oleh = t("kamera.oleh_hp")
            }
            bmp.recycle()
            if (!kamera.aktif) return@Thread
            if (baris.isEmpty()) {
                sesi.catat("foto tidak terbaca" + (Kamera.galatTulisan?.let { ": $it" } ?: ""))
                sesi.sedangProses = false
                val g = Kamera.galatTulisan ?: ""
                bilang(if (g.contains("download", true) || g.contains("module", true)) t("kamera.ocr_diunduh") else t("kamera.tidak_terbaca"))
                return@Thread
            }
            penilai.catatHalaman(if (tulisanBingkai.isNotBlank()) tulisanBingkai else cekTeks)
            sesi.catat("foto terbaca ${baris.size} baris, dibaca $oleh: " + baris.joinToString(" / ").take(200))
            if (mode == MODE_SIMPAN) {
                val id = sesi.bukuId ?: BukuKamera.baru(this, t("kamera.nama_otomatis", SimpleDateFormat("d MMM yyyy HH.mm", Locale.getDefault()).format(Date()))).id.also { sesi.bukuId = it }
                val no = BukuKamera.tambah(this, id, baris, sesi.gantiTerakhir)
                sesi.gantiTerakhir = false
                val pesanSimpan = t("kamera.halaman_tersimpan_oleh", no, oleh)
                sesi.catat(pesanSimpan)
                aturStatus(pesanSimpan + " " + t("kamera.status_lanjut"))
                if (tanpaBaca) {
                    sesi.barisTerakhir = baris
                    bilang(pesanSimpan + " " + t("kamera.status_lanjut"))
                } else {
                    sesi.barisTerakhir = baris
                    bacakan(listOf(pesanSimpan) + baris, false)
                }
            } else {
                aturStatus(t("kamera.selesai_dibaca"))
                sesi.barisTerakhir = baris
                bacakan(listOf(t("kamera.dibaca_oleh", oleh)) + baris, false)
            }
            sesi.sedangProses = false
        }.start()
    }

    fun potretSekarang(manual: Boolean) {
        if (sesi.sedangProses) return
        sesi.sedangProses = true
        val bingkai = sesi.calon
        sesi.catat("memotret" + (if (manual) " (manual)" else ""))
        getar(150)
        bunyi(ToneGenerator.TONE_PROP_BEEP2, 250)
        // CameraX meminta pemotretan dimulai dari utas utama.
        runOnUiThread {
            kamera.potret { b ->
                if (b == null) {
                    sesi.sedangProses = false
                    sesi.catat("potret gagal")
                    bilang(t("kamera.gagal_potret"))
                } else {
                    sesi.catat("foto diterima ${b.width}x${b.height}")
                    bacaFoto(b, bingkai, manual, sesi.ulangOtomatis)
                }
            }
        }
    }

    // ---------- Kenali Uang ----------
    fun kalimatTotal(): String = if (sesi.total.isEmpty()) Kamera2.kalimatUang(0.0, "IDR", Teks.kode)
        else sesi.total.entries.joinToString(" " + t("uang.dan") + " ") { Kamera2.kalimatUang(Math.round(it.value * 100) / 100.0, it.key, Teks.kode) }
    // Dipanggil dari utas latar (bukan utas utama), karena kurs bisa diambil dari internet.
    fun sebutUang(nilai: Double, kode: String, sidik: FloatArray? = null) {
        sesi.uangTerakhirLabel = kode + " " + Awan2.angkaPolos(nilai)
        sesi.uangTerakhirSidik = sidik
        sesi.uangTerakhirDijumlah = sesi.jumlahkan
        var kalimat = Kamera2.kalimatUang(nilai, kode, Teks.kode)
        if (kode != "IDR" && sesi.kurs) {
            val k = Kurs.keRupiah(this, kode)
            if (k != null) kalimat += ", " + t("uang.sekitar", Kamera2.kalimatUang(Kurs.bulatkan(nilai * k), "IDR", Teks.kode))
            else sesi.catat("kurs $kode tidak bisa diambil: ${Kurs.galat}")
        }
        if (sesi.jumlahkan) {
            sesi.total[kode] = (sesi.total[kode] ?: 0.0) + nilai
            kalimat += ". " + t("uang.total", kalimatTotal())
        }
        getar(120)
        bunyi(ToneGenerator.TONE_PROP_ACK, 120)
        sesi.catat("uang: $kalimat")
        aturStatus(kalimat)
        suara.ucap(kalimat)
    }
    fun tanyaAiUang(bmp: Bitmap, teksHp: String, buktiHp: Set<Int>, sidikHpYakin: Int?) {
        val sidikBantu = Pengenal80.sidik(this, bmp)
        sesi.teksUangAi = teksHp
        sesi.tanyaAiBerjalan = true
        sesi.waktuTanyaAi = System.currentTimeMillis()
        val jpeg = Kamera.jpeg(bmp, 1024)
        bmp.recycle()
        sesi.catat("menanyakan uang ke AI")
        Thread {
            try {
                val h = Ai.bacaGambar(this, jpeg, {}, { !kamera.aktif }, perintah = Ai.PERINTAH_UANG)
                sesi.catat("jawaban AI uang: ${h.teks.take(40)}")
                val u = Kamera2.uangDariAi(h.teks)
                if (u != null && kamera.aktif && !sesi.dijeda) {
                    val kunci = u.first + " " + u.second
                    val kini = System.currentTimeMillis()
                    sesi.uangDisebut = if (u.first == "IDR") u.second.toInt() else -1
                    sesi.waktuUangTerlihat = kini
                    // Uang yang sama dalam 60 detik tidak disebut ulang (tekan Ulangi untuk mendengar lagi).
                    if (kunci == sesi.uangAiTerakhir && kini - sesi.waktuUangAiTerakhir < 60000) sesi.catat("uang sama, tidak diulang")
                    else {
                        sesi.uangAiTerakhir = kunci
                        sesi.waktuUangAiTerakhir = kini
                        // Rupiah dari AI dicocokkan dulu dengan bukti HP sendiri (tulisan, angka, warna, pengenal gambar).
                        val cocok = if (u.first == "IDR") Rupiah.cocokkanAi(u.second.toInt(), buktiHp, sidikHpYakin) else Rupiah.AI_PASTI
                        sesi.catat("jawaban AI ${u.first} ${u.second} dicocokkan dengan bukti HP $buktiHp: $cocok")
                        when (cocok) {
                            Rupiah.AI_PASTI -> {
                                sebutUang(u.second, u.first, sidikBantu)
                                BelajarSendiri.simpan(this, "uang", u.first + " " + Awan2.angkaPolos(u.second), "", sidikBantu)
                                // Bantu Tingkatkan Pengenal: Rupiah hanya bila cocok dengan bukti HP; uang negara lain disaring saat pelatihan.
                                // Tidak dikirim bila pengenal gambar HP sudah yakin pada nominal yang sama (tidak menambah kepintaran).
                                if (sidikBantu != null) {
                                    val labelAi = u.first + " " + Awan2.angkaPolos(u.second)
                                    val hpYakin = if (u.first == "IDR") sidikHpYakin?.let { "IDR $it" }
                                        else Otak.uangAsing(this, sidikBantu)?.takeIf { it.second.pasti }?.first
                                    Bantu.kirimBila(this, Saring.perluUang(labelAi, hpYakin), "uang", labelAi, "ai", Awan2.kodeSidik(sidikBantu), sidikBantu,
                                        "pengenal HP sudah yakin")
                                }
                            }
                            Rupiah.AI_KEMUNGKINAN -> {
                                sesi.uangDisebut = null
                                val k = t("uang.kemungkinan", Kamera2.kalimatUang(u.second, u.first, Teks.kode))
                                sesi.catat("uang kemungkinan: $k")
                                sesi.uangTerakhirLabel = u.first + " " + Awan2.angkaPolos(u.second)
                                sesi.uangTerakhirSidik = sidikBantu
                                sesi.uangTerakhirDijumlah = false
                                aturStatus(k)
                                suara.ucap(k)
                            }
                            else -> {
                                sesi.uangDisebut = null
                                sesi.uangAiTerakhir = ""
                                sesi.waktuBelumYakin = kini
                                bilang(t("uang.belum_yakin"))
                            }
                        }
                    }
                }
            } catch (e: Throwable) {
                sesi.catat("AI uang gagal: " + (e.message ?: e.toString()))
            } finally {
                sesi.tanyaAiBerjalan = false
            }
        }.start()
    }

    fun periksaGalatTulisan() {
        val g = Kamera.galatTulisan ?: return
        val kini = System.currentTimeMillis()
        if (kini - sesi.waktuGalatTulisan < 10000) return
        sesi.waktuGalatTulisan = kini
        sesi.catat("pengenal tulisan gagal: $g")
        bilang(if (g.contains("download", true) || g.contains("module", true)) t("kamera.ocr_diunduh") else t("kamera.ocr_gagal"))
    }

    // ---------- Analisis setiap bingkai kamera ----------
    val analis: (Bitmap) -> Unit = analis@{ bmp ->
        sesi.bingkai++
        if (sesi.bingkai == 1) sesi.catat("bingkai kamera pertama diterima ${bmp.width}x${bmp.height}")
        if (sesi.bingkai % 30 == 0) sesi.catat("bingkai ke-${sesi.bingkai}, ada tulisan di ${sesi.bingkaiTulisan} bingkai")
        if (sesi.dijeda) {
            bmp.recycle()
            return@analis
        }
        when (mode) {
            MODE_LANGSUNG -> try {
                val hasil = Kamera.bacaTulisan(bmp)
                if (hasil == null) {
                    periksaGalatTulisan()
                    return@analis
                }
                val baris = Kamera.barisDari(hasil).filter { it.count { c -> c.isLetterOrDigit() } >= 2 }
                val gabung = baris.joinToString(" ")
                if (gabung.count { it.isLetter() } < 4) {
                    sesi.calonBerturut = 0
                    return@analis
                }
                sesi.bingkaiTulisan++
                if (Kamera2.mirip(gabung, sesi.calon) >= 0.6) sesi.calonBerturut++ else {
                    sesi.calon = gabung
                    sesi.calonBerturut = 1
                }
                if (sesi.calonBerturut >= 2 && Kamera2.mirip(gabung, sesi.terakhirDiucap) < 0.6 && !LayananBaca.bicara) {
                    sesi.terakhirDiucap = gabung
                    bunyi(ToneGenerator.TONE_PROP_ACK, 80)
                    aturStatus(gabung.take(200))
                    runOnUiThread {
                        sesi.barisTerakhir = baris
                        suara.diam()
                        ucapkanBaris(baris)
                    }
                    // AI membaca ulang dengan susunan yang rapi (papan, label, tabel): selalu, atau otomatis bila
                    // bacaan HP kacau atau tersusun seperti tabel. Paling sering sekali per 6 detik supaya kuota hemat.
                    val kini = System.currentTimeMillis()
                    val perlu = when (sesi.aiCara) {
                        AI_SELALU -> true
                        AI_OTOMATIS -> Kamera2.perluAi(gabung) || Kamera2.miripTabel(baris)
                        else -> false
                    }
                    if (perlu && Ai.ada(this) && !sesi.tanyaAiBerjalan && kini - sesi.waktuTanyaAi > 6000) {
                        sesi.tanyaAiBerjalan = true
                        sesi.waktuTanyaAi = kini
                        val jpeg = Kamera.jpeg(bmp, 1600)
                        sesi.catat("Baca Langsung: AI dipanggil" + if (sesi.aiCara == AI_OTOMATIS) " (bacaan HP kurang rapi atau seperti tabel)" else "")
                        Thread {
                            try {
                                val h = Ai.bacaGambar(this, jpeg, { d -> aturStatus(t("ai.menunggu_kuota", d)) }, { !kamera.aktif },
                                    perintah = Ai.perintahTulisan(Teks.kode))
                                val b = Logika.pecahBaris(Format.normalkan(h.teks)).filter { it.isNotBlank() && it.trim() != "EMPTY" }
                                sesi.catat("Baca Langsung: AI ${Ai.nama(h.penyedia)} ${b.size} baris")
                                if (b.isNotEmpty() && kamera.aktif && Kamera2.aiMasukAkalTulisan(gabung, h.teks) && sesi.terakhirDiucap == gabung) {
                                    aturStatus(b.joinToString(" ").take(300))
                                    runOnUiThread {
                                        sesi.barisTerakhir = b
                                        suara.diam()
                                        ucapkanBaris(listOf(t("kamera.dibaca_oleh", Ai.nama(h.penyedia))) + b)
                                    }
                                } else if (b.isNotEmpty()) sesi.catat("Baca Langsung: jawaban AI tidak dipakai (jauh berbeda atau tulisan sudah berganti)")
                            } catch (e: Throwable) {
                                sesi.catat("Baca Langsung: AI gagal " + (e.message ?: e.toString()))
                            } finally {
                                sesi.tanyaAiBerjalan = false
                            }
                        }.start()
                    }
                }
            } finally {
                bmp.recycle()
            }
            MODE_SAJA, MODE_SIMPAN -> {
                if (sesi.sedangProses || sesi.giliranBaca) {
                    bmp.recycle()
                    return@analis
                }
                run {
                    val kecil = Bitmap.createScaledBitmap(bmp, 24, 32, true)
                    val titik = IntArray(24 * 32)
                    kecil.getPixels(titik, 0, 24, 0, 0, 24, 32)
                    kecil.recycle()
                    sesi.terangBingkai = Sekitar2.kecerahan(titik)
                }
                val hasil = Kamera.bacaTulisan(bmp)
                val w = bmp.width
                val h = bmp.height
                bmp.recycle()
                if (hasil == null) {
                    periksaGalatTulisan()
                    return@analis
                }
                val tulisan = hasil.text
                val kotak = Kamera.kotakDari(hasil)
                if (kotak.isNotEmpty()) {
                    sesi.bingkaiTulisan++
                    // Bunyi pemandu: nada makin tinggi bila halaman makin pas.
                    if (!LayananBaca.bicara) {
                        if (prefs.getBoolean("pandu_bunyi", true)) Nada.bunyi(Pindai.skor(kotak, w, h))
                        else bunyi(ToneGenerator.TONE_PROP_PROMPT, 40)
                    }
                } else if (sesi.terangBingkai in 0.0..40.0) {
                    arahkan("gelap")
                    return@analis
                }
                sesi.calon = tulisan
                val n = penilai.nilai(kotak, w, h, tulisan, System.currentTimeMillis())
                when (n.kode) {
                    "potret" -> if (sesi.ulangOtomatis > 0 || !tanyaDulu) potretSekarang(false) else arahkan("tekan_potret")
                    "pas", "bergerak" -> arahkan("pas")
                    else -> arahkan(n.kode)
                }
            }
            MODE_UANG -> {
                val hasil = Kamera.bacaTulisan(bmp)
                if (hasil == null) periksaGalatTulisan()
                val kini = System.currentTimeMillis()
                // Bukti 1 dan 2: tulisan nominal dan angka.
                val tl = Rupiah.bacaTulisan(hasil?.text ?: "")
                // Bukti 3: warna uang (bagian tengah bingkai) dibanding profil warna gambar resmi.
                var warnaN: Int? = null
                var sidikN: Int? = null
                var sidikYakin = false
                var q: FloatArray? = null
                if (!tl.logam) {
                    val kecil = Bitmap.createScaledBitmap(bmp, 48, 64, true)
                    val semua = IntArray(48 * 64)
                    kecil.getPixels(semua, 0, 48, 0, 0, 48, 64)
                    kecil.recycle()
                    val tengah = ArrayList<Int>()
                    for (y in 10 until 54) for (x in 7 until 41) tengah.add(semua[y * 48 + x])
                    RupiahBawaan.muat(this)
                    warnaN = Rupiah.warna(tengah.toIntArray(), RupiahBawaan.profil)
                    // Bukti 4: sidik gambar uang (pengenal bawaan dari gambar resmi, ditambah uang yang diajarkan di Benda Saya).
                    q = Pengenal80.sidik(this, bmp)
                    if (q != null) {
                        val bawaan = RupiahBawaan.kenali(this, q)
                        val milik = BendaSaya.kenali(this, q, BendaSaya.JENIS_UANG)?.takeIf { it.first.kode == "IDR" }
                        if (milik != null && milik.second.pasti) {
                            sidikN = milik.first.nilai.toInt()
                            sidikYakin = true
                        } else if (bawaan != null) {
                            sidikN = bawaan.first
                            sidikYakin = bawaan.second.pasti
                        }
                        // Uang yang pernah dikenali dengan yakin di HP ini sendiri (belajar sendiri) menjadi bukti sidik juga.
                        if (!sidikYakin) BelajarSendiri.kenali(this, "uang", q) { it.startsWith("IDR ") }?.let { (ing, hh) ->
                            if (hh.pasti) {
                                sidikN = Awan2.uangDariLabel(ing.label)?.second?.toInt()
                                if (sesi.bingkai % 5 == 0) sesi.catat("belajar sendiri: mirip ${ing.label} skor ${"%.2f".format(hh.skor)}")
                            }
                        }
                    }
                }
                val n = Rupiah.putuskan(Rupiah.Bukti(tl.kata, tl.angka, warnaN, sidikN, sidikYakin, tl.logam))
                val adaBukti = tl.kata != null || tl.angka != null || sidikN != null
                if (adaBukti && (sesi.bingkai % 3 == 0 || n != sesi.uangCalon))
                    sesi.catat("bukti uang: kata=${tl.kata} angka=${tl.angka} warna=$warnaN sidik=$sidikN${if (sidikYakin) "(yakin)" else ""} -> ${n ?: "belum yakin"}")
                if (n != null) {
                    sesi.bingkaiTulisan++
                    sesi.waktuUangTerlihat = kini
                    sesi.waktuTanpaUang = kini
                    if (n == sesi.uangCalon) sesi.uangBerturut++ else {
                        sesi.uangCalon = n
                        sesi.uangBerturut = 1
                    }
                    // Harus sama dua kali berturut-turut sebelum disebut.
                    if (sesi.uangBerturut >= 2 && n != sesi.uangDisebut) {
                        sesi.uangDisebut = n
                        sebutUang(n.toDouble(), "IDR", q)
                        // Bantu Tingkatkan Pengenal: tulisan dan angka sama-sama jelas, tetapi sidik gambar belum yakin
                        // (biasanya uang lusuh atau kusut): contoh ini membuat pengenal gambar lebih pintar.
                        if (tl.kata == n && tl.angka == n && !sidikYakin && q != null) {
                            Bantu.kirimBila(this, true, "uang", "IDR $n", "hp", Awan2.kodeSidik(q), q, "")
                            BelajarSendiri.simpan(this, "uang", "IDR $n", "", q)
                        }
                    }
                    bmp.recycle()
                } else {
                    if (kini - sesi.waktuUangTerlihat > 2500) {
                        sesi.uangDisebut = null
                        sesi.uangCalon = null
                    }
                    // Ada tanda uang tetapi bukti tidak cocok: beri tahu "belum yakin" (paling sering tiap 8 detik).
                    if (adaBukti && !tl.logam && kini - sesi.waktuBelumYakin > 8000 && kini - sesi.waktuUangTerlihat > 3000) {
                        sesi.waktuBelumYakin = kini
                        bilang(t("uang.belum_yakin"))
                    }
                    // Uang logam yang diajarkan sendiri di Benda Saya (uang kertas Rupiah sudah ikut aturan bukti di atas).
                    if (BendaSaya.daftar(this).any { it.jenis == BendaSaya.JENIS_UANG && (it.nilai < 1000 || it.kode != "IDR") }) {
                        val q = Pengenal80.sidik(this, bmp)
                        val cocok = q?.let { BendaSaya.kenali(this, it, BendaSaya.JENIS_UANG) }
                        if (cocok != null && cocok.second.pasti && (cocok.first.nilai < 1000 || cocok.first.kode != "IDR")) {
                            val item = cocok.first
                            if (item.id == sesi.milikCalon) sesi.milikBerturut++ else {
                                sesi.milikCalon = item.id
                                sesi.milikBerturut = 1
                            }
                            if (sesi.milikBerturut >= 2 && sesi.uangDisebut != item.nilai.toInt()) {
                                sesi.uangDisebut = item.nilai.toInt()
                                sesi.waktuUangTerlihat = kini
                                sesi.catat("uang dari Benda Saya: ${item.nama} skor ${"%.2f".format(cocok.second.skor)}")
                                sebutUang(item.nilai, item.kode, q)
                            }
                            sesi.waktuTanpaUang = kini
                            bmp.recycle()
                            return@analis
                        }
                    }
                    // Uang negara lain yang sudah dipelajari dari bantuan pengguna (tanpa internet).
                    val qa = q ?: if (!tl.logam) null else Pengenal80.sidik(this, bmp)
                    val asing = qa?.let { Otak.uangAsing(this, it) ?: BelajarSendiri.kenali(this, "uang", it) { l -> !l.startsWith("IDR ") }?.let { (ing, hh) -> ing.label to hh } }
                    if (asing != null && asing.second.pasti) {
                        val u = Awan2.uangDariLabel(asing.first)
                        if (u != null) {
                            val id = "otak:" + asing.first
                            if (id == sesi.milikCalon) sesi.milikBerturut++ else {
                                sesi.milikCalon = id
                                sesi.milikBerturut = 1
                            }
                            val kunciUang = u.first + " " + u.second
                            if (sesi.milikBerturut >= 2 && (sesi.uangAiTerakhir != kunciUang || kini - sesi.waktuUangAiTerakhir > 60000)) {
                                sesi.uangAiTerakhir = kunciUang
                                sesi.waktuUangAiTerakhir = kini
                                sesi.waktuUangTerlihat = kini
                                sesi.catat("uang dari pengenal belajar: ${asing.first} skor ${"%.2f".format(asing.second.skor)}")
                                sebutUang(u.second, u.first, qa)
                            }
                            sesi.waktuTanpaUang = kini
                            bmp.recycle()
                            return@analis
                        }
                    }
                    val tunggu = if (sesi.aiCara == AI_SELALU) 2500L else 5000L
                    val sela = if (sesi.aiCara == AI_SELALU) 8000L else 10000L
                    // AI hanya ditanya bila kamera melihat sesuatu bertulisan (uang asing, logam), bukan dinding kosong.
                    // Uang yang sama (tulisan mirip) baru ditanyakan lagi setelah 30 detik, supaya kuota awet.
                    val teksHp = hasil?.text ?: ""
                    val adaSesuatu = (hasil?.textBlocks?.isNotEmpty() ?: false) && teksHp.count { it.isLetterOrDigit() } >= 2
                    val berubah = Kamera2.mirip(teksHp, sesi.teksUangAi) < 0.5 || kini - sesi.waktuTanyaAi > 30000
                    if (sesi.aiCara != AI_MATI && Ai.ada(this) && adaSesuatu && berubah && kini - sesi.waktuTanpaUang > tunggu && !sesi.tanyaAiBerjalan && kini - sesi.waktuTanyaAi > sela) {
                        sesi.waktuTanpaUang = kini
                        tanyaAiUang(bmp, teksHp, setOfNotNull(tl.kata, tl.angka, warnaN, sidikN), if (sidikYakin) sidikN else null)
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
        isi.addView(l, jarak(8))
    }
    // Tanya AI tentang tulisan halaman terakhir (hanya teks yang dikirim, jadi hemat kuota).
    fun tanyaAiHalaman(perintah: String) {
        val halaman = sesi.barisTerakhir.joinToString("\n")
        if (halaman.isBlank()) {
            bilang(t("kamera.belum_ada"))
            return
        }
        if (LayananBaca.bicara) LayananBaca.kirim(this, LayananBaca.JEDA)
        synchronized(antrean) { antrean.clear() }
        if (modeFoto) sesi.giliranBaca = true
        sesi.catat("tanya AI: ${perintah.take(60)}")
        bilang(t("kamera.menunggu_ai"))
        Thread {
            try {
                val h = Ai.bacaGambar(this, null, { d -> aturStatus(t("ai.menunggu_kuota", d)) }, { !kamera.aktif },
                    perintah = Ai.perintahTanya(halaman, perintah, Teks.kode))
                val jawab = Logika.pecahBaris(Format.normalkan(h.teks)).filter { it.isNotBlank() }
                sesi.catat("jawaban AI ${jawab.size} baris dari ${Ai.nama(h.penyedia)}")
                if (!kamera.aktif) return@Thread
                if (jawab.isEmpty()) {
                    sesi.giliranBaca = false
                    bilang(t("kamera.ai_tanpa_jawaban"))
                } else {
                    aturStatus(jawab.joinToString(" ").take(300))
                    runOnUiThread { mulaiMembaca(listOf(t("kamera.jawaban_ai", Ai.nama(h.penyedia))) + jawab) }
                }
            } catch (e: Throwable) {
                sesi.catat("tanya AI gagal: " + (e.message ?: e.toString()))
                sesi.giliranBaca = false
                bilang(t("kamera.ai_gagal"))
            }
        }.start()
    }
    ujiTanyaKamera = { tanyaAiHalaman(t("kamera.tanya_ringkas_perintah")) }

    if (modeFoto) {
        // Paling atas: Balik Halaman. Menghentikan bacaan dan langsung menyalakan arahan kamera.
        val tBalik = buatTombol(t("kamera.balik_halaman"), W.EMAS, W.LATAR, R.drawable.ic_maju) {
            sesi.catat("tombol Balik Halaman ditekan")
            synchronized(antrean) { antrean.clear() }
            if (LayananBaca.bicara) LayananBaca.kirim(this, LayananBaca.JEDA)
            sesi.sedangMembaca = false
            sesi.giliranBaca = false
            sesi.arahTerakhir = "ganti_halaman"
            sesi.waktuArah = System.currentTimeMillis() + 4000
            bunyi(ToneGenerator.TONE_PROP_ACK, 150)
            aturStatus(t("kamera.arah_balik"))
            tangan.postDelayed({ if (sesiKamera === sesi) suara.ucap(t("kamera.arah_balik")) }, 500)
        }
        isi.addView(tBalik, jarak(8))
        val tPotret = buatTombol(t("kamera.potret"), W.EMAS, W.LATAR, R.drawable.ic_kamera) {
            penilai.lupakanFotoTerakhir()
            potretSekarang(true)
        }
        isi.addView(tPotret, jarak(8))
        // Tombol volume (atas atau bawah) juga memotret, bila dinyalakan.
        tombolVolumeKamera = if (prefs.getBoolean("tombol_volume", true)) {
            {
                sesi.catat("tombol volume ditekan: potret")
                penilai.lupakanFotoTerakhir()
                potretSekarang(true)
            }
        } else null
    }
    var tJeda: Button? = null
    tJeda = buatTombol(t("kamera.jeda"), W.TOMBOL, W.TEKS, R.drawable.ic_jeda) {
        sesi.dijeda = !sesi.dijeda
        if (sesi.dijeda) {
            synchronized(antrean) { antrean.clear() }
            if (LayananBaca.bicara) LayananBaca.kirim(this, LayananBaca.JEDA)
        } else {
            // Dilanjutkan: arahan kamera menyala lagi.
            sesi.sedangMembaca = false
            sesi.giliranBaca = false
        }
        tJeda?.let { beriTeks(it, if (sesi.dijeda) t("kamera.lanjut") else t("kamera.jeda")) }
        bilang(if (sesi.dijeda) t("kamera.dijeda") else t("kamera.dilanjutkan"))
    }
    val tUlang = buatTombol(t("kamera.ulangi"), W.TOMBOL, W.TEKS, R.drawable.ic_ulang) {
        if (mode == MODE_UANG) {
            val s = status.text.toString()
            if (s.isNotBlank()) suara.ucap(s)
        } else if (sesi.barisTerakhir.isEmpty()) bilang(t("kamera.belum_ada")) else {
            if (LayananBaca.bicara) LayananBaca.kirim(this, LayananBaca.JEDA)
            synchronized(antrean) { antrean.clear() }
            tangan.postDelayed({ if (sesiKamera === sesi) mulaiMembaca(sesi.barisTerakhir) }, 300)
        }
    }
    baris(tJeda, tUlang)
    var tLampu: Button? = null
    tLampu = buatTombol(if (lampu) t("kamera.lampu_nyala") else t("kamera.lampu_mati"), W.TOMBOL, W.TEKS, R.drawable.ic_lampu) {
        lampu = !lampu
        prefs.edit().putBoolean("kamera_lampu", lampu).apply()
        if (lampu && !kamera.punyaLampu()) bilang(t("kamera.tanpa_lampu"))
        kamera.lampu(lampu)
        sesi.catat("lampu: $lampu")
        tLampu?.let { beriTeks(it, if (lampu) t("kamera.lampu_nyala") else t("kamera.lampu_mati")) }
        bilang(if (lampu) t("kamera.lampu_nyala") else t("kamera.lampu_mati"))
    }
    when (mode) {
        MODE_SAJA, MODE_SIMPAN -> {
            var tCara: Button? = null
            fun labelCara() = t("kamera.cara") + ": " + (if (tanyaDulu) t("kamera.cara_tanya") else t("kamera.cara_otomatis"))
            tCara = buatTombol(labelCara(), W.TOMBOL, W.TEKS, R.drawable.ic_centang) {
                tanyaDulu = !tanyaDulu
                prefs.edit().putBoolean("kamera_tanya", tanyaDulu).apply()
                tCara?.let { beriTeks(it, labelCara()) }
                bilang(labelCara())
            }
            baris(tLampu, tCara)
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
                    penilai.lupakanFotoTerakhir()
                    bilang(t("kamera.arahkan_lagi"))
                }
                baris(tSimpan, tBerikut)
            } else {
                var tBaca: Button? = null
                fun labelBaca() = if (tanpaBaca) t("kamera.tanpa_baca_nyala") else t("kamera.tanpa_baca_mati")
                tBaca = buatTombol(labelBaca(), W.TOMBOL, W.TEKS, R.drawable.ic_suara) {
                    tanpaBaca = !tanpaBaca
                    prefs.edit().putBoolean("kamera_tanpa_baca", tanpaBaca).apply()
                    tBaca?.let { beriTeks(it, labelBaca()) }
                    bilang(labelBaca())
                }
                isi.addView(tBaca, jarak(8))
                val tUlangFoto = buatTombol(t("kamera.foto_ulang"), W.TOMBOL, W.TEKS, R.drawable.ic_ulang) {
                    if (sesi.bukuId == null || (BukuKamera.info(this, sesi.bukuId!!)?.halaman ?: 0) == 0) bilang(t("kamera.belum_ada"))
                    else {
                        sesi.gantiTerakhir = true
                        penilai.lupakanFotoTerakhir()
                        bilang(t("kamera.foto_ulang_siap"))
                    }
                }
                val tBuka = buatTombol(t("kamera.buka_buku"), W.TOMBOL, W.TEKS, R.drawable.ic_buku) {
                    val id = sesi.bukuId
                    if (id == null || (BukuKamera.info(this, id)?.halaman ?: 0) == 0) bilang(t("kamera.belum_ada"))
                    else bukaBukuKamera(id)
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
            baris(tLampu, tJumlah)
            val tTotal = buatTombol(t("uang.sebut_total"), W.TOMBOL, W.TEKS, R.drawable.ic_info) { bilang(t("uang.total", kalimatTotal())) }
            val tNol = buatTombol(t("uang.nol"), W.TOMBOL, W.TEKS, R.drawable.ic_pulihkan) {
                sesi.total.clear()
                bilang(t("uang.sudah_nol"))
            }
            baris(tTotal, tNol)
            var tKurs: Button? = null
            fun labelKurs() = if (sesi.kurs) t("uang.kurs_nyala") else t("uang.kurs_mati")
            tKurs = buatTombol(labelKurs(), W.TOMBOL, W.TEKS, R.drawable.ic_uang) {
                sesi.kurs = !sesi.kurs
                prefs.edit().putBoolean("uang_kurs", sesi.kurs).apply()
                tKurs?.let { beriTeks(it, labelKurs()) }
                bilang(labelKurs())
            }
            isi.addView(tKurs, jarak(8))
            // Jawaban Salah: contoh terakhir ditandai salah supaya tidak dipakai saat pelatihan, dan dikeluarkan dari jumlah.
            isi.addView(buatTombol(t("uang.salah"), W.TOMBOL, W.TEKS, R.drawable.ic_tutup) {
                val label = sesi.uangTerakhirLabel
                if (label == null) bilang(t("uang.salah_kosong"))
                else {
                    val u = Awan2.uangDariLabel(label)
                    if (u != null && sesi.uangTerakhirDijumlah) {
                        val sisa = (sesi.total[u.first] ?: 0.0) - u.second
                        if (sisa > 0.0001) sesi.total[u.first] = sisa else sesi.total.remove(u.first)
                    }
                    sesi.uangTerakhirSidik?.let { Bantu.kirim(this, "uang", "SALAH $label", "salah", Awan2.kodeSidik(it)) }
                    BelajarSendiri.hapusMirip(this, sesi.uangTerakhirSidik)
                    sesi.catat("pengguna menandai jawaban salah: $label")
                    sesi.uangTerakhirLabel = null
                    sesi.uangDisebut = null
                    sesi.uangAiTerakhir = ""
                    bilang(t("uang.salah_dicatat"))
                }
            }, jarak(8))
        }
        else -> isi.addView(tLampu, jarak(8))
    }
    if (modeFoto) {
        isi.addView(buatTombol(t("pandu.judul"), W.TOMBOL, W.TEKS, R.drawable.ic_centang) {
            fun label(k: String, awal: Boolean) = t("pandu.$k") + ": " + (if (prefs.getBoolean(k.let { mapOf("bunyi" to "pandu_bunyi", "getar" to "pandu_getar", "volume" to "tombol_volume")[it]!! }, awal)) t("umum.nyala") else t("umum.mati"))
            val kunci = listOf("bunyi" to "pandu_bunyi", "getar" to "pandu_getar", "volume" to "tombol_volume")
            pilih(t("pandu.judul"), kunci.map { label(it.first, true) }) { i ->
                val (nama, pref) = kunci[i]
                val baru = !prefs.getBoolean(pref, true)
                prefs.edit().putBoolean(pref, baru).apply()
                if (pref == "tombol_volume") tombolVolumeKamera = if (baru) {
                    {
                        penilai.lupakanFotoTerakhir()
                        potretSekarang(true)
                    }
                } else null
                bilang(label(nama, true))
            }
        }, jarak(8))
    }
    run {
        var tAi: Button? = null
        fun labelAi() = t("kamera.ai_label", namaAiCara(sesi.aiCara))
        tAi = buatTombol(labelAi(), W.TOMBOL, W.TEKS, R.drawable.ic_ai) {
            if (!Ai.ada(this)) bilang(t("kamera.ai_belum_dipasang"))
            else {
                pilih(t("kamera.tanya_ai"), AI_CARA.map { namaAiCara(it) }) { i ->
                    sesi.aiCara = AI_CARA[i]
                    prefs.edit().putString("kamera_ai", sesi.aiCara).apply()
                    sesi.catat("Bantuan AI kamera diganti: ${sesi.aiCara}")
                    tAi?.let { beriTeks(it, labelAi()) }
                    bilang(labelAi())
                }
            }
        }
        if (modeFoto || mode == MODE_LANGSUNG) {
            var tGambar: Button? = null
            fun labelGambar() = if (sesi.jelaskanGambar) t("kamera.gambar_nyala") else t("kamera.gambar_mati")
            tGambar = buatTombol(labelGambar(), W.TOMBOL, W.TEKS, R.drawable.ic_info) {
                sesi.jelaskanGambar = !sesi.jelaskanGambar
                prefs.edit().putBoolean("kamera_gambar", sesi.jelaskanGambar).apply()
                tGambar?.let { beriTeks(it, labelGambar()) }
                bilang(labelGambar() + (if (sesi.jelaskanGambar && sesi.aiCara != AI_SELALU) " " + t("kamera.gambar_ket") else ""))
            }
            if (modeFoto) baris(tAi, tGambar) else isi.addView(tAi, jarak(8))
            isi.addView(buatTombol(if (modeFoto) t("kamera.tanya_halaman") else t("kamera.tanya_tulisan"), W.TOMBOL, W.TEKS, R.drawable.ic_ai) {
                if (!Ai.ada(this)) bilang(t("kamera.ai_belum_dipasang"))
                else if (sesi.barisTerakhir.isEmpty()) bilang(t("kamera.belum_ada"))
                else {
                    val pil = listOf(t("kamera.tanya_ringkas"), t("kamera.tanya_jelaskan"), t("kamera.tanya_sendiri"))
                    pilih(t("kamera.tanya_halaman"), pil) { i ->
                        when (i) {
                            0 -> tanyaAiHalaman(t("kamera.tanya_ringkas_perintah"))
                            1 -> tanyaAiHalaman(t("kamera.tanya_jelaskan_perintah"))
                            else -> masukan(t("kamera.tanya_sendiri"), t("kamera.tanya_sendiri_isi"), "") { q ->
                                if (q.isNotBlank()) tanyaAiHalaman(q)
                            }
                        }
                    }
                }
            }, jarak(8))
        } else isi.addView(tAi, jarak(8))
    }
    isi.addView(buatTombol(t("kamera.salin_laporan"), W.TOMBOL, W.TEKS, R.drawable.ic_salin) {
        val cm = getSystemService(android.content.ClipboardManager::class.java)
        cm?.setPrimaryClip(android.content.ClipData.newPlainText("Laporan Kamera", sesi.teksLaporan()))
        bilang(t("kamera.laporan_disalin"))
    }, jarak(8))
    if (Awan.masuk(this)) isi.addView(buatTombol(t("laporan.kirim_kamera"), W.TOMBOL, W.TEKS, R.drawable.ic_email) {
        kirimLaporanKamera(sesi.teksLaporan())
    }, jarak(8))
    isi.addView(buatTombol(t("kamera.selesai"), W.TOMBOL, W.TEKS, R.drawable.ic_tutup) { kembali() }, jarak(14))

    // Gambar kamera di paling bawah, untuk orang yang membantu melihat. Tidak dibaca pembaca layar.
    val pratinjau = PreviewView(this)
    pratinjau.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    isi.addView(pratinjau, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(260)))

    // Layar dipasang dulu, baru kamera dinyalakan (kamera butuh gambar yang benar-benar tampil).
    pasang(luar)
    kamera.padaGalat = { e -> sesi.catat("analisis gagal: " + (e.message ?: e.toString())) }
    kamera.jedaAnalisis = if (modeFoto) 600L else 500L
    kamera.padaLanjut = {
        sesi.catat("kamera dilanjutkan setelah aplikasi kembali ke depan")
        if (lampu) kamera.lampu(true)
    }
    suara.ucap(t("kamera.menyiapkan"))
    sesi.catat("memulai kamera")
    Kamera.siapkanPengenal(this) { sesi.catat(it) }
    tangan.post(periksaAntrean)
    pratinjau.post {
        kamera.mulai(pratinjau, analis, {
            sesi.catat("kamera terpasang, lampu tersedia: ${kamera.punyaLampu()}")
            if (lampu) {
                if (kamera.punyaLampu()) kamera.lampu(true) else bilang(t("kamera.tanpa_lampu"))
            }
            getar(200)
            bunyi(ToneGenerator.TONE_PROP_ACK, 200)
            bilang(t("kamera.siap_$mode") + (if (mode != MODE_LANGSUNG && !Ai.ada(this) && !sudahBilangTanpaAi) " " + t("kamera.ai_belum_dipasang") else ""))
            if (mode != MODE_LANGSUNG && !Ai.ada(this)) sudahBilangTanpaAi = true
            tangan.postDelayed({
                if (sesiKamera === sesi && sesi.bingkai == 0) {
                    sesi.catat("tidak ada gambar dari kamera setelah 5 detik")
                    bilang(t("kamera.tidak_ada_gambar"))
                }
            }, 5000)
        }, { g ->
            sesi.catat("kamera gagal dibuka: $g")
            bilang(t("kamera.gagal_buka"))
            pesan(t("kamera.judul"), t("kamera.gagal_buka") + "\n\n" + g)
        })
    }
}
