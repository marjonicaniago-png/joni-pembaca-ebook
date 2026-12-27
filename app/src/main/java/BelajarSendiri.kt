package com.bangjoni.pembacaebook

import android.content.Context
import org.json.JSONObject
import java.io.File

// Belajar di HP sendiri: setiap kali AI (atau bukti HP yang kuat) mengenali uang atau benda dengan yakin, sidik gambarnya
// disimpan di HP ini saja. Lain kali, tanpa internet, HP ini sudah bisa mengenalinya. Tidak dikirim ke mana pun.
object BelajarSendiri {
    const val MAKS = 400

    class Ingatan(val jenis: String, val label: String, val lokal: String, val sidik: FloatArray)

    @Volatile private var cache: MutableList<Ingatan>? = null

    private fun berkas(c: Context) = File(c.filesDir, "belajar_sendiri.jsonl")

    @Synchronized
    private fun semua(c: Context): MutableList<Ingatan> {
        cache?.let { return it }
        val l = ArrayList<Ingatan>()
        try {
            berkas(c).takeIf { it.exists() }?.readLines()?.forEach { b ->
                if (b.isBlank()) return@forEach
                val j = JSONObject(b)
                l.add(Ingatan(j.getString("j"), j.getString("l"), j.optString("n"), Awan2.bacaSidik(j.getString("s"))))
            }
        } catch (e: Exception) {
        }
        cache = l
        return l
    }

    @Synchronized
    private fun tulis(c: Context, l: List<Ingatan>) {
        berkas(c).writeText(l.joinToString("") {
            JSONObject().put("j", it.jenis).put("l", it.label).put("n", it.lokal).put("s", Awan2.kodeSidik(it.sidik)).toString() + "\n"
        })
    }

    @Synchronized
    fun simpan(c: Context, jenis: String, label: String, lokal: String, sidik: FloatArray?) {
        if (sidik == null || label.isBlank()) return
        val l = semua(c)
        // Yang hampir sama persis tidak disimpan dua kali.
        if (l.any { it.jenis == jenis && it.label == label && Cocok.kosinus(it.sidik, sidik) > 0.97 }) return
        l.add(Ingatan(jenis, label, lokal, sidik.copyOf()))
        while (l.size > MAKS) l.removeAt(0)
        tulis(c, l)
        android.util.Log.i("JONIKAMERA", "belajar sendiri: simpan $jenis '$label' (${l.size} ingatan)")
    }

    // Untuk tombol Jawaban Salah: ingatan yang mirip dengan gambar itu dihapus.
    @Synchronized
    fun hapusMirip(c: Context, sidik: FloatArray?) {
        if (sidik == null) return
        val l = semua(c)
        if (l.removeAll { Cocok.kosinus(it.sidik, sidik) > 0.93 }) tulis(c, l)
    }

    fun jumlah(c: Context) = semua(c).size

    // Benda yang pernah dijelaskan AI di HP ini: (nama asli, nama dalam bahasa pengguna), tanpa ganda.
    fun bendaDikenal(c: Context): List<Pair<String, String>> =
        semua(c).filter { it.jenis == "benda" }.distinctBy { it.label.lowercase() }.map { it.label to it.lokal.ifBlank { it.label } }

    // Hasil: ingatan dengan label paling cocok, dan keyakinannya.
    fun kenali(c: Context, jenis: String, q: FloatArray, saring: (String) -> Boolean = { true }): Pair<Ingatan, Cocok.Hasil>? {
        val l = semua(c).filter { it.jenis == jenis && saring(it.label) && it.sidik.size == q.size }
        if (l.isEmpty()) return null
        val per = l.groupBy { it.label }
        val label = per.keys.toList()
        val h = Cocok.putuskan(label.map { Cocok.skor(q, per[it]!!.map { x -> x.sidik }) }, ambangPasti = 0.86, ambangMirip = 0.78, selisih = 0.04) ?: return null
        return per[label[h.indeks]]!!.last() to h
    }
}
