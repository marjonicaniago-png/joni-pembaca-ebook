package com.bangjoni.pembacaebook

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.ToneGenerator
import android.speech.RecognizerIntent
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.camera.view.PreviewView
import com.bangjoni.pembacaebook.CariBenda.Sasaran

// Cari Benda: pengguna memilih, mengucapkan, atau mengetik nama benda; HP memberi tahu letaknya lewat suara, bunyi, dan getar.
// Tanpa internet untuk 80 benda sehari-hari, Benda Saya, dan benda yang sudah dipelajari. Benda lain dicari dengan bantuan AI.

const val MODE_CARI = "cari"
var padaSuaraCari: ((String?) -> Unit)? = null

private fun MainActivity.indonesiaCari() = Teks.kode == "id" || Teks.kode == "ms"

private fun MainActivity.nama80Cari(en: String): String = KamusSaya.terapkan(this, if (indonesiaCari()) KamusBenda.id80(en) else en)

// Semua benda yang bisa dicari tanpa internet, beserta nama-nama lainnya.
fun MainActivity.calonCari(): List<Pair<Sasaran, List<String>>> {
    val l = ArrayList<Pair<Sasaran, List<String>>>()
    for (i in BendaSaya.daftar(this).filter { it.sidik.isNotEmpty() }) l.add(Sasaran(CariBenda.JENIS_SAYA, i.id, i.nama) to listOf(i.nama))
    val sudah = HashSet<String>()
    for ((en, lokal) in Otak.daftarBenda(this, Teks.kode)) if (sudah.add(Saring.normal(en))) l.add(Sasaran(CariBenda.JENIS_BELAJAR, en, lokal) to listOf(en, lokal))
    for ((en, lokal) in BelajarSendiri.bendaDikenal(this)) if (sudah.add(Saring.normal(en))) l.add(Sasaran(CariBenda.JENIS_BELAJAR, en, lokal) to listOf(en, lokal))
    for (en in KamusBenda.semua80()) {
        if (en == "person") continue
        l.add(Sasaran(CariBenda.JENIS_80, en, nama80Cari(en)) to (listOf(en, KamusBenda.id80(en), nama80Cari(en)) + KamusBenda.sinonim80(en)))
    }
    l.add(Sasaran(CariBenda.JENIS_80, "person", nama80Cari("person")) to listOf("person", "orang", "manusia", nama80Cari("person")))
    // Sekitar 120 benda lain dari pengenal Google; nama yang sudah ada di 80 benda tidak diulang.
    val ada80 = l.flatMap { it.second }.map { Saring.normal(it) }.toHashSet()
    for (en in Pengenal400.DAFTAR) {
        val lokal = KamusSaya.terapkan(this, if (indonesiaCari()) KamusBenda.id(en) else en)
        if (Saring.normal(lokal) in ada80 || Saring.normal(en) in ada80) continue
        l.add(Sasaran(CariBenda.JENIS_400, en, lokal) to listOf(en, KamusBenda.id(en), lokal))
    }
    return l
}

private fun MainActivity.daftarTerakhir(): List<Sasaran> =
    (prefs.getString("cari_terakhir", "") ?: "").lines().mapNotNull { Sasaran.baca(it) }

private fun MainActivity.ingatTerakhir(s: Sasaran) {
    prefs.edit().putString("cari_terakhir", CariBenda.tambahTerakhir(daftarTerakhir(), s).joinToString("\n") { it.simpan() }).apply()
}

fun MainActivity.layarCariMenu(): Unit = tampil(namaModeKamera(MODE_CARI)) {
    teks(t("caribenda.petunjuk"), W.REDUP, 15f)
    kartu(t("caribenda.ucap"), t("caribenda.ucap_isi"), R.drawable.ic_ai) { ucapkanNamaBenda() }
    kartu(t("caribenda.ketik"), t("caribenda.ketik_isi"), R.drawable.ic_cari) {
        masukan(t("caribenda.ketik"), t("caribenda.ketik_isi"), "") { q -> if (q.isNotBlank()) cariDariTeks(q) }
    }
    kartu(t("caribenda.daftar"), t("caribenda.daftar_isi"), R.drawable.ic_lihat) {
        val l = calonCari().filter { it.first.jenis == CariBenda.JENIS_80 || it.first.jenis == CariBenda.JENIS_400 }.map { it.first }
            .distinctBy { Saring.normal(it.nama) }.sortedBy { it.nama.lowercase() }
        pilih(t("caribenda.daftar"), l.map { it.nama }) { i -> mulaiCari(l[i]) }
    }
    kartu(t("benda.judul"), t("caribenda.saya_isi"), R.drawable.ic_centang) {
        val l = calonCari().filter { it.first.jenis == CariBenda.JENIS_SAYA }.map { it.first }
        if (l.isEmpty()) pesan(t("benda.judul"), t("caribenda.saya_kosong")) else pilih(t("benda.judul"), l.map { it.nama }) { i -> mulaiCari(l[i]) }
    }
    kartu(t("caribenda.dipelajari"), t("caribenda.dipelajari_isi"), R.drawable.ic_ulang) {
        val l = calonCari().filter { it.first.jenis == CariBenda.JENIS_BELAJAR }.map { it.first }
        if (l.isEmpty()) pesan(t("caribenda.dipelajari"), t("caribenda.dipelajari_kosong")) else pilih(t("caribenda.dipelajari"), l.map { it.nama }) { i -> mulaiCari(l[i]) }
    }
    val akhir = daftarTerakhir()
    if (akhir.isNotEmpty()) {
        bagian(t("caribenda.terakhir"))
        for (s in akhir) kartu(s.nama, if (s.jenis == CariBenda.JENIS_AI) t("caribenda.dengan_ai") else t("caribenda.tanpa_internet"), R.drawable.ic_cari) { mulaiCari(s) }
    }
}

fun MainActivity.ucapkanNamaBenda() {
    val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Teks.lokal().toLanguageTag())
        .putExtra(RecognizerIntent.EXTRA_PROMPT, t("caribenda.ucap_isi"))
    padaSuaraCari = { h -> if (!h.isNullOrBlank()) cariDariTeks(h) }
    try {
        @Suppress("DEPRECATION")
        startActivityForResult(i, MainActivity.K_SUARA)
    } catch (e: Exception) {
        padaSuaraCari = null
        pesan(t("caribenda.ucap"), t("caribenda.ucap_gagal"))
    }
}

fun MainActivity.cariDariTeks(q: String) {
    val s = CariBenda.cocokkan(q, calonCari())
    Log.i("JONIKAMERA", "cari: '$q' menjadi ${s.jenis} ${s.kunci} '${s.nama}'")
    if (s.jenis == CariBenda.JENIS_AI && !Ai.ada(this)) {
        pesan(namaModeKamera(MODE_CARI), t("caribenda.tanpa_ai", s.nama))
        return
    }
    mulaiCari(s)
}

fun MainActivity.mulaiCari(s: Sasaran) {
    if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
        kameraTertunda = { mulaiCari(s) }
        requestPermissions(arrayOf(Manifest.permission.CAMERA), K_IZIN_KAMERA)
        return
    }
    if (!fiturBoleh("cari")) return
    ingatTerakhir(s)
    pindah { layarCari(s) }
}

fun MainActivity.layarCari(sasaran: Sasaran) {
    val suara = SuaraKamera(this)
    val luar = kerangka(t("caribenda.mencari_judul", sasaran.nama))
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
    fun catat(s: String) = Log.i("JONIKAMERA", "cari: $s")
    fun bilang(s: String) {
        catat("ucap: $s")
        aturStatus(s)
        if (!LayananBaca.bicara) suara.ucap(s)
    }

    val kamera = Kamera(this)
    kameraAktif = kamera
    window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    var aktif = true
    var dijeda = false
    var lampu = prefs.getBoolean("sekitar_lampu", false)
    // Letak terakhir benda (null bila tidak terlihat).
    var cx = 0.5
    var cy = 0.5
    var luasNya = 0.1
    var terakhirTerlihat = 0L
    var arahTerakhir = ""
    var waktuUcap = 0L
    var waktuIngat = System.currentTimeMillis()
    var aiBerjalan = false
    var waktuAi = 0L
    var bingkai = 0
    val pakaiAi = sasaran.jenis == CariBenda.JENIS_AI
    val itemSaya = if (sasaran.jenis == CariBenda.JENIS_SAYA) BendaSaya.daftar(this).firstOrNull { it.id == sasaran.kunci } else null

    fun teksArah(a: CariBenda.Arah): String {
        val b = ArrayList<String>()
        b.add(t("caribenda.${a.datar}"))
        if (a.tegak != "") b.add(t("caribenda.${a.tegak}"))
        if (a.jarak != "") b.add(t("caribenda.${a.jarak}"))
        return b.joinToString(", ")
    }

    padaTutup = {
        aktif = false
        suara.matikan()
        kamera.berhenti()
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (kameraAktif === kamera) kameraAktif = null
        if (LayananBaca.bicara) LayananBaca.kirim(this, LayananBaca.JEDA)
    }

    // Benda terlihat (dari HP sendiri atau AI): sebut bila baru ditemukan atau arahnya berubah.
    fun terlihat(x: Double, y: Double, luas: Double, tambahan: String = "") {
        val kini = System.currentTimeMillis()
        val baru = kini - terakhirTerlihat > 2500
        cx = x
        cy = y
        luasNya = luas
        terakhirTerlihat = kini
        val a = CariBenda.arah(x, y, luas)
        if (baru) {
            catat("ditemukan ${sasaran.kunci.ifBlank { sasaran.nama }} di ${a.kunci()}")
            runOnUiThread { getarPola(longArrayOf(0, 120, 80, 120)) }
            bilang(t("caribenda.ketemu", sasaran.nama) + ", " + teksArah(a) + (if (tambahan.isNotBlank()) ". $tambahan" else ""))
            arahTerakhir = a.kunci()
            waktuUcap = kini
        } else if (a.kunci() != arahTerakhir && kini - waktuUcap > 1800) {
            arahTerakhir = a.kunci()
            waktuUcap = kini
            if (a.tengah) runOnUiThread { getar(80) }
            bilang(teksArah(a) + (if (tambahan.isNotBlank()) ". $tambahan" else ""))
        }
    }

    fun tidakTerlihat() {
        val kini = System.currentTimeMillis()
        if (terakhirTerlihat > 0 && kini - terakhirTerlihat in 2500..3500 && kini - waktuUcap > 1500) {
            waktuUcap = kini
            terakhirTerlihat = 0
            bilang(t("caribenda.hilang", sasaran.nama))
        } else if (terakhirTerlihat == 0L && kini - waktuIngat > 15000 && kini - waktuUcap > 8000) {
            waktuIngat = kini
            waktuUcap = kini
            bilang(t("caribenda.belum", sasaran.nama))
        }
    }

    // Bunyi tit selama benda terlihat: makin di tengah dan makin dekat, makin cepat dan makin tinggi.
    Thread {
        while (aktif) {
            val kini = System.currentTimeMillis()
            if (!dijeda && terakhirTerlihat > 0 && kini - terakhirTerlihat < 1500) {
                Nada.bunyi(CariBenda.dekatTengah(cx, cy), 70)
                Thread.sleep(CariBenda.jedaBunyi(cx, cy, luasNya))
            } else Thread.sleep(250)
        }
    }.start()

    // Sidik gambar per bagian (kiri, tengah, kanan) untuk Benda Saya dan benda hasil belajar; nilai: (letak x, cocok).
    fun cariSidik(bmp: Bitmap): Double? {
        val w = bmp.width
        val h = bmp.height
        val bagian = listOf(0.5 to Triple(0.15, 0.85, 0.7), 0.2 to Triple(0.0, 0.45, 0.8), 0.8 to Triple(0.55, 1.0, 0.8))
        for ((x, k) in bagian) {
            val (a, b, tinggi) = k
            val pw = ((b - a) * w).toInt().coerceAtLeast(8)
            val ph = (tinggi * h).toInt().coerceAtLeast(8)
            val potong = Bitmap.createBitmap(bmp, (a * w).toInt().coerceIn(0, w - pw), ((h - ph) / 2).coerceAtLeast(0), pw, ph)
            val q = Pengenal80.sidik(this, potong, false)
            potong.recycle()
            if (q == null) continue
            val cocok = when (sasaran.jenis) {
                CariBenda.JENIS_SAYA -> itemSaya != null && Cocok.skor(q, itemSaya.sidik) >= 0.82
                else -> Otak.bendaAsli(this, q)?.let { Saring.normal(it) == Saring.normal(sasaran.kunci) } == true ||
                    BelajarSendiri.kenali(this, "benda", q) { Saring.normal(it) == Saring.normal(sasaran.kunci) }?.second?.pasti == true
            }
            if (cocok) return x
        }
        return null
    }

    // AI: memotret dan bertanya apakah benda terlihat, setiap beberapa detik.
    fun tanyaAi() {
        if (aiBerjalan || dijeda) return
        aiBerjalan = true
        waktuAi = System.currentTimeMillis()
        runOnUiThread {
            kamera.potret { b ->
                if (b == null) {
                    aiBerjalan = false
                    return@potret
                }
                Thread {
                    try {
                        val jpeg = Kamera.jpeg(b, 1280)
                        b.recycle()
                        val h = Ai.bacaGambar(this, jpeg, { d -> aturStatus(t("ai.menunggu_kuota", d)) }, { !aktif },
                            perintah = Ai.perintahCari(sasaran.nama, Teks.kode))
                        val j = CariBenda.bacaJawabanAi(h.teks)
                        catat("AI ${if (j.ada) "ada" else "tidak ada"} ${j.arah?.kunci() ?: ""}: ${j.keterangan.take(120)}")
                        if (!aktif || dijeda) return@Thread
                        val a = j.arah
                        if (j.ada && a != null) {
                            val x = when (a.datar) { "kiri" -> 0.2; "kanan" -> 0.8; else -> 0.5 }
                            val y = when (a.tegak) { "atas" -> 0.2; "bawah" -> 0.8; else -> 0.5 }
                            val l = when (a.jarak) { "sangat_dekat" -> 0.5; "dekat" -> 0.25; "jauh" -> 0.02; else -> 0.1 }
                            terlihat(x, y, l, j.keterangan)
                        } else {
                            terakhirTerlihat = 0
                            bilang(t("caribenda.ai_tidak") + (if (j.keterangan.isNotBlank()) " " + j.keterangan else ""))
                        }
                    } catch (e: Throwable) {
                        catat("AI gagal: " + (e.message ?: e.toString()))
                        bilang(t("kamera.ai_gagal"))
                    } finally {
                        aiBerjalan = false
                        waktuAi = System.currentTimeMillis()
                    }
                }.start()
            }
        }
    }

    val analis: (Bitmap) -> Unit = analis@{ bmp ->
        bingkai++
        if (!aktif || dijeda) {
            bmp.recycle()
            return@analis
        }
        try {
            when (sasaran.jenis) {
                CariBenda.JENIS_AI -> {
                    // Ditanyakan lagi setelah jawaban sebelumnya selesai diucapkan.
                    if (!aiBerjalan && System.currentTimeMillis() - waktuAi > 7000) tanyaAi()
                }
                CariBenda.JENIS_80 -> {
                    val temu = Pengenal80.kenali(this, bmp).filter { it.nama == sasaran.kunci && it.skor >= 0.35f }.maxByOrNull { it.skor }
                    if (bingkai % 15 == 1) catat("bingkai $bingkai: ${if (temu == null) "belum terlihat" else "skor ${"%.2f".format(temu.skor)}"}")
                    if (temu != null) {
                        val w = bmp.width.toDouble()
                        val h = bmp.height.toDouble()
                        val k = temu.k
                        terlihat((k.kiri + k.kanan) / 2.0 / w, (k.atas + k.bawah) / 2.0 / h,
                            ((k.kanan - k.kiri) * (k.bawah - k.atas)).toDouble().coerceAtLeast(0.0) / (w * h))
                    } else tidakTerlihat()
                }
                CariBenda.JENIS_400 -> {
                    // Per kotak 3x3 hanya setiap bingkai kedua (lebih berat); kotak benda setiap bingkai.
                    val temu = Pengenal400.cari(this, bmp, sasaran.kunci, bingkai % 2 == 0)
                    Pengenal400.galat?.let { catat(it); Pengenal400.galat = null }
                    if (bingkai % 15 == 1) catat("bingkai $bingkai: ${if (temu == null) "belum terlihat" else "skor ${"%.2f".format(temu.skor)} (${temu.cara})"}")
                    if (temu != null) terlihat(temu.cx, temu.cy, temu.luas) else tidakTerlihat()
                }
                else -> {
                    val x = cariSidik(bmp)
                    if (bingkai % 15 == 1) catat("bingkai $bingkai: ${if (x == null) "belum terlihat" else "letak $x"}")
                    if (x != null) terlihat(x, 0.5, 0.1) else tidakTerlihat()
                }
            }
        } catch (e: Throwable) {
            catat("pengamatan gagal: " + (e.message ?: e.toString()))
        }
        bmp.recycle()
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
    val tUlang = buatTombol(t("caribenda.ulangi_arah"), W.EMAS, W.LATAR, R.drawable.ic_ulang) {
        if (System.currentTimeMillis() - terakhirTerlihat < 3000) bilang(t("caribenda.ketemu", sasaran.nama) + ", " + teksArah(CariBenda.arah(cx, cy, luasNya)))
        else bilang(t("caribenda.belum", sasaran.nama))
    }
    isi.addView(tUlang, jarak(8))
    var tJeda: Button? = null
    tJeda = buatTombol(t("kamera.jeda"), W.TOMBOL, W.TEKS, R.drawable.ic_jeda) {
        dijeda = !dijeda
        if (dijeda) suara.diam()
        tJeda?.let { beriTeks(it, if (dijeda) t("kamera.lanjut") else t("kamera.jeda")) }
        bilang(if (dijeda) t("kamera.dijeda") else t("kamera.dilanjutkan"))
    }
    var tLampu: Button? = null
    tLampu = buatTombol(if (lampu) t("kamera.lampu_nyala") else t("kamera.lampu_mati"), W.TOMBOL, W.TEKS, R.drawable.ic_lampu) {
        lampu = !lampu
        prefs.edit().putBoolean("sekitar_lampu", lampu).apply()
        if (lampu && !kamera.punyaLampu()) bilang(t("kamera.tanpa_lampu"))
        kamera.lampu(lampu)
        tLampu?.let { beriTeks(it, if (lampu) t("kamera.lampu_nyala") else t("kamera.lampu_mati")) }
        bilang(if (lampu) t("kamera.lampu_nyala") else t("kamera.lampu_mati"))
    }
    baris(tJeda, tLampu)
    isi.addView(buatTombol(t("caribenda.berhenti"), W.TOMBOL, W.TEKS, R.drawable.ic_tutup) { kembali() }, jarak(14))
    val pratinjau = PreviewView(this)
    pratinjau.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    isi.addView(pratinjau, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(260)))

    pasang(luar)
    kamera.padaGalat = { e -> catat("analisis gagal: " + (e.message ?: e.toString())) }
    kamera.jedaAnalisis = if (pakaiAi) 1000L else if (sasaran.jenis == CariBenda.JENIS_400) 600L else 400L
    kamera.padaLanjut = { if (lampu) kamera.lampu(true) }
    suara.ucap(t("kamera.menyiapkan"))
    catat("mulai mencari ${sasaran.jenis} ${sasaran.kunci} '${sasaran.nama}'")
    pratinjau.post {
        kamera.mulai(pratinjau, analis, {
            if (lampu && kamera.punyaLampu()) kamera.lampu(true)
            getar(200)
            bunyi(ToneGenerator.TONE_PROP_ACK, 200)
            bilang(if (pakaiAi) t("caribenda.mulai_ai", sasaran.nama) else t("caribenda.mulai", sasaran.nama))
        }, { g ->
            catat("kamera gagal dibuka: $g")
            bilang(t("kamera.gagal_buka"))
            pesan(t("kamera.judul"), t("kamera.gagal_buka") + "\n\n" + g)
        })
    }
}
