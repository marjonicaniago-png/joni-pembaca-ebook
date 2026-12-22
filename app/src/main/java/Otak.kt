package com.bangjoni.pembacaebook

import android.content.Context
import org.json.JSONObject
import java.io.DataInputStream
import android.graphics.Bitmap

// Pengenal hasil belajar dari bantuan pengguna (dilatih GitHub tiap minggu, ikut di dalam APK bila lolos ujian).
// Semua berkas boleh tidak ada: aplikasi tetap memakai pengenal bawaan.
object Otak {
    @Volatile private var dimuat = false
    private var kepala: Awan2.Kepala? = null
    private var warna: List<Awan2.TitikWarna> = emptyList()
    private var kamus: Map<String, String> = emptyMap()
    private var asing: List<Pair<String, FloatArray>> = emptyList()
    @Volatile var keterangan = "belum dimuat"

    @Synchronized
    fun muat(c: Context) {
        if (dimuat) return
        dimuat = true
        val bagian = ArrayList<String>()
        try {
            kepala = Awan2.bacaKepala(c.assets.open("model/otak/benda.bin").use { it.readBytes() })
            kepala?.let { bagian.add("${it.nama.size} benda") }
        } catch (e: Exception) {
        }
        try {
            val a = JSONObject(c.assets.open("model/otak/warna.json").bufferedReader().readText()).getJSONArray("titik")
            warna = (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                Awan2.TitikWarna(o.getString("w"), o.getDouble("l"), o.getDouble("a"), o.getDouble("b"))
            }
            bagian.add("${warna.size} titik warna")
        } catch (e: Exception) {
        }
        try {
            val o = JSONObject(c.assets.open("model/otak/kamus_tulisan.json").bufferedReader().readText()).getJSONObject("kata")
            kamus = o.keys().asSequence().associateWith { o.getString(it) }
            bagian.add("${kamus.size} perbaikan kata")
        } catch (e: Exception) {
        }
        try {
            DataInputStream(c.assets.open("model/otak/uang_asing.bin").buffered()).use { d ->
                val n = d.readInt()
                val dim = d.readInt()
                val buf = ByteArray(dim)
                asing = (0 until n).map {
                    val label = d.readUTF()
                    d.readFully(buf)
                    label to FloatArray(dim) { i -> buf[i] / 127f }
                }
            }
            bagian.add("${asing.size} sidik uang asing")
        } catch (e: Exception) {
        }
        keterangan = if (bagian.isEmpty()) "belum ada" else bagian.joinToString(", ")
    }

    // Nama benda utama dari sidik gambar, bila cukup yakin (peluang 85 persen atau lebih).
    fun benda(c: Context, q: FloatArray, bahasa: String): Pair<String, Float>? {
        muat(c)
        val k = kepala ?: return null
        val (i, p) = Awan2.ramal(k, q) ?: return null
        // "_lain" adalah kelas penampung benda yang belum dipelajari.
        return if (p >= 0.85f && !k.nama[i].startsWith("_")) Awan2.namaKelas(k, i, bahasa) to p else null
    }

    fun adaBenda(c: Context): Boolean {
        muat(c)
        return kepala != null
    }

    fun warna(c: Context, r: Int, g: Int, b: Int): String? {
        muat(c)
        return Awan2.warnaBelajar(warna, r, g, b)
    }

    fun perbaiki(c: Context, teks: String): String {
        muat(c)
        return Awan2.perbaikiKata(teks, kamus)
    }

    fun jumlahKamus(c: Context): Int {
        muat(c)
        return kamus.size
    }

    // Uang negara lain yang dipelajari dari jawaban AI banyak pengguna.
    fun uangAsing(c: Context, q: FloatArray): Pair<String, Cocok.Hasil>? {
        muat(c)
        if (asing.isEmpty() || asing[0].second.size != q.size) return null
        val per = asing.groupBy({ it.first }, { it.second })
        val label = per.keys.toList()
        val h = Cocok.putuskan(label.map { Cocok.skor(q, per[it]!!) }, ambangPasti = 0.85, ambangMirip = 0.78, selisih = 0.05) ?: return null
        return label[h.indeks] to h
    }
}

// Rata-rata warna (merah, hijau, biru) di bagian tengah gambar, untuk contoh warna Bantu Tingkatkan Pengenal.
fun rataTengahGambar(b: Bitmap): IntArray {
    val kecil = Bitmap.createScaledBitmap(b, 30, 40, true)
    var r = 0L
    var g = 0L
    var bl = 0L
    var n = 0
    for (y in 16 until 24) for (x in 12 until 18) {
        val p = kecil.getPixel(x, y)
        r += (p shr 16) and 255
        g += (p shr 8) and 255
        bl += p and 255
        n++
    }
    kecil.recycle()
    return intArrayOf((r / n).toInt(), (g / n).toInt(), (bl / n).toInt())
}
