package com.bangjoni.pembacaebook

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

// Benda Saya: benda dan uang yang diajarkan sendiri oleh pengguna, dikenali dari sidik gambarnya, tanpa internet.
object BendaSaya {
    const val JENIS_BENDA = "benda"
    const val JENIS_UANG = "uang"

    class Item(val id: String, var nama: String, val jenis: String, val nilai: Double, val kode: String, val sidik: MutableList<FloatArray>)

    @Volatile
    private var cache: MutableList<Item>? = null

    private fun berkas(c: Context) = File(c.filesDir, "benda_saya.json")

    @Synchronized
    fun daftar(c: Context): MutableList<Item> {
        cache?.let { return it }
        val l = ArrayList<Item>()
        try {
            val f = berkas(c)
            if (f.exists()) l.addAll(dariJson(f.readText()))
        } catch (e: Exception) {
        }
        cache = l
        return l
    }

    @Synchronized
    fun simpan(c: Context) {
        val l = cache ?: return
        val f = berkas(c)
        val sementara = File(f.path + ".baru")
        sementara.writeText(keJson(l))
        sementara.renameTo(f)
    }

    fun keJson(l: List<Item>): String {
        val a = JSONArray()
        for (i in l) {
            val s = JSONArray()
            for (v in i.sidik) {
                val x = JSONArray()
                for (f in v) x.put(Math.round(f * 100000) / 100000.0)
                s.put(x)
            }
            a.put(JSONObject().put("id", i.id).put("nama", i.nama).put("jenis", i.jenis).put("nilai", i.nilai)
                .put("kode", i.kode).put("sidik", s))
        }
        return JSONObject().put("jenis_berkas", "JONI Benda Saya").put("versi", 1).put("benda", a).toString()
    }

    fun dariJson(t: String): List<Item> {
        val j = JSONObject(t)
        val a = j.getJSONArray("benda")
        val l = ArrayList<Item>()
        for (n in 0 until a.length()) {
            val o = a.getJSONObject(n)
            val s = o.getJSONArray("sidik")
            val sidik = ArrayList<FloatArray>()
            for (m in 0 until s.length()) {
                val x = s.getJSONArray(m)
                sidik.add(FloatArray(x.length()) { x.getDouble(it).toFloat() })
            }
            l.add(Item(o.getString("id"), o.getString("nama"), o.optString("jenis", JENIS_BENDA), o.optDouble("nilai", 0.0),
                o.optString("kode", "IDR"), sidik))
        }
        return l
    }

    fun tambah(c: Context, nama: String, jenis: String, nilai: Double, kode: String): Item {
        val i = Item(System.currentTimeMillis().toString(36), nama, jenis, nilai, kode, ArrayList())
        daftar(c).add(i)
        return i
    }

    fun hapus(c: Context, i: Item) {
        daftar(c).remove(i)
        simpan(c)
    }

    // Memulihkan dari berkas cadangan: benda yang sudah ada (id sama) diganti, yang baru ditambah. Hasil: jumlah benda.
    fun pulihkan(c: Context, t: String): Int {
        val baru = dariJson(t)
        val l = daftar(c)
        for (b in baru) {
            l.removeAll { it.id == b.id }
            l.add(b)
        }
        simpan(c)
        return baru.size
    }

    // Mengenali sidik gambar di antara benda yang diajarkan (boleh dibatasi jenisnya).
    fun kenali(c: Context, q: FloatArray, jenis: String? = null): Pair<Item, Cocok.Hasil>? {
        val l = daftar(c).filter { (jenis == null || it.jenis == jenis) && it.sidik.isNotEmpty() }
        if (l.isEmpty()) return null
        val skor = l.map { Cocok.skor(q, it.sidik) }
        // Satu benda saja: bandingkan dengan nol (tidak ada saingan).
        val h = Cocok.putuskan(skor) ?: return null
        return l[h.indeks] to h
    }
}

// Kamus Saya: mengganti atau menyembunyikan sebutan benda bawaan.
object KamusSaya {
    private fun prefs(c: Context) = c.getSharedPreferences("kamus_saya", Context.MODE_PRIVATE)

    // Sebutan yang baru-baru ini diucapkan di Jelaskan Sekitar, untuk dipilih saat mengubah sebutan.
    val terakhir = java.util.LinkedHashSet<String>()

    fun catat(nama: String) {
        synchronized(terakhir) {
            terakhir.remove(nama)
            terakhir.add(nama)
            while (terakhir.size > 30) terakhir.remove(terakhir.first())
        }
    }

    fun semua(c: Context): Map<String, String> = prefs(c).all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()

    fun atur(c: Context, lama: String, baru: String) = prefs(c).edit().putString(lama.lowercase(), baru).apply()

    fun hapus(c: Context, lama: String) = prefs(c).edit().remove(lama.lowercase()).apply()

    // Sebutan akhir: diganti bila ada di Kamus Saya, "" bila disembunyikan.
    fun terapkan(c: Context, nama: String): String = prefs(c).getString(nama.lowercase(), null) ?: nama
}
