package com.bangjoni.pembacaebook

import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.util.Base64

// Logika murni untuk Firebase, Bantu Tingkatkan Pengenal, dan pengenal hasil belajar (bisa diuji tanpa HP).
object Awan2 {
    const val HARI_MS = 86400000L

    fun hari(ms: Long): Long = ms / HARI_MS

    // Nomor dokumen: <uid>_<hari>_<urutan>; aturan database menolak nomor lain.
    fun nomorDok(uid: String, hari: Long, n: Int) = "${uid}_${hari}_$n"

    // Sidik gambar (deretan angka) diringkas menjadi 1 bita per angka lalu ditulis sebagai teks base64.
    fun kodeSidik(v: FloatArray): String {
        var maks = 1e-9f
        for (x in v) maks = maxOf(maks, kotlin.math.abs(x))
        val b = ByteArray(v.size) { i -> Math.round(v[i] / maks * 127f).coerceIn(-127, 127).toByte() }
        return Base64.getEncoder().encodeToString(b)
    }

    fun bacaSidik(s: String): FloatArray {
        val b = Base64.getDecoder().decode(s)
        val v = FloatArray(b.size) { b[it].toFloat() }
        var n = 0.0
        for (x in v) n += x * x
        val k = if (n > 0) (1.0 / Math.sqrt(n)).toFloat() else 0f
        for (i in v.indices) v[i] *= k
        return v
    }

    // Baris tanda dari AI di akhir penjelasan Jelaskan Sekitar:
    // TAG: <nama benda dalam bahasa Inggris> | <nama benda dalam bahasa pengguna> | <warna di tengah foto, bahasa Inggris>
    class Tag(val benda: String, val lokal: String, val warna: String)

    fun pisahTag(teks: String): Pair<String, Tag?> {
        var tag: Tag? = null
        val sisa = teks.lines().filter { b ->
            val t = b.trim().trimStart('*', '-', ' ')
            if (t.startsWith("TAG:", ignoreCase = true)) {
                val p = t.substring(4).replace("*", "").split("|").map { it.trim().trim('.', '"', '\'').lowercase() }
                if (p.size >= 3 && p[0].isNotBlank() && p[0].length <= 40 && p[1].length <= 40 && p[2].length <= 20 && p[0] != "none")
                    tag = Tag(p[0], p[1], p[2])
                false
            } else true
        }
        return sisa.joinToString("\n").trim() to tag
    }

    private fun kata(s: String): List<String> = s.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }

    private fun jarakEdit(a: String, b: String): Int {
        val d = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var lalu = d[0]
            d[0] = i
            for (j in 1..b.length) {
                val sim = d[j]
                d[j] = minOf(d[j] + 1, d[j - 1] + 1, lalu + if (a[i - 1] == b[j - 1]) 0 else 1)
                lalu = sim
            }
        }
        return d[b.length]
    }

    // Pasangan kata salah baca HP -> bacaan AI (untuk kamus perbaikan tulisan). Hanya kata yang mirip ejaannya,
    // supaya yang terkumpul memang salah baca huruf, bukan kalimat lain. Bukan seluruh tulisan, hanya kata yang berbeda.
    fun pasanganKata(hp: String, ai: String, maks: Int = 15): List<Pair<String, String>> {
        val a = kata(hp.lowercase())
        val b = kata(ai.lowercase())
        if (a.isEmpty() || b.isEmpty() || a.size > 2000 || b.size > 2000) return emptyList()
        // Penyelarasan kata (urutan terpanjang yang sama), lalu bagian yang berbeda dipasangkan satu-satu.
        val n = a.size
        val m = b.size
        val p = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) for (j in m - 1 downTo 0)
            p[i][j] = if (a[i] == b[j]) p[i + 1][j + 1] + 1 else maxOf(p[i + 1][j], p[i][j + 1])
        val hasil = ArrayList<Pair<String, String>>()
        var i = 0
        var j = 0
        val bA = ArrayList<String>()
        val bB = ArrayList<String>()
        fun tutup() {
            if (bA.size == bB.size) for (k in bA.indices) {
                val x = bA[k]
                val y = bB[k]
                if (x != y && y.length >= 3 && x.length >= 2 && y.length <= 30 && jarakEdit(x, y) <= maxOf(1, y.length / 3) &&
                    y.none { it.isDigit() } && hasil.size < maks && hasil.none { it.first == x }) hasil.add(x to y)
            }
            bA.clear()
            bB.clear()
        }
        while (i < n && j < m) {
            if (a[i] == b[j]) {
                tutup()
                i++
                j++
            } else if (p[i + 1][j] >= p[i][j + 1]) bA.add(a[i++]) else bB.add(b[j++])
        }
        while (i < n) bA.add(a[i++])
        while (j < m) bB.add(b[j++])
        tutup()
        return hasil
    }

    // Kamus perbaikan tulisan hasil belajar: kata utuh diganti, huruf besar di awal kata dipertahankan.
    fun perbaikiKata(teks: String, kamus: Map<String, String>): String {
        if (kamus.isEmpty()) return teks
        return Regex("[\\p{L}\\p{N}]+").replace(teks) { m ->
            val w = m.value
            val ganti = kamus[w.lowercase()] ?: return@replace w
            when {
                w.length > 1 && w.all { !it.isLetter() || it.isUpperCase() } -> ganti.uppercase()
                w[0].isUpperCase() -> ganti.replaceFirstChar { it.uppercase() }
                else -> ganti
            }
        }
    }

    // Pengenal benda hasil belajar ("otak kecil"): satu lapis bobot di atas sidik gambar.
    class Kepala(val nama: List<String>, val lokal: List<Map<String, String>>, val dim: Int, val w: FloatArray, val b: FloatArray)

    // Format berkas: "JKP1", jumlah kelas, dimensi, lalu tiap kelas: nama Inggris, jumlah terjemahan, (kode bahasa, nama)...,
    // lalu bobot float32 (kelas x dimensi) dan bias float32.
    fun bacaKepala(data: ByteArray): Kepala? = try {
        val d = DataInputStream(ByteArrayInputStream(data))
        val sihir = ByteArray(4).also { d.readFully(it) }
        if (String(sihir) != "JKP1") null else {
            val n = d.readInt()
            val dim = d.readInt()
            val nama = ArrayList<String>()
            val lokal = ArrayList<Map<String, String>>()
            repeat(n) {
                nama.add(d.readUTF())
                val k = d.readInt()
                val m = HashMap<String, String>()
                repeat(k) { m[d.readUTF()] = d.readUTF() }
                lokal.add(m)
            }
            val w = FloatArray(n * dim) { d.readFloat() }
            val b = FloatArray(n) { d.readFloat() }
            Kepala(nama, lokal, dim, w, b)
        }
    } catch (e: Exception) {
        null
    }

    // Hasil: indeks kelas dan peluangnya (0 sampai 1).
    fun ramal(k: Kepala, x: FloatArray): Pair<Int, Float>? {
        if (x.size != k.dim || k.nama.isEmpty()) return null
        val z = DoubleArray(k.nama.size) { c ->
            var s = k.b[c].toDouble()
            val o = c * k.dim
            for (i in 0 until k.dim) s += k.w[o + i] * x[i]
            s
        }
        val maks = z.max()
        var jumlah = 0.0
        for (i in z.indices) {
            z[i] = Math.exp(z[i] - maks)
            jumlah += z[i]
        }
        var terbaik = 0
        for (i in z.indices) if (z[i] > z[terbaik]) terbaik = i
        return terbaik to (z[terbaik] / jumlah).toFloat()
    }

    fun namaKelas(k: Kepala, i: Int, bahasa: String): String = k.lokal[i][bahasa] ?: k.nama[i]

    // Warna hasil belajar: titik pusat per warna dalam ruang warna Lab (lebih mirip penglihatan manusia).
    class TitikWarna(val warna: String, val l: Double, val a: Double, val b: Double)

    fun keLab(r: Int, g: Int, b: Int): DoubleArray {
        fun lin(c: Int): Double {
            val x = c / 255.0
            return if (x <= 0.04045) x / 12.92 else Math.pow((x + 0.055) / 1.055, 2.4)
        }
        val rl = lin(r)
        val gl = lin(g)
        val bl = lin(b)
        val x = (0.4124 * rl + 0.3576 * gl + 0.1805 * bl) / 0.95047
        val y = 0.2126 * rl + 0.7152 * gl + 0.0722 * bl
        val z = (0.0193 * rl + 0.1192 * gl + 0.9505 * bl) / 1.08883
        fun f(t: Double) = if (t > 0.008856) Math.cbrt(t) else 7.787 * t + 16.0 / 116
        return doubleArrayOf(116 * f(y) - 16, 500 * (f(x) - f(y)), 200 * (f(y) - f(z)))
    }

    // Warna terdekat dari hasil belajar; null bila terlalu jauh dari semua titik (pakai aturan bawaan).
    fun warnaBelajar(titik: List<TitikWarna>, r: Int, g: Int, b: Int, batas: Double = 18.0): String? {
        if (titik.isEmpty()) return null
        val q = keLab(r, g, b)
        var terbaik: TitikWarna? = null
        var jarak = Double.MAX_VALUE
        for (t in titik) {
            val d = Math.sqrt((q[0] - t.l) * (q[0] - t.l) + (q[1] - t.a) * (q[1] - t.a) + (q[2] - t.b) * (q[2] - t.b))
            if (d < jarak) {
                jarak = d
                terbaik = t
            }
        }
        return if (jarak <= batas) terbaik?.warna else null
    }

    // Nama warna dari AI (bahasa Inggris) ke kunci warna aplikasi.
    fun kunciWarna(en: String): String? {
        val s = en.lowercase().replace("grey", "gray").trim()
        val gelap = s.startsWith("dark ") || s.startsWith("deep ")
        val muda = s.startsWith("light ") || s.startsWith("pale ")
        val dasar = s.removePrefix("dark ").removePrefix("deep ").removePrefix("light ").removePrefix("pale ").trim()
        return when (dasar) {
            "black" -> "hitam"
            "white", "off-white" -> "putih"
            "gray", "silver" -> if (gelap) "abu_tua" else if (muda) "abu_muda" else "abu"
            "red", "crimson", "maroon" -> if (gelap || dasar == "maroon") "merah_tua" else "merah"
            "pink", "magenta" -> "merah_muda"
            "brown", "tan" -> if (gelap) "cokelat_tua" else if (muda || dasar == "tan") "cokelat_muda" else "cokelat"
            "orange" -> "oranye"
            "cream", "beige", "ivory" -> "krem"
            "yellow", "gold" -> if (muda) "kuning_muda" else "kuning"
            "green", "olive", "lime" -> if (gelap || dasar == "olive") "hijau_tua" else if (muda || dasar == "lime") "hijau_muda" else "hijau"
            "teal", "turquoise", "cyan", "aqua" -> "tosca"
            "blue", "navy" -> if (gelap || dasar == "navy") "biru_tua" else if (muda) "biru_muda" else "biru"
            "purple", "violet", "lavender" -> if (muda || dasar == "lavender") "ungu_muda" else "ungu"
            else -> null
        }
    }

    fun angkaPolos(v: Double): String = java.math.BigDecimal.valueOf(v).stripTrailingZeros().toPlainString()

    // Kode dan nilai uang dari label "IDR 100000".
    fun uangDariLabel(s: String): Pair<String, Double>? {
        val p = s.trim().split(" ")
        if (p.size != 2 || !p[0].matches(Regex("[A-Z]{3}"))) return null
        val v = p[1].toDoubleOrNull() ?: return null
        return p[0] to v
    }
}

// Merakit APK baru dari APK yang terpasang ditambah berkas tambalan (hanya perbedaannya).
// Format JTB1: "JTB1", ukuran hasil, panjang tiga bagian terkompres (kendali, selisih, tambahan), lalu ketiganya (zlib).
// Kendali berisi rangkaian (x, y, z): x bita selisih ditambahkan ke berkas lama, y bita baru disalin, lalu posisi lama maju z.
object Tambal {
    class GagalTambal(pesan: String) : Exception(pesan)

    fun terapkan(lama: java.io.File, tambalan: java.io.File, keluar: java.io.File, batal: () -> Boolean = { false }) {
        java.io.DataInputStream(java.io.BufferedInputStream(tambalan.inputStream())).use { d ->
            val sihir = ByteArray(4).also { d.readFully(it) }
            if (String(sihir) != "JTB1") throw GagalTambal("bukan tambalan")
            val ukuranBaru = d.readLong()
            val pKendali = d.readLong()
            val pSelisih = d.readLong()
            val pTambah = d.readLong()
            if (ukuranBaru < 0 || pKendali < 0 || pSelisih < 0 || pTambah < 0) throw GagalTambal("kepala rusak")
            fun potong(n: Long): ByteArray {
                if (n > Int.MAX_VALUE) throw GagalTambal("terlalu besar")
                return ByteArray(n.toInt()).also { d.readFully(it) }
            }
            // Bagian terkompres dibaca dari berkas tambalan (kecil), lalu dibuka sambil jalan.
            val kendali = java.io.DataInputStream(java.util.zip.InflaterInputStream(potong(pKendali).inputStream()))
            val selisih = java.util.zip.InflaterInputStream(potong(pSelisih).inputStream()).buffered(1 shl 16)
            val tambah = java.util.zip.InflaterInputStream(potong(pTambah).inputStream()).buffered(1 shl 16)
            java.io.RandomAccessFile(lama, "r").use { tua ->
                val panjangLama = tua.length()
                java.io.BufferedOutputStream(keluar.outputStream(), 1 shl 16).use { k ->
                    val bufS = ByteArray(1 shl 16)
                    val bufL = ByteArray(1 shl 16)
                    var posLama = 0L
                    var posBaru = 0L
                    while (posBaru < ukuranBaru) {
                        if (batal()) throw GagalTambal("batal")
                        val x = kendali.readLong()
                        val y = kendali.readLong()
                        val z = kendali.readLong()
                        if (x < 0 || y < 0 || posBaru + x + y > ukuranBaru) throw GagalTambal("kendali rusak")
                        var sisa = x
                        while (sisa > 0) {
                            val n = minOf(sisa, bufS.size.toLong()).toInt()
                            bacaPenuh(selisih, bufS, n)
                            // Bagian berkas lama yang sejajar (di luar batas dianggap nol).
                            java.util.Arrays.fill(bufL, 0, n, 0)
                            if (posLama < panjangLama && posLama + n > 0) {
                                val awal = maxOf(0L, posLama)
                                val akhir = minOf(panjangLama, posLama + n)
                                tua.seek(awal)
                                tua.readFully(bufL, (awal - posLama).toInt(), (akhir - awal).toInt())
                            }
                            for (i in 0 until n) bufS[i] = (bufS[i] + bufL[i]).toByte()
                            k.write(bufS, 0, n)
                            posLama += n
                            posBaru += n
                            sisa -= n
                        }
                        sisa = y
                        while (sisa > 0) {
                            val n = minOf(sisa, bufS.size.toLong()).toInt()
                            bacaPenuh(tambah, bufS, n)
                            k.write(bufS, 0, n)
                            posBaru += n
                            sisa -= n
                        }
                        posLama += z
                    }
                }
            }
        }
    }

    private fun bacaPenuh(s: java.io.InputStream, b: ByteArray, n: Int) {
        var dapat = 0
        while (dapat < n) {
            val r = s.read(b, dapat, n - dapat)
            if (r < 0) throw GagalTambal("tambalan terpotong")
            dapat += r
        }
    }
}
