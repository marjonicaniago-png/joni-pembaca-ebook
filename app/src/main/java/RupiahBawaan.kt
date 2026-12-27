package com.bangjoni.pembacaebook

import android.content.Context
import org.json.JSONObject
import java.io.DataInputStream

// Pengenal Rupiah bawaan: sidik gambar dan profil warna dari gambar resmi Bank Indonesia (dibuat saat APK dirakit).
object RupiahBawaan {
    @Volatile private var dimuat = false
    private var sidik: List<Pair<Int, FloatArray>> = emptyList()
    var profil: List<Pair<Int, Map<String, Double>>> = emptyList()
        private set
    @Volatile var keterangan = "belum dimuat"

    // Dipanggil setelah pengenal hasil belajar baru diunduh: dimuat ulang saat dipakai berikutnya.
    fun muatUlang() {
        dimuat = false
    }

    @Synchronized
    fun muat(c: Context) {
        if (dimuat) return
        dimuat = true
        try {
            DataInputStream(c.assets.open("model/rupiah_sidik.bin").buffered()).use { d ->
                val n = d.readInt()
                val dim = d.readInt()
                val l = ArrayList<Pair<Int, FloatArray>>(n)
                val buf = ByteArray(dim)
                repeat(n) {
                    val nominal = d.readInt()
                    d.readFully(buf)
                    l.add(nominal to FloatArray(dim) { i -> buf[i] / 127f })
                }
                sidik = l
            }
            // Tambahan dari bantuan pengguna (uang sungguhan yang lusuh dan kusut), bila sudah ada.
            try {
                DataInputStream(Otak.buka(c, "rupiah_tambahan.bin").buffered()).use { d ->
                    val n = d.readInt()
                    val dim = d.readInt()
                    if (sidik.isNotEmpty() && dim == sidik[0].second.size) {
                        val buf = ByteArray(dim)
                        val l = ArrayList(sidik)
                        repeat(n) {
                            val nominal = d.readInt()
                            d.readFully(buf)
                            l.add(nominal to FloatArray(dim) { i -> buf[i] / 127f })
                        }
                        sidik = l
                    }
                }
            } catch (e: Exception) {
            }
            val j = JSONObject(c.assets.open("model/rupiah.json").bufferedReader().readText())
            val a = j.getJSONArray("profil_warna")
            val p = ArrayList<Pair<Int, Map<String, Double>>>()
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                val w = o.getJSONObject("w")
                p.add(o.getInt("n") to w.keys().asSequence().associateWith { w.getDouble(it) })
            }
            profil = p
            keterangan = "${sidik.size} sidik, ${profil.size} gambar resmi"
        } catch (e: Exception) {
            keterangan = "tidak tersedia: " + (e.message ?: e.toString())
        }
    }

    fun ada(c: Context): Boolean {
        muat(c)
        return sidik.isNotEmpty()
    }

    // Nominal yang paling mirip dari sidik gambar, beserta keyakinannya.
    fun kenali(c: Context, q: FloatArray): Pair<Int, Cocok.Hasil>? {
        muat(c)
        if (sidik.isEmpty() || sidik[0].second.size != q.size) return null
        val per = HashMap<Int, MutableList<FloatArray>>()
        for ((n, v) in sidik) per.getOrPut(n) { ArrayList() }.add(v)
        val nominal = per.keys.toList()
        val skor = nominal.map { Cocok.skor(q, per[it]!!) }
        val h = Cocok.putuskan(skor, ambangPasti = 0.80, ambangMirip = 0.70, selisih = 0.03) ?: return null
        return nominal[h.indeks] to h
    }
}
