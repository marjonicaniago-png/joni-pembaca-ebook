package com.bangjoni.pembacaebook

// Logika murni (bisa diuji tanpa HP): penyaring contoh Bantu Tingkatkan Pengenal dan Cari Benda.

object Saring {
    // Nama benda disamakan dulu: huruf kecil, tanpa tanda baca, tanpa akhiran jamak bahasa Inggris.
    fun normal(s: String): String {
        val k = s.lowercase().replace(Regex("[^\\p{L}\\p{N} ]+"), " ").replace(Regex("\\s+"), " ").trim()
        return k.split(" ").joinToString(" ") { w ->
            when {
                w.length > 4 && w.endsWith("ies") -> w.dropLast(3) + "y"
                w.length > 3 && w.endsWith("es") && (w.endsWith("ches") || w.endsWith("shes") || w.endsWith("sses") || w.endsWith("xes")) -> w.dropLast(2)
                w.length > 3 && w.endsWith("s") && !w.endsWith("ss") -> w.dropLast(1)
                else -> w
            }
        }
    }

    // Benda dari AI perlu dikirim bila HP belum mengenalnya dengan yakin (atau salah menyebutnya).
    // dikenalHp: nama-nama yang HP sendiri sudah yakin (pengenal bawaan dan hasil latihan semua pengguna).
    fun perluBenda(labelAi: String, dikenalHp: Collection<String>): Boolean {
        val a = normal(labelAi)
        if (a.isBlank()) return false
        return dikenalHp.none { normal(it) == a }
    }

    // Warna dari AI perlu dikirim bila HP menyebut warna lain.
    fun perluWarna(kunciAi: String, kunciHp: String?): Boolean = kunciHp == null || kunciHp != kunciAi

    // Uang dari AI perlu dikirim bila pengenal gambar HP belum yakin atau yakin pada nominal lain.
    fun perluUang(labelAi: String, labelHpYakin: String?): Boolean = labelHpYakin == null || labelHpYakin != labelAi

    // Pasangan kata (salah baca HP -> bacaan AI) yang sudah ada di kamus tidak perlu dikirim lagi.
    fun saringPasangan(p: List<Pair<String, String>>, kamus: Map<String, String>): List<Pair<String, String>> =
        p.filter { (salah, benar) -> kamus[salah.lowercase()]?.lowercase() != benar.lowercase() }
}

object CariBenda {
    const val JENIS_80 = "80"
    const val JENIS_400 = "400"
    const val JENIS_SAYA = "saya"
    const val JENIS_BELAJAR = "belajar"
    const val JENIS_AI = "ai"

    // Benda yang dicari. kunci: nama asli (pengenal 80 benda dan hasil belajar) atau nomor Benda Saya.
    data class Sasaran(val jenis: String, val kunci: String, val nama: String) {
        fun simpan(): String = listOf(jenis, kunci, nama).joinToString("\t")

        companion object {
            fun baca(s: String): Sasaran? {
                val b = s.split("\t")
                return if (b.size == 3 && b[0] in listOf(JENIS_80, JENIS_400, JENIS_SAYA, JENIS_BELAJAR, JENIS_AI) && b[2].isNotBlank()) Sasaran(b[0], b[1], b[2]) else null
            }
        }
    }

    private fun kata(s: String) = Saring.normal(s).split(" ").filter { it.isNotBlank() }

    // Mencocokkan nama yang diketik atau diucapkan dengan benda yang dikenal HP (tanpa internet).
    // calon: sasaran beserta nama-nama lainnya (bahasa Indonesia dan bahasa Inggris). Bila tidak cocok: dicari dengan AI.
    fun cocokkan(teks: String, calon: List<Pair<Sasaran, List<String>>>): Sasaran {
        val q = Saring.normal(teks)
        val qk = kata(teks)
        if (q.isBlank()) return Sasaran(JENIS_AI, "", teks.trim())
        // 1. Sama persis (Benda Saya didahulukan, lalu hasil belajar, lalu 80 benda: urutan calon).
        for ((s, nama) in calon) if (nama.any { Saring.normal(it) == q }) return s
        // 2. Nama yang diketik hanya menambah kata sapaan atau kata umum ("cari gelas saya", "gelasnya").
        val umum = setOf("cari", "carikan", "tolong", "saya", "aku", "ku", "punya", "milik", "the", "a", "my", "find", "di", "mana", "dimana", "yang", "ini", "itu")
        val inti = qk.filter { it !in umum }.map { it.removeSuffix("nya").removeSuffix("ku") }
        if (inti.isNotEmpty()) {
            val gabung = Saring.normal(inti.joinToString(" "))
            for ((s, nama) in calon) if (nama.any { Saring.normal(it) == gabung }) return s
        }
        // Lebih rinci dari nama benda (misalnya "dompet cokelat", "gelas merah") tidak bisa dibedakan tanpa AI.
        return Sasaran(JENIS_AI, "", teks.trim())
    }

    // Arah benda dari letaknya di gambar. cx, cy: titik tengah (0..1); luas: bagian gambar yang tertutup benda (0..1).
    class Arah(val datar: String, val tegak: String, val jarak: String) {
        val tengah get() = datar == "tengah" && tegak == ""
        fun kunci() = "$datar|$tegak|$jarak"
    }

    fun arah(cx: Double, cy: Double, luas: Double): Arah {
        val datar = when {
            cx < 0.36 -> "kiri"
            cx > 0.64 -> "kanan"
            else -> "tengah"
        }
        val tegak = when {
            cy < 0.3 -> "atas"
            cy > 0.7 -> "bawah"
            else -> ""
        }
        val jarak = when {
            luas >= 0.45 -> "sangat_dekat"
            luas >= 0.2 -> "dekat"
            luas < 0.03 -> "jauh"
            else -> ""
        }
        return Arah(datar, tegak, jarak)
    }

    // Seberapa dekat ke tengah (0 jauh dari tengah .. 1 tepat di tengah), untuk cepat-lambatnya bunyi.
    fun dekatTengah(cx: Double, cy: Double): Double {
        val d = Math.sqrt((cx - 0.5) * (cx - 0.5) + (cy - 0.5) * (cy - 0.5)) / 0.7071
        return (1.0 - d).coerceIn(0.0, 1.0)
    }

    // Jeda antara bunyi tit: makin di tengah dan makin dekat, makin cepat.
    fun jedaBunyi(cx: Double, cy: Double, luas: Double): Long {
        val n = (0.7 * dekatTengah(cx, cy) + 0.3 * (luas / 0.45).coerceIn(0.0, 1.0))
        return (1300 - 1100 * n).toLong().coerceIn(200, 1300)
    }

    // Jawaban AI untuk pencarian: baris pertama "ADA" atau "TIDAK", lalu letak: kiri/tengah/kanan, atas/bawah, dekat/jauh.
    class JawabanAi(val ada: Boolean, val arah: Arah?, val keterangan: String)

    fun bacaJawabanAi(teks: String): JawabanAi {
        val baris = teks.lines().map { it.trim().trimStart('*', '-', ' ') }.filter { it.isNotBlank() }
        if (baris.isEmpty()) return JawabanAi(false, null, "")
        val awal = baris[0].uppercase()
        val ada = awal.startsWith("ADA") || awal.startsWith("YES") || awal.startsWith("FOUND")
        if (!ada) return JawabanAi(false, null, baris.drop(1).joinToString(" ").take(300))
        val sisa = baris.joinToString(" ").lowercase()
        fun ambil(kunci: String) = Regex("$kunci\\s*[:=]\\s*([a-z_]+)").find(sisa)?.groupValues?.get(1)
        val datar = when (ambil("x")) { "left", "kiri" -> "kiri"; "right", "kanan" -> "kanan"; else -> "tengah" }
        val tegak = when (ambil("y")) { "top", "up", "atas" -> "atas"; "bottom", "down", "bawah" -> "bawah"; else -> "" }
        val jarak = when (ambil("jarak") ?: ambil("distance")) { "very_near", "sangat_dekat" -> "sangat_dekat"; "near", "dekat" -> "dekat"; "far", "jauh" -> "jauh"; else -> "" }
        val ket = baris.drop(1).filter { !Regex("^(x|y|jarak|distance)\\s*[:=]", RegexOption.IGNORE_CASE).containsMatchIn(it) }.joinToString(" ").take(300)
        return JawabanAi(true, Arah(datar, tegak, jarak), ket)
    }

    // Daftar pencarian terakhir: yang baru di depan, tanpa ganda, paling banyak 8.
    fun tambahTerakhir(lama: List<Sasaran>, baru: Sasaran): List<Sasaran> =
        (listOf(baru) + lama.filter { !(it.jenis == baru.jenis && it.kunci == baru.kunci && Saring.normal(it.nama) == Saring.normal(baru.nama)) }).take(8)
}
