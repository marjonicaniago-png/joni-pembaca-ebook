package com.bangjoni.pembacaebook

import android.graphics.Bitmap
import android.media.ToneGenerator
import android.os.Build
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.camera.view.PreviewView
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import java.util.concurrent.TimeUnit

// Jelaskan Sekitar: HP menyebut benda, letak, warna, orang, terang-gelap, dan tulisan, terus-menerus tanpa internet.
// Bila dipilih, AI memberi penjelasan lengkap saat pemandangan berubah (Otomatis) atau lebih sering (Selalu).

const val FOKUS_SEMUA = "semua"
const val FOKUS_BENDA = "benda"
const val FOKUS_WARNA = "warna"
const val FOKUS_TULISAN = "tulisan"
val FOKUS_SEKITAR = listOf(FOKUS_SEMUA, FOKUS_BENDA, FOKUS_WARNA, FOKUS_TULISAN)

// Hanya di emulator uji: gambar pemandangan pengganti isi kamera, dan pemicu Tanya.
var ujiTanyaSekitar: (() -> Unit)? = null

private object PengenalSekitar {
    val label by lazy { ImageLabeling.getClient(ImageLabelerOptions.Builder().setConfidenceThreshold(0.6f).build()) }
    val benda by lazy {
        ObjectDetection.getClient(
            ObjectDetectorOptions.Builder().setDetectorMode(ObjectDetectorOptions.SINGLE_IMAGE_MODE)
                .enableMultipleObjects().enableClassification().build()
        )
    }
    val wajah by lazy {
        FaceDetection.getClient(FaceDetectorOptions.Builder().setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST).build())
    }
}

// Satu hasil pengamatan tanpa internet.
class Amatan(
    val label: List<String>,
    val letak: String,
    val warna: List<String>,
    val orang: Int,
    val terang: String,
    val cahaya: String,
    val tulisan: String,
) {
    // Tanda pengenal: bila sama, tidak perlu disebut ulang.
    fun tanda(fokus: String): String = when (fokus) {
        FOKUS_BENDA -> label.take(3).sorted().joinToString(",") + "|" + letak + "|" + orang
        FOKUS_WARNA -> warna.joinToString(",")
        FOKUS_TULISAN -> tulisan.lowercase().filter { it.isLetterOrDigit() }.take(40)
        else -> label.take(3).sorted().joinToString(",") + "|" + warna.firstOrNull() + "|" + orang + "|" + terang + "|" + tulisan.lowercase().filter { it.isLetterOrDigit() }.take(20)
    }
}

fun MainActivity.layarSekitar() {
    val sesi = SesiKamera(MODE_SEKITAR, null)
    sesi.catat("buka Jelaskan Sekitar, Android ${Build.VERSION.SDK_INT}, ${Build.MANUFACTURER} ${Build.MODEL}")
    sesi.aiCara = if (!Ai.ada(this)) AI_MATI else (prefs.getString("kamera_ai", AI_OTOMATIS) ?: AI_OTOMATIS).takeIf { it in AI_CARA } ?: AI_OTOMATIS
    sesi.catat("Bantuan AI: ${sesi.aiCara}" + (if (Ai.ada(this)) ", penyedia utama ${Ai.nama(Ai.utama(this))}" else ", kunci AI belum dipasang"))
    var fokus = (prefs.getString("sekitar_fokus", FOKUS_SEMUA) ?: FOKUS_SEMUA).takeIf { it in FOKUS_SEKITAR } ?: FOKUS_SEMUA
    // Lampu senter di Jelaskan Sekitar bawaannya mati, supaya warna benda tidak berubah dan baterai awet.
    var lampu = prefs.getBoolean("sekitar_lampu", false)
    val suara = SuaraKamera(this)
    suara.catat = { sesi.catat(it) }

    val luar = kerangka(namaModeKamera(MODE_SEKITAR))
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
    window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    var terakhirDiucap = ""
    var tandaTerakhir = ""
    var tandaCalon = ""
    var calonBerturut = 0
    var waktuUcap = 0L
    var aiBerjalan = false
    var waktuAi = 0L
    var thumbAi: IntArray? = null
    var thumbSebelum: IntArray? = null
    var diamSejak = 0L
    padaTutup = {
        sesi.dijeda = true
        suara.matikan()
        kamera.berhenti()
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (kameraAktif === kamera) kameraAktif = null
        ujiTanyaSekitar = null
        if (LayananBaca.bicara) LayananBaca.kirim(this, LayananBaca.JEDA)
    }

    fun bilang(s: String) {
        sesi.catat("ucap: $s")
        aturStatus(s)
        if (!LayananBaca.bicara) suara.ucap(s)
    }

    // Nama benda dalam bahasa tampilan (Indonesia/Melayu memakai kamus; bahasa lain memakai nama asli).
    fun namaBenda(en: String): String = if (Teks.kode == "id" || Teks.kode == "ms") KamusBenda.id(en) else en

    fun kalimat(a: Amatan): String {
        val bagian = ArrayList<String>()
        if (fokus == FOKUS_SEMUA || fokus == FOKUS_BENDA) {
            if (a.label.isNotEmpty()) bagian.add(a.label.take(3).joinToString(", ") { namaBenda(it) } + (if (a.letak != "") ", " + a.letak else ""))
            if (a.orang == 1) bagian.add(t("sekitar.orang_satu")) else if (a.orang > 1) bagian.add(t("sekitar.orang_banyak", a.orang))
        }
        if ((fokus == FOKUS_SEMUA || fokus == FOKUS_WARNA) && a.warna.isNotEmpty())
            bagian.add(t("sekitar.warna", a.warna.joinToString(" " + t("uang.dan") + " ") { t("warna.$it") }))
        if (fokus == FOKUS_SEMUA || fokus == FOKUS_BENDA) {
            if (a.terang == "gelap") bagian.add(t("sekitar.gelap")) else if (a.terang == "redup") bagian.add(t("sekitar.redup"))
            if (a.cahaya != "") bagian.add(t("sekitar.cahaya", t("sekitar.di_" + a.cahaya)))
        }
        if ((fokus == FOKUS_SEMUA || fokus == FOKUS_TULISAN) && a.tulisan.isNotBlank()) bagian.add(t("sekitar.tulisan", a.tulisan))
        if (bagian.isEmpty()) return if (fokus == FOKUS_TULISAN) t("sekitar.tanpa_tulisan") else ""
        return bagian.joinToString(". ") + "."
    }

    // Pengamatan satu bingkai, tanpa internet.
    fun amati(bmp: Bitmap): Amatan {
        val w = bmp.width
        val h = bmp.height
        val img = InputImage.fromBitmap(bmp, 0)
        val label = try {
            Tasks.await(PengenalSekitar.label.process(img), 5, TimeUnit.SECONDS).sortedByDescending { it.confidence }.map { it.text }
                .filter { it !in KamusBenda.lewati }
                // "Person" dan "Human" sama artinya: cukup sekali.
                .let { l -> if ("Person" in l) l.filter { it != "Human" } else l }
        } catch (e: Throwable) {
            sesi.catat("pengenal benda gagal: " + (e.message ?: e.toString()))
            emptyList()
        }
        var letak = ""
        val benda = try {
            Tasks.await(PengenalSekitar.benda.process(img), 5, TimeUnit.SECONDS)
        } catch (e: Throwable) {
            sesi.catat("pengenal letak gagal: " + (e.message ?: e.toString()))
            emptyList()
        }
        val utama = benda.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }
        if (utama != null) {
            val b = utama.boundingBox
            val (sisi, jauh) = Sekitar2.letak(Kotak(b.left, b.top, b.right, b.bottom), w, h)
            letak = t("sekitar.di_$sisi") + (if (jauh != "") ", " + t("sekitar.$jauh") else "")
        }
        val orang = try {
            Tasks.await(PengenalSekitar.wajah.process(img), 5, TimeUnit.SECONDS).size
        } catch (e: Throwable) {
            sesi.catat("pengenal orang gagal: " + (e.message ?: e.toString()))
            0
        }
        // Warna: titik-titik di tengah gambar (sepertiga tengah).
        val kecil = Bitmap.createScaledBitmap(bmp, 24, 32, true)
        val semua = IntArray(24 * 32)
        kecil.getPixels(semua, 0, 24, 0, 0, 24, 32)
        val tengah = ArrayList<Int>()
        for (y in 11 until 21) for (x in 8 until 16) tengah.add(semua[y * 24 + x])
        kecil.recycle()
        val warna = Sekitar2.warnaTerbanyak(tengah.toIntArray())
        val terangnya = Sekitar2.terang(Sekitar2.kecerahan(semua))
        val cahaya = Sekitar2.cahaya(semua, 24)
        var tulisan = ""
        if (fokus == FOKUS_SEMUA || fokus == FOKUS_TULISAN) {
            val baris = Kamera.barisDari(Kamera.bacaTulisan(bmp)).filter { b -> b.count { it.isLetter() } >= 3 }
            tulisan = baris.take(if (fokus == FOKUS_TULISAN) 6 else 2).joinToString(". ").take(if (fokus == FOKUS_TULISAN) 300 else 80)
        }
        val thumb = Sekitar2.abuAbu(semua)
        val berubahKecil = Sekitar2.beda(thumb, thumbSebelum)
        val kini = System.currentTimeMillis()
        if (berubahKecil > 8) diamSejak = kini
        thumbSebelum = thumb
        return Amatan(label, letak, warna, orang, terangnya, cahaya, tulisan)
    }

    // Penjelasan lengkap dari AI memakai foto sungguhan (lebih tajam dari gambar pratinjau).
    fun mintaAi(pertanyaan: String?, sebab: String) {
        if (aiBerjalan) return
        aiBerjalan = true
        waktuAi = System.currentTimeMillis()
        thumbAi = thumbSebelum
        sesi.catat("AI dipanggil: $sebab")
        if (pertanyaan != null) bilang(t("kamera.menunggu_ai")) else bunyi(ToneGenerator.TONE_PROP_PROMPT, 60)
        runOnUiThread {
            kamera.potret { b ->
                if (b == null) {
                    aiBerjalan = false
                    sesi.catat("potret untuk AI gagal")
                    if (pertanyaan != null) bilang(t("kamera.gagal_potret"))
                    return@potret
                }
                Thread {
                    try {
                        val jpeg = Kamera.jpeg(b, 1280)
                        b.recycle()
                        val h = Ai.bacaGambar(this, jpeg, { d -> aturStatus(t("ai.menunggu_kuota", d)) }, { !kamera.aktif },
                            perintah = Ai.perintahSekitar(pertanyaan, Teks.kode))
                        val jawab = Logika.pecahBaris(Format.normalkan(h.teks)).filter { it.isNotBlank() }
                        sesi.catat("jawaban AI ${jawab.size} baris dari ${Ai.nama(h.penyedia)}")
                        if (kamera.aktif && !sesi.dijeda && jawab.isNotEmpty()) {
                            sesi.barisTerakhir = jawab
                            aturStatus(jawab.joinToString(" ").take(400))
                            runOnUiThread {
                                suara.diam()
                                sesi.sedangMembaca = true
                                sesi.membacaSejak = System.currentTimeMillis()
                                ucapkanBaris(jawab)
                            }
                        } else if (jawab.isEmpty() && pertanyaan != null) bilang(t("kamera.ai_tanpa_jawaban"))
                    } catch (e: Throwable) {
                        sesi.catat("AI gagal: " + (e.message ?: e.toString()))
                        if (pertanyaan != null) bilang(t("kamera.ai_gagal"))
                    } finally {
                        aiBerjalan = false
                        waktuAi = System.currentTimeMillis()
                    }
                }.start()
            }
        }
    }
    ujiTanyaSekitar = { mintaAi(t("sekitar.tanya_warna_perintah"), "uji tanya") }

    val analis: (Bitmap) -> Unit = analis@{ bmp ->
        sesi.bingkai++
        if (sesi.bingkai == 1) sesi.catat("bingkai kamera pertama diterima ${bmp.width}x${bmp.height}")
        if (sesi.dijeda) {
            bmp.recycle()
            return@analis
        }
        val a = try {
            amati(bmp)
        } catch (e: Throwable) {
            sesi.catat("pengamatan gagal: " + (e.message ?: e.toString()))
            bmp.recycle()
            return@analis
        }
        bmp.recycle()
        if (sesi.bingkai % 20 == 0) sesi.catat("bingkai ke-${sesi.bingkai}: benda=${a.label.take(3)} warna=${a.warna} orang=${a.orang} ${a.terang}")
        val kini = System.currentTimeMillis()
        // Selama AI menjelaskan atau bacaan berjalan, HP tidak ikut bicara (bergiliran).
        if (LayananBaca.bicara || aiBerjalan) return@analis
        if (sesi.sedangMembaca) {
            if (kini - sesi.membacaSejak < 2500) return@analis
            sesi.sedangMembaca = false
            // Pemandangan yang baru dijelaskan (AI atau Ulangi) tidak disebut ulang oleh HP; HP bicara lagi bila berubah.
            tandaTerakhir = a.tanda(fokus)
            tandaCalon = tandaTerakhir
        }
        // AI Otomatis/Selalu: bila pemandangan berubah dibanding penjelasan AI terakhir dan HP sudah diam.
        if (sesi.aiCara != AI_MATI && Ai.ada(this)) {
            val sela = if (sesi.aiCara == AI_SELALU) 5000L else 8000L
            val ambang = if (sesi.aiCara == AI_SELALU) 10.0 else 18.0
            val berubah = Sekitar2.beda(thumbSebelum, thumbAi)
            if (kini - waktuAi > sela && berubah > ambang && kini - diamSejak > 1500) {
                mintaAi(null, "pemandangan berubah (${berubah.toInt()})")
                return@analis
            }
        }
        // Tanpa internet: sebut bila berbeda dan sudah sama dua kali berturut-turut (supaya tidak kacau saat HP bergerak).
        val tanda = a.tanda(fokus)
        if (tanda == tandaCalon) calonBerturut++ else {
            tandaCalon = tanda
            calonBerturut = 1
        }
        if (calonBerturut >= 2 && tanda != tandaTerakhir && kini - waktuUcap > 2500) {
            val k = kalimat(a)
            val sama = k.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).toSet() == terakhirDiucap.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).toSet()
            if (k.isNotBlank() && !sama) {
                tandaTerakhir = tanda
                terakhirDiucap = k
                waktuUcap = kini
                sesi.barisTerakhir = listOf(k)
                sesi.catat("sebut: $k")
                aturStatus(k)
                suara.ucap(k)
            }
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
    isi.addView(buatTombol(t("sekitar.tanya"), W.EMAS, W.LATAR, R.drawable.ic_ai) {
        if (!Ai.ada(this)) bilang(t("kamera.ai_belum_dipasang"))
        else {
            val pil = listOf(t("sekitar.tanya_jelaskan"), t("sekitar.tanya_warna"), t("sekitar.tanya_tulisan"), t("kamera.tanya_sendiri"))
            pilih(t("sekitar.tanya"), pil) { i ->
                if (LayananBaca.bicara) LayananBaca.kirim(this, LayananBaca.JEDA)
                when (i) {
                    0 -> mintaAi(t("sekitar.tanya_jelaskan_perintah"), "tombol tanya")
                    1 -> mintaAi(t("sekitar.tanya_warna_perintah"), "tombol tanya")
                    2 -> mintaAi(t("sekitar.tanya_tulisan_perintah"), "tombol tanya")
                    else -> masukan(t("kamera.tanya_sendiri"), t("sekitar.tanya_sendiri_isi"), "") { q -> if (q.isNotBlank()) mintaAi(q, "pertanyaan sendiri") }
                }
            }
        }
    }, jarak(8))
    var tJeda: Button? = null
    tJeda = buatTombol(t("kamera.jeda"), W.TOMBOL, W.TEKS, R.drawable.ic_jeda) {
        sesi.dijeda = !sesi.dijeda
        if (sesi.dijeda && LayananBaca.bicara) LayananBaca.kirim(this, LayananBaca.JEDA)
        if (sesi.dijeda) suara.diam() else tandaTerakhir = ""
        tJeda?.let { beriTeks(it, if (sesi.dijeda) t("kamera.lanjut") else t("kamera.jeda")) }
        bilang(if (sesi.dijeda) t("kamera.dijeda") else t("kamera.dilanjutkan"))
    }
    val tUlang = buatTombol(t("kamera.ulangi"), W.TOMBOL, W.TEKS, R.drawable.ic_ulang) {
        if (sesi.barisTerakhir.isEmpty()) bilang(t("kamera.belum_ada")) else {
            suara.diam()
            sesi.sedangMembaca = true
            sesi.membacaSejak = System.currentTimeMillis()
            ucapkanBaris(sesi.barisTerakhir)
        }
    }
    baris(tJeda, tUlang)
    var tLampu: Button? = null
    tLampu = buatTombol(if (lampu) t("kamera.lampu_nyala") else t("kamera.lampu_mati"), W.TOMBOL, W.TEKS, R.drawable.ic_lampu) {
        lampu = !lampu
        prefs.edit().putBoolean("sekitar_lampu", lampu).apply()
        if (lampu && !kamera.punyaLampu()) bilang(t("kamera.tanpa_lampu"))
        kamera.lampu(lampu)
        tLampu?.let { beriTeks(it, if (lampu) t("kamera.lampu_nyala") else t("kamera.lampu_mati")) }
        bilang(if (lampu) t("kamera.lampu_nyala") else t("kamera.lampu_mati"))
    }
    var tFokus: Button? = null
    fun labelFokus() = t("sekitar.fokus", t("sekitar.fokus_$fokus"))
    tFokus = buatTombol(labelFokus(), W.TOMBOL, W.TEKS, R.drawable.ic_centang) {
        pilih(t("sekitar.fokus_judul"), FOKUS_SEKITAR.map { t("sekitar.fokus_$it") }) { i ->
            fokus = FOKUS_SEKITAR[i]
            prefs.edit().putString("sekitar_fokus", fokus).apply()
            tandaTerakhir = ""
            terakhirDiucap = ""
            sesi.catat("fokus: $fokus")
            tFokus?.let { beriTeks(it, labelFokus()) }
            bilang(labelFokus())
        }
    }
    baris(tLampu, tFokus)
    var tAi: Button? = null
    fun labelAi() = t("kamera.ai_label", namaAiCara(sesi.aiCara))
    tAi = buatTombol(labelAi(), W.TOMBOL, W.TEKS, R.drawable.ic_ai) {
        if (!Ai.ada(this)) bilang(t("kamera.ai_belum_dipasang"))
        else pilih(t("kamera.tanya_ai"), AI_CARA.map { namaAiCara(it) }) { i ->
            sesi.aiCara = AI_CARA[i]
            prefs.edit().putString("kamera_ai", sesi.aiCara).apply()
            sesi.catat("Bantuan AI diganti: ${sesi.aiCara}")
            tAi?.let { beriTeks(it, labelAi()) }
            bilang(labelAi())
        }
    }
    isi.addView(tAi, jarak(8))
    isi.addView(buatTombol(t("kamera.salin_laporan"), W.TOMBOL, W.TEKS, R.drawable.ic_salin) {
        val cm = getSystemService(android.content.ClipboardManager::class.java)
        cm?.setPrimaryClip(android.content.ClipData.newPlainText("Laporan Kamera", sesi.teksLaporan()))
        bilang(t("kamera.laporan_disalin"))
    }, jarak(8))
    isi.addView(buatTombol(t("kamera.selesai"), W.TOMBOL, W.TEKS, R.drawable.ic_tutup) { kembali() }, jarak(14))
    val pratinjau = PreviewView(this)
    pratinjau.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    isi.addView(pratinjau, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(260)))

    pasang(luar)
    kamera.padaGalat = { e -> sesi.catat("analisis gagal: " + (e.message ?: e.toString())) }
    kamera.jedaAnalisis = 700L
    kamera.padaLanjut = { if (lampu) kamera.lampu(true) }
    suara.ucap(t("kamera.menyiapkan"))
    sesi.catat("memulai kamera")
    pratinjau.post {
        kamera.mulai(pratinjau, analis, {
            sesi.catat("kamera terpasang, lampu tersedia: ${kamera.punyaLampu()}")
            if (lampu) {
                if (kamera.punyaLampu()) kamera.lampu(true) else bilang(t("kamera.tanpa_lampu"))
            }
            getar(200)
            bunyi(ToneGenerator.TONE_PROP_ACK, 200)
            bilang(t("sekitar.siap") + (if (!Ai.ada(this)) " " + t("kamera.ai_belum_dipasang") else ""))
        }, { g ->
            sesi.catat("kamera gagal dibuka: $g")
            bilang(t("kamera.gagal_buka"))
            pesan(t("kamera.judul"), t("kamera.gagal_buka") + "\n\n" + g)
        })
    }
}
