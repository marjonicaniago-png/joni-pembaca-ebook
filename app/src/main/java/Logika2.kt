package com.bangjoni.pembacaebook

// Logika tanpa Android (bisa diuji): susunan halaman buku, QRIS, penyusun kalimat Jelaskan Sekitar, dan Benda Saya.

// ---------- Memindai buku: urutan kolom, pembersihan halaman, ketajaman foto, skor bunyi pemandu ----------

object Pindai {
    class Baris(val teks: String, val k: Kotak)

    // Mencari celah tegak di antara dua kolom (atau dua halaman buku terbuka). Hasil: posisi x celah, atau null.
    // Beberapa baris boleh melintasi celah (judul di atas atau nomor halaman di bawah), paling banyak 15% baris.
    fun celahKolom(baris: List<Baris>, lebar: Int): Int? {
        if (baris.size < 6 || lebar <= 0) return null
        val bolehSilang = maxOf(2, (baris.size * 0.15).toInt())
        var terbaik: Int? = null
        var silangTerbaik = Int.MAX_VALUE
        var nilaiTerbaik = 0
        var x = (lebar * 0.3).toInt()
        val akhir = (lebar * 0.7).toInt()
        val langkah = maxOf(1, lebar / 100)
        while (x <= akhir) {
            val silang = baris.count { it.k.kiri < x && it.k.kanan > x }
            if (silang <= bolehSilang) {
                val kiri = baris.count { it.k.kanan <= x }
                val kanan = baris.count { it.k.kiri >= x }
                val n = minOf(kiri, kanan)
                if (n >= 3 && (silang < silangTerbaik || (silang == silangTerbaik && n > nilaiTerbaik))) {
                    silangTerbaik = silang
                    nilaiTerbaik = n
                    terbaik = x
                }
            }
            x += langkah
        }
        val t = terbaik ?: return null
        // Ambil tengah celah yang kosong itu.
        val kiriMaks = baris.filter { it.k.kanan <= t }.maxOf { it.k.kanan }
        val kananMin = baris.filter { it.k.kiri >= t }.minOf { it.k.kiri }
        return (kiriMaks + kananMin) / 2
    }

    // Urutan baca: judul di atas dulu, lalu kolom kiri dari atas ke bawah, lalu kolom kanan, lalu baris di bawah (catatan, nomor).
    // Satu kolom: dari atas ke bawah.
    fun susun(baris: List<Baris>, lebar: Int): Pair<List<String>, Boolean> {
        val celah = celahKolom(baris, lebar)
        fun urut(l: List<Baris>) = l.sortedWith(compareBy({ it.k.atas }, { it.k.kiri })).map { it.teks }
        if (celah == null) return urut(baris) to false
        val silang = baris.filter { it.k.kiri < celah && it.k.kanan > celah }
        val sisa = baris - silang.toSet()
        val kiri = sisa.filter { (it.k.kiri + it.k.kanan) / 2 < celah }
        val kanan = sisa.filter { (it.k.kiri + it.k.kanan) / 2 >= celah }
        val atasKolom = sisa.minOf { it.k.atas }
        val atas = silang.filter { it.k.atas < atasKolom }
        val bawah = silang - atas.toSet()
        return (urut(atas) + urut(kiri) + urut(kanan) + urut(bawah)) to true
    }

    private val rNomor = Regex("^[\\s\\-–—.·•|]*((halaman|hal\\.?|page|p\\.)\\s*)?([0-9]{1,4}|[ivxlcdm]{1,7})[\\s\\-–—.·•|]*$", RegexOption.IGNORE_CASE)

    fun nomorHalaman(s: String): Boolean = rNomor.matches(s.trim())

    private fun inti(s: String) = s.lowercase().filter { it.isLetter() }

    // Membersihkan satu halaman: nomor halaman dibuang, judul berulang di atas halaman (sama dengan halaman sebelumnya) dibuang,
    // kata yang terpotong tanda hubung di akhir baris disambung. Hasil: baris bersih dan "kepala" halaman ini untuk halaman berikutnya.
    fun bersihkan(baris: List<String>, kepalaSebelum: String?): Pair<List<String>, String?> {
        val b = baris.map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
        val kepala = b.firstOrNull { !nomorHalaman(it) }
        b.removeAll { nomorHalaman(it) }
        if (b.size > 2 && kepalaSebelum != null) {
            val k = inti(kepalaSebelum)
            val pertama = b.first()
            if (pertama.length <= 70 && k.length >= 4 && inti(pertama) == k) b.removeAt(0)
        }
        val hasil = ArrayList<String>()
        var i = 0
        while (i < b.size) {
            var s = b[i]
            while (i + 1 < b.size && s.length > 2 && (s.endsWith("-") || s.endsWith("¬")) && s[s.length - 2].isLetter() &&
                b[i + 1].firstOrNull()?.isLowerCase() == true
            ) {
                val sisa = b[i + 1]
                val kataSambung = sisa.substringBefore(' ')
                s = s.dropLast(1) + kataSambung
                val lanjut = sisa.substringAfter(' ', "")
                i++
                if (lanjut.isNotEmpty()) {
                    hasil.add(s)
                    s = lanjut
                }
            }
            hasil.add(s)
            i++
        }
        return hasil to kepala
    }

    // Ketajaman foto: ragam (variance) operator Laplace pada gambar kecil hitam-putih. Kecil berarti buram.
    fun ketajaman(abu: IntArray, lebar: Int, tinggi: Int): Double {
        if (lebar < 3 || tinggi < 3 || abu.size < lebar * tinggi) return 0.0
        var jumlah = 0.0
        var kuadrat = 0.0
        var n = 0
        for (y in 1 until tinggi - 1) for (x in 1 until lebar - 1) {
            val i = y * lebar + x
            val l = (abu[i - 1] + abu[i + 1] + abu[i - lebar] + abu[i + lebar] - 4 * abu[i]).toDouble()
            jumlah += l
            kuadrat += l * l
            n++
        }
        val rata = jumlah / n
        return kuadrat / n - rata * rata
    }

    // Skor bunyi pemandu 0..1: makin tinggi makin pas (tulisan utuh di dalam bingkai, cukup besar, di tengah).
    fun skor(kotak: List<Kotak>, lebar: Int, tinggi: Int): Double {
        if (kotak.isEmpty() || lebar <= 0 || tinggi <= 0) return 0.0
        val l = kotak.minOf { it.kiri }.toDouble() / lebar
        val t = kotak.minOf { it.atas }.toDouble() / tinggi
        val r = kotak.maxOf { it.kanan }.toDouble() / lebar
        val b = kotak.maxOf { it.bawah }.toDouble() / tinggi
        // Tepi: tulisan yang menempel tepi bingkai kemungkinan terpotong.
        val tepi = minOf(l, t, 1 - r, 1 - b)
        val sTepi = (tepi / 0.05).coerceIn(0.0, 1.0)
        val luas = (r - l) * (b - t)
        val sLuas = when {
            luas < 0.2 -> luas / 0.2
            luas > 0.9 -> 0.5
            else -> 1.0
        }
        val tengah = 1 - (Math.abs((l + r) / 2 - 0.5) + Math.abs((t + b) / 2 - 0.5))
        return (0.45 * sTepi + 0.35 * sLuas + 0.2 * tengah.coerceIn(0.0, 1.0)).coerceIn(0.0, 1.0)
    }
}

// ---------- QRIS: membaca nama toko penerima dari kode QR pembayaran ----------

object Qris {
    class Info(val nama: String, val kota: String, val nominal: String?, val crcSah: Boolean)

    // Isi QRIS berbentuk tag (2 angka), panjang (2 angka), nilai.
    fun urai(s: String): Map<String, String>? {
        val m = LinkedHashMap<String, String>()
        var i = 0
        while (i + 4 <= s.length) {
            val tag = s.substring(i, i + 2)
            val p = s.substring(i + 2, i + 4).toIntOrNull() ?: return null
            if (!tag.all { it.isDigit() } || i + 4 + p > s.length) return null
            m[tag] = s.substring(i + 4, i + 4 + p)
            i += 4 + p
        }
        return if (i == s.length) m else null
    }

    fun crc16(s: String): Int {
        var crc = 0xFFFF
        for (b in s.toByteArray(Charsets.UTF_8)) {
            crc = crc xor ((b.toInt() and 0xFF) shl 8)
            repeat(8) { crc = if (crc and 0x8000 != 0) (crc shl 1) xor 0x1021 else crc shl 1 }
            crc = crc and 0xFFFF
        }
        return crc
    }

    fun baca(s: String): Info? {
        if (!s.startsWith("000201")) return null
        val m = urai(s) ?: return null
        val nama = m["59"]?.trim() ?: return null
        val kota = m["60"]?.trim() ?: ""
        val crc = m["63"]
        val sah = crc != null && s.length >= 4 && crc.equals("%04X".format(crc16(s.dropLast(4))), ignoreCase = true)
        return Info(nama, kota, m["54"]?.trim(), sah)
    }
}

// ---------- Penyusun Kalimat Jelaskan Sekitar ----------

object Susun {
    class Benda(val nama: String, val k: Kotak, val warna: String?)

    // Arah jam dari letak mendatar di gambar (0 = tepi kiri, 1 = tepi kanan), dengan sudut pandang kamera sekitar 60 derajat.
    fun jam(cx: Double, sudut: Double = 60.0): Int {
        val derajat = (cx - 0.5) * sudut
        var j = 12 + Math.round(derajat / 30.0).toInt()
        if (j > 12) j -= 12
        return j
    }

    fun jarak(k: Kotak, lebar: Int, tinggi: Int): String {
        val luas = (k.kanan - k.kiri).toDouble() * (k.bawah - k.atas) / (lebar.toDouble() * tinggi)
        val tinggiRelatif = (k.bawah - k.atas).toDouble() / tinggi
        return when {
            luas > 0.3 || tinggiRelatif > 0.75 -> "dekat"
            luas < 0.03 -> "jauh"
            else -> ""
        }
    }

    private val hewan = setOf("bird", "cat", "dog", "horse", "sheep", "cow", "elephant", "bear", "zebra", "giraffe")

    // Kalimat bahasa Indonesia: benda terbesar/terdekat disebut lebih dulu, paling banyak "maks" jenis.
    fun kalimat(
        benda: List<Benda>, lebar: Int, tinggi: Int, maks: Int,
        nama: (String) -> String, warna: (String) -> String, indonesia: Boolean
    ): String {
        if (benda.isEmpty()) return ""
        val urut = benda.sortedByDescending { (it.k.kanan - it.k.kiri).toLong() * (it.k.bawah - it.k.atas) }
        val kelompok = LinkedHashMap<String, MutableList<Benda>>()
        for (b in urut) kelompok.getOrPut(b.nama) { ArrayList() }.add(b)
        val bagian = ArrayList<String>()
        for ((n, daftar) in kelompok.entries.take(maks)) {
            val nm = nama(n)
            if (nm.isBlank()) continue
            val jamList = daftar.map { jam((it.k.kiri + it.k.kanan) / 2.0 / lebar) }
            val warnaList = daftar.mapNotNull { it.warna }.distinct().map { warna(it) }
            val sb = StringBuilder()
            if (indonesia) {
                if (daftar.size == 1) {
                    val satu = daftar[0]
                    sb.append(if (n == "person") "seorang" else if (n in hewan) "seekor" else "sebuah").append(' ').append(nm)
                    if (warnaList.isNotEmpty() && n != "person") sb.append(' ').append(warnaList[0])
                    sb.append(" di arah jam ").append(jamList[0])
                    val j = jarak(satu.k, lebar, tinggi)
                    if (j != "") sb.append(", ").append(j)
                } else {
                    sb.append(daftar.size).append(' ').append(nm)
                    if (warnaList.isNotEmpty() && n != "person") sb.append(" (").append(warnaList.joinToString(" dan ")).append(')')
                    sb.append(" di arah jam ").append(jamList.sorted().distinct().joinToString(", "))
                }
            } else {
                if (daftar.size == 1) {
                    sb.append("a ")
                    if (warnaList.isNotEmpty() && n != "person") sb.append(warnaList[0]).append(' ')
                    sb.append(nm).append(" at ").append(jamList[0]).append(" o'clock")
                    val j = jarak(daftar[0].k, lebar, tinggi)
                    if (j == "dekat") sb.append(", near") else if (j == "jauh") sb.append(", far")
                } else {
                    sb.append(daftar.size).append(' ').append(nm)
                    if (warnaList.isNotEmpty() && n != "person") sb.append(" (").append(warnaList.joinToString(" and ")).append(')')
                    sb.append(" at ").append(jamList.sorted().distinct().joinToString(", ")).append(" o'clock")
                }
            }
            bagian.add(sb.toString())
        }
        if (bagian.isEmpty()) return ""
        return (if (indonesia) "Di depan ada " else "In front: ") + bagian.joinToString("; ") + "."
    }
}

// ---------- Benda Saya: mencocokkan sidik gambar (embedding) ----------

object Cocok {
    fun kosinus(a: FloatArray, b: FloatArray): Double {
        if (a.size != b.size || a.isEmpty()) return 0.0
        var d = 0.0
        var na = 0.0
        var nb = 0.0
        for (i in a.indices) {
            d += a[i] * b[i]
            na += a[i] * a[i]
            nb += b[i] * b[i]
        }
        return if (na == 0.0 || nb == 0.0) 0.0 else d / Math.sqrt(na * nb)
    }

    // Skor satu benda: rata-rata dua kemiripan tertinggi dari contoh-contohnya.
    fun skor(q: FloatArray, contoh: List<FloatArray>): Double {
        if (contoh.isEmpty()) return 0.0
        val s = contoh.map { kosinus(q, it) }.sortedDescending()
        return if (s.size == 1) s[0] else (s[0] + s[1]) / 2
    }

    // Keputusan: "pasti" bila skor tinggi dan jelas lebih tinggi dari benda lain; "mirip" bila cukup tinggi; null bila tidak ada.
    class Hasil(val indeks: Int, val skor: Double, val pasti: Boolean)

    fun putuskan(skor: List<Double>, ambangPasti: Double = 0.82, ambangMirip: Double = 0.74, selisih: Double = 0.04): Hasil? {
        if (skor.isEmpty()) return null
        val i = skor.indices.maxByOrNull { skor[it] } ?: return null
        val kedua = skor.filterIndexed { j, _ -> j != i }.maxOrNull() ?: 0.0
        val s = skor[i]
        if (s < ambangMirip || s - kedua < selisih) return null
        return Hasil(i, s, s >= ambangPasti)
    }
}

// ---------- Kenali Uang Rupiah: beberapa bukti harus cocok sebelum nominal disebut ----------

object Rupiah {
    const val AI_PASTI = "pasti"
    const val AI_KEMUNGKINAN = "kemungkinan"
    const val AI_RAGU = "ragu"

    // Jawaban AI untuk Rupiah dicocokkan dengan bukti HP: cocok dengan salah satu bukti (dan tidak dibantah pengenal
    // gambar yang yakin) berarti pasti; HP tanpa bukti sama sekali berarti kemungkinan; selain itu ragu (tidak disebut).
    fun cocokkanAi(ai: Int, bukti: Set<Int>, sidikYakin: Int?): String = when {
        sidikYakin != null && sidikYakin != ai -> AI_RAGU
        bukti.isEmpty() -> AI_KEMUNGKINAN
        ai in bukti -> AI_PASTI
        else -> AI_RAGU
    }

    val KERTAS = listOf(100000, 50000, 20000, 10000, 5000, 2000, 1000)
    private val kata = listOf(
        "SERATUS RIBU" to 100000, "LIMA PULUH RIBU" to 50000, "DUA PULUH RIBU" to 20000, "SEPULUH RIBU" to 10000,
        "LIMA RIBU" to 5000, "DUA RIBU" to 2000, "SATU RIBU" to 1000, "SERIBU" to 1000,
        "LIMA RATUS RUPIAH" to 500, "DUA RATUS RUPIAH" to 200, "SERATUS RUPIAH" to 100
    )
    private val rKertas = Regex("(?<![0-9.,])(100[.,]?000|50[.,]?000|20[.,]?000|10[.,]?000|5[.,]?000|2[.,]?000|1[.,]?000)(?![0-9])")
    private val rLogam = Regex("(?<![0-9.,])(500|200|100)(?![0-9.,])")

    // Bukti dari tulisan: nominal dari kata ("SERATUS RIBU"), dari angka ("100000"), dan apakah uang logam.
    class Tulisan(val kata: Int?, val angka: Int?, val logam: Boolean)

    fun bacaTulisan(teks: String): Tulisan {
        if (Kamera2.asing(teks)) return Tulisan(null, null, false)
        var u = teks.uppercase().replace('\n', ' ').replace(Regex("\\s+"), " ")
        val sKata = HashMap<Int, Int>()
        for ((k, n) in kata) {
            while (u.contains(k)) {
                sKata[n] = (sKata[n] ?: 0) + 1
                u = u.replaceFirst(k, " ")
            }
        }
        val sAngka = HashMap<Int, Int>()
        for (m in rKertas.findAll(u)) {
            val n = m.value.replace(".", "").replace(",", "").toInt()
            sAngka[n] = (sAngka[n] ?: 0) + 1
        }
        var logam = false
        if (u.contains("RUPIAH") || u.contains("BANK INDONESIA")) {
            for (m in rLogam.findAll(u)) {
                val n = m.value.toInt()
                sAngka[n] = (sAngka[n] ?: 0) + 1
            }
        }
        val k = sKata.maxByOrNull { it.value }?.key
        // Angka: hanya bila satu nominal jelas paling sering (angka berbeda-beda berarti ada yang terpotong).
        val urutAngka = sAngka.entries.sortedByDescending { it.value }
        val a = if (urutAngka.isEmpty()) null else if (urutAngka.size == 1 || urutAngka[0].value > urutAngka[1].value) urutAngka[0].key else null
        if ((k != null && k < 1000) || (a != null && a < 1000)) logam = true
        return Tulisan(k, a, logam)
    }

    // Bukti warna: titik warna bagian tengah dibandingkan dengan profil warna gambar resmi setiap nominal.
    // profil: (nominal, sebaran warna). Hasil: nominal paling cocok, atau null bila tidak jelas.
    private val netral = setOf("putih", "abu_muda", "abu", "abu_tua", "hitam")

    fun sebaranWarna(titik: IntArray): Pair<Map<String, Double>, Double> {
        val hit = HashMap<String, Int>()
        var berwarna = 0
        for (p in titik) {
            val k = Sekitar2.namaWarna((p shr 16) and 255, (p shr 8) and 255, p and 255)
            if (k in netral) continue
            hit[k] = (hit[k] ?: 0) + 1
            berwarna++
        }
        val t = maxOf(1, berwarna).toDouble()
        return hit.mapValues { it.value / t } to (berwarna.toDouble() / maxOf(1, titik.size))
    }

    fun warna(titik: IntArray, profil: List<Pair<Int, Map<String, Double>>>): Int? {
        if (profil.isEmpty()) return null
        val (sebaran, bagianBerwarna) = sebaranWarna(titik)
        if (bagianBerwarna < 0.25) return null
        val skor = HashMap<Int, Double>()
        for ((n, p) in profil) {
            var s = 0.0
            for ((k, v) in sebaran) s += minOf(v, p[k] ?: 0.0)
            if (s > (skor[n] ?: 0.0)) skor[n] = s
        }
        val urut = skor.entries.sortedByDescending { it.value }
        val terbaik = urut.firstOrNull() ?: return null
        val kedua = urut.getOrNull(1)?.value ?: 0.0
        return if (terbaik.value >= 0.45 && terbaik.value - kedua >= 0.1) terbaik.key else null
    }

    // Semua bukti satu bingkai.
    class Bukti(val kata: Int?, val angka: Int?, val warna: Int?, val sidik: Int?, val sidikYakin: Boolean, val logam: Boolean = false)

    // Keputusan: nominal yang disebut, atau null bila belum yakin. Lebih baik "belum yakin" daripada salah sebut.
    fun putuskan(b: Bukti): Int? {
        // Uang logam: hanya dari tulisan (kata, atau angka bersama tulisan RUPIAH).
        if (b.logam) return b.kata ?: b.angka
        // Tulisan nominal ("SERATUS RIBU") paling dipercaya, kecuali warna dan sidik sama-sama menunjuk nominal lain.
        if (b.kata != null) {
            if (b.warna != null && b.sidik != null && b.warna == b.sidik && b.warna != b.kata) return null
            if (b.sidik != null && b.sidikYakin && b.sidik != b.kata) return null
            return b.kata
        }
        val dukung = HashMap<Int, Int>()
        b.angka?.let { dukung[it] = (dukung[it] ?: 0) + 1 }
        b.warna?.let { dukung[it] = (dukung[it] ?: 0) + 1 }
        b.sidik?.let { dukung[it] = (dukung[it] ?: 0) + 1 }
        val cocok = dukung.filter { it.value >= 2 }
        if (cocok.size != 1) return null
        val n = cocok.keys.first()
        // Sidik yang yakin menunjuk nominal lain: jangan disebut.
        if (b.sidik != null && b.sidikYakin && b.sidik != n) return null
        return n
    }
}
