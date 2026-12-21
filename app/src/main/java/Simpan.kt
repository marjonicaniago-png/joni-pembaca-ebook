package com.bangjoni.pembacaebook

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

val Context.prefs: SharedPreferences get() = getSharedPreferences("pembaca", Context.MODE_PRIVATE)

// Satu buku yang pernah dibuka. nama = nama berkas, entri = nama berkas di dalam ZIP (kosong bila bukan ZIP).
class Catatan(val kunci: String, val nama: String, val uri: String, val entri: String, val total: Int, val waktu: Long) {
    val judul: String get() = (if (entri != "") entri else nama).substringAfterLast('/').substringBeforeLast('.').ifEmpty { nama }
}

class Tanda(val nama: String, val baris: Int, val waktu: Long, val cup: String = "")

// isiAsli = hasil baca berkas, isi = yang ditampilkan (sudah dirapikan bila Rapikan Tulisan menyala).
class BukuAktif(val catatan: Catatan, var isiAsli: Isi, var isi: Isi, val jenis: String, var bahasa: String) {
    @Volatile
    var bahasaAda: List<String> = emptyList()
    val kunci get() = catatan.kunci
    val judul get() = catatan.judul
}

object Buku {
    @Volatile
    var aktif: BukuAktif? = null
}

object Simpan {
    private fun p(c: Context, nama: String) = c.getSharedPreferences(nama, Context.MODE_PRIVATE)

    fun kunci(uri: String, entri: String) = if (entri == "") uri else "$uri!$entri"

    private fun keJson(c: Catatan) = JSONObject().put("kunci", c.kunci).put("nama", c.nama).put("uri", c.uri)
        .put("entri", c.entri).put("total", c.total).put("waktu", c.waktu)

    private fun dariJson(o: JSONObject, kunci: String = o.optString("kunci")) =
        Catatan(kunci, o.optString("nama"), o.optString("uri"), o.optString("entri"), o.optInt("total"), o.optLong("waktu"))

    private fun larik(s: String?): JSONArray = try {
        JSONArray(s ?: "[]")
    } catch (e: Exception) {
        JSONArray()
    }

    // ---------- riwayat 10 buku terakhir ----------

    fun riwayat(c: Context): List<Catatan> {
        val a = larik(c.prefs.getString("riwayat", "[]"))
        return (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { dariJson(it) } }.filter { it.kunci != "" && it.uri != "" }
    }

    private fun tulisRiwayat(c: Context, l: List<Catatan>) {
        val a = JSONArray()
        l.take(10).forEach { a.put(keJson(it)) }
        c.prefs.edit().putString("riwayat", a.toString()).apply()
    }

    fun catatRiwayat(c: Context, cat: Catatan) = tulisRiwayat(c, listOf(cat) + riwayat(c).filter { it.kunci != cat.kunci })
    fun hapusRiwayat(c: Context, kunci: String) = tulisRiwayat(c, riwayat(c).filter { it.kunci != kunci })
    fun kosongkanRiwayat(c: Context) = c.prefs.edit().remove("riwayat").apply()

    // ---------- posisi terakhir tiap buku ----------

    fun posisi(c: Context, kunci: String): Int = p(c, "posisi").getInt(kunci, 0)
    fun posisiTeks(c: Context, kunci: String): String = p(c, "posisi_teks").getString(kunci, "") ?: ""
    fun simpanPosisi(c: Context, kunci: String, pos: Int, cup: String = "") {
        p(c, "posisi").edit().putInt(kunci, pos).apply()
        if (cup != "") p(c, "posisi_teks").edit().putString(kunci, cup).apply()
    }

    fun bahasaBuku(c: Context, kunci: String): String = p(c, "bahasa_buku").getString(kunci, "") ?: ""
    fun aturBahasaBuku(c: Context, kunci: String, kode: String) = p(c, "bahasa_buku").edit().putString(kunci, kode).apply()

    // ---------- bookmark, boleh banyak dan bernama ----------

    private fun objTanda(c: Context, kunci: String): JSONObject? = p(c, "tanda").getString(kunci, null)?.let {
        try {
            JSONObject(it)
        } catch (e: Exception) {
            null
        }
    }

    private fun bacaLarikTanda(o: JSONObject): List<Tanda> {
        val a = o.optJSONArray("tanda") ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            a.optJSONObject(i)?.let { Tanda(it.optString("nama"), it.optInt("baris"), it.optLong("waktu"), it.optString("cup")) }
        }.sortedBy { it.baris }
    }

    fun tanda(c: Context, kunci: String): List<Tanda> = objTanda(c, kunci)?.let { bacaLarikTanda(it) } ?: emptyList()

    fun tulisTanda(c: Context, cat: Catatan, daftar: List<Tanda>) {
        if (daftar.isEmpty()) {
            p(c, "tanda").edit().remove(cat.kunci).apply()
            return
        }
        val a = JSONArray()
        daftar.sortedBy { it.baris }.forEach { a.put(JSONObject().put("nama", it.nama).put("baris", it.baris).put("waktu", it.waktu).put("cup", it.cup)) }
        val o = keJson(cat).put("tanda", a)
        p(c, "tanda").edit().putString(cat.kunci, o.toString()).apply()
    }

    fun tambahTanda(c: Context, cat: Catatan, t: Tanda) = tulisTanda(c, cat, tanda(c, cat.kunci) + t)

    fun semuaTanda(c: Context): List<Pair<Catatan, Tanda>> {
        val h = ArrayList<Pair<Catatan, Tanda>>()
        for ((k, v) in p(c, "tanda").all) {
            val o = try {
                JSONObject(v as? String ?: continue)
            } catch (e: Exception) {
                continue
            }
            val cat = dariJson(o, k)
            bacaLarikTanda(o).forEach { h.add(cat to it) }
        }
        return h.sortedWith(compareBy({ it.first.judul.lowercase() }, { it.second.baris }))
    }

    // ---------- cadangan ----------

    fun cadangan(c: Context): String {
        val pos = JSONObject()
        for ((k, v) in p(c, "posisi").all) if (v is Int) pos.put(k, v)
        val td = JSONObject()
        for ((k, v) in p(c, "tanda").all) if (v is String) try {
            td.put(k, JSONObject(v))
        } catch (e: Exception) {
        }
        return JSONObject().put("aplikasi", "JONI Pembaca Ebook").put("versi", 1)
            .put("riwayat", larik(c.prefs.getString("riwayat", "[]")))
            .put("posisi", pos).put("tanda", td)
            .put("kamus", c.prefs.getString("kamus", Logika.KAMUS_BAWAAN))
            .toString(1)
    }

    // Menggabungkan cadangan dengan data yang sudah ada. Hasilnya jumlah bookmark yang ditambahkan.
    fun pulihkan(c: Context, teks: String): Int {
        val o = JSONObject(teks)
        if (o.optString("aplikasi") != "JONI Pembaca Ebook") throw IllegalArgumentException("Berkas ini bukan cadangan JONI Pembaca Ebook.")
        val r = o.optJSONArray("riwayat") ?: JSONArray()
        val lama = riwayat(c)
        val baru = (0 until r.length()).mapNotNull { i -> r.optJSONObject(i)?.let { dariJson(it) } }
        tulisRiwayat(c, (lama + baru.filter { b -> lama.none { it.kunci == b.kunci } }).sortedByDescending { it.waktu })
        val pos = o.optJSONObject("posisi")
        if (pos != null) {
            val e = p(c, "posisi").edit()
            pos.keys().forEach { k -> if (!p(c, "posisi").contains(k)) e.putInt(k, pos.optInt(k)) }
            e.apply()
        }
        var jumlah = 0
        val td = o.optJSONObject("tanda")
        if (td != null) {
            td.keys().forEach { k ->
                val ob = td.optJSONObject(k) ?: return@forEach
                val cat = dariJson(ob, k)
                val ada = tanda(c, k)
                val tambah = bacaLarikTanda(ob).filter { t -> ada.none { it.baris == t.baris } }
                jumlah += tambah.size
                if (tambah.isNotEmpty()) tulisTanda(c, cat, ada + tambah)
            }
        }
        o.optString("kamus", "").let { if (it != "") c.prefs.edit().putString("kamus", it).apply() }
        return jumlah
    }
}
