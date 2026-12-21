package com.bangjoni.pembacaebook

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.text.Normalizer

// Pembaca format dokumen tambahan (ODT, RTF, FB2, MOBI, DOC) dan perapi teks.
// Murni Kotlin tanpa Android supaya bisa diuji otomatis.
object Format {
    private val OPSI = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)

    private fun charset(nama: String, cadangan: Charset = Charsets.ISO_8859_1): Charset = try {
        Charset.forName(nama)
    } catch (e: Exception) {
        cadangan
    }

    private val cp1252: Charset by lazy { charset("windows-1252") }

    // ---------- ODT (LibreOffice, WPS) ----------

    private val rOdtBlok = Regex("<text:(h|p)\\b([^>]*)>(.*?)</text:\\1>|<text:(h|p)\\b[^>]*/>", RegexOption.DOT_MATCHES_ALL)
    private val rOdtSpasi = Regex("<text:s(?:\\s+text:c=\"(\\d+)\")?\\s*/>")
    private val rTag = Regex("<[^>]*>")

    fun odtKeIsi(xml: String): Isi {
        val baris = ArrayList<String>()
        val bab = ArrayList<Bab>()
        val badan = xml.substringAfter("<office:body>", xml)
        for (m in rOdtBlok.findAll(badan)) {
            if (m.groupValues[1] == "") continue
            var s = m.groupValues[3]
            s = Regex("<text:note\\b.*?</text:note>", RegexOption.DOT_MATCHES_ALL).replace(s, "")
            s = rOdtSpasi.replace(s) { " ".repeat(it.groupValues[1].toIntOrNull()?.coerceIn(1, 10) ?: 1) }
            s = s.replace(Regex("<text:tab\\s*/>"), " ").replace(Regex("<text:line-break\\s*/>"), "\n")
            s = Logika.dekodeEntitas(rTag.replace(s, ""))
            val bag = Logika.pecahBaris(s)
            if (bag.isEmpty()) continue
            if (m.groupValues[1] == "h") bab.add(Bab(baris.size, Logika.potong(bag[0], 80)))
            baris.addAll(bag)
        }
        return Isi(baris, if (bab.isEmpty()) Logika.deteksiBab(baris) else bab)
    }

    // ---------- RTF ----------

    private val TUJUAN_LEWAT = setOf(
        "fonttbl", "colortbl", "stylesheet", "info", "pict", "object", "header", "footer", "headerl", "headerr",
        "headerf", "footerl", "footerr", "footerf", "footnote", "listtable", "listoverridetable", "rsidtbl", "generator",
        "xmlnstbl", "themedata", "colorschememapping", "latentstyles", "datastore", "fldinst", "filetbl", "revtbl",
        "pgdsctbl", "bkmkstart", "bkmkend", "shppict", "nonshppict", "mmathPr", "wgrffmtfilter", "defchp", "defpap"
    )

    private class KeadaanRtf(var lewat: Boolean, var uc: Int) {
        fun salin() = KeadaanRtf(lewat, uc)
    }

    fun rtfKeTeks(b: ByteArray): String {
        val s = String(b, Charsets.ISO_8859_1)
        val keluar = StringBuilder()
        val tertunda = ByteArrayOutputStream()
        var cs: Charset = cp1252
        val tumpuk = ArrayList<KeadaanRtf>()
        var k = KeadaanRtf(false, 1)
        var lewatiUnicode = 0
        var awalKelompok = false
        fun tuang() {
            if (tertunda.size() > 0) {
                keluar.append(String(tertunda.toByteArray(), cs))
                tertunda.reset()
            }
        }
        var i = 0
        val n = s.length
        while (i < n) {
            val c = s[i]
            when (c) {
                '{' -> {
                    tuang()
                    tumpuk.add(k.salin())
                    awalKelompok = true
                    i++
                    continue
                }
                '}' -> {
                    tuang()
                    k = if (tumpuk.isNotEmpty()) tumpuk.removeAt(tumpuk.size - 1) else KeadaanRtf(false, 1)
                    lewatiUnicode = 0
                    i++
                }
                '\\' -> {
                    i++
                    if (i >= n) break
                    val d = s[i]
                    if (d == '\'') {
                        val hex = if (i + 2 < n) s.substring(i + 1, i + 3) else ""
                        i += 3
                        if (lewatiUnicode > 0) {
                            lewatiUnicode--
                        } else if (!k.lewat) hex.toIntOrNull(16)?.let { tertunda.write(it) }
                        awalKelompok = false
                        continue
                    }
                    if (d == '*') {
                        k.lewat = true
                        i++
                        continue
                    }
                    if (!d.isLetter()) {
                        tuang()
                        if (!k.lewat) when (d) {
                            '\\', '{', '}' -> keluar.append(d)
                            '~' -> keluar.append(' ')
                            '_' -> keluar.append('-')
                            '\n', '\r' -> keluar.append('\n')
                        }
                        i++
                        awalKelompok = false
                        continue
                    }
                    val awal = i
                    while (i < n && s[i].isLetter() && s[i].code < 128) i++
                    val kata = s.substring(awal, i)
                    var param: Int? = null
                    val pAwal = i
                    if (i < n && (s[i] == '-' || s[i].isDigit())) {
                        i++
                        while (i < n && s[i].isDigit()) i++
                        param = s.substring(pAwal, i).toIntOrNull()
                    }
                    if (i < n && s[i] == ' ') i++
                    tuang()
                    if (awalKelompok && kata in TUJUAN_LEWAT) k.lewat = true
                    awalKelompok = false
                    if (k.lewat) continue
                    when (kata) {
                        "par", "line", "sect", "page", "row" -> keluar.append('\n')
                        "tab", "cell" -> keluar.append(' ')
                        "u" -> if (param != null) {
                            keluar.append((if (param < 0) param + 65536 else param).toChar())
                            lewatiUnicode = k.uc
                        }
                        "uc" -> k.uc = param ?: 1
                        "ansicpg" -> if (param != null) cs = charset("windows-$param", cp1252)
                        "emdash" -> keluar.append('—')
                        "endash" -> keluar.append('–')
                        "lquote", "rquote" -> keluar.append('\'')
                        "ldblquote", "rdblquote" -> keluar.append('"')
                        "bullet" -> keluar.append('•')
                    }
                }
                '\r', '\n' -> i++
                else -> {
                    awalKelompok = false
                    if (lewatiUnicode > 0) {
                        lewatiUnicode--
                    } else if (!k.lewat) {
                        tuang()
                        keluar.append(c)
                    }
                    i++
                }
            }
        }
        tuang()
        return keluar.toString()
    }

    // ---------- FB2 ----------

    fun fb2KeIsi(b: ByteArray): Isi {
        val kepala = String(b, 0, minOf(300, b.size), Charsets.ISO_8859_1)
        val enc = Regex("encoding\\s*=\\s*[\"']([^\"']+)[\"']").find(kepala)?.groupValues?.get(1)
        val teks = if (enc != null && !enc.equals("utf-8", true)) String(b, charset(enc, Charsets.UTF_8)) else Logika.dekodeTeks(b)
        var s = Regex("<binary\\b.*?</binary>", OPSI).replace(teks, " ")
        s = Regex("<description\\b.*?</description>", OPSI).replace(s, " ")
        s = Regex("<title\\b[^>]*>(.*?)</title>", OPSI).replace(s) { m ->
            "<h2>" + Regex("<[^>]*>").replace(m.groupValues[1], " ") + "</h2>"
        }
        s = Regex("<(empty-line|v|subtitle|text-author)\\b[^>]*/?>", RegexOption.IGNORE_CASE).replace(s, "<br>")
        return Logika.htmlKeIsi(s)
    }

    // ---------- MOBI dan AZW tanpa DRM ----------

    private fun u16(b: ByteArray, o: Int) = ((b[o].toInt() and 0xFF) shl 8) or (b[o + 1].toInt() and 0xFF)
    private fun u32(b: ByteArray, o: Int) = (u16(b, o) shl 16) or u16(b, o + 2)

    fun palmdoc(d: ByteArray): ByteArray {
        val keluar = ArrayList<Byte>(d.size * 2)
        var i = 0
        while (i < d.size) {
            val c = d[i++].toInt() and 0xFF
            when {
                c in 1..8 -> {
                    var k = 0
                    while (k < c && i < d.size) {
                        keluar.add(d[i++])
                        k++
                    }
                }
                c < 0x80 -> keluar.add(c.toByte())
                c >= 0xC0 -> {
                    keluar.add(' '.code.toByte())
                    keluar.add((c xor 0x80).toByte())
                }
                else -> if (i < d.size) {
                    val m = ((c shl 8) or (d[i++].toInt() and 0xFF)) and 0x3FFF
                    val jarak = m shr 3
                    val panjang = (m and 7) + 3
                    if (jarak in 1..keluar.size) {
                        for (k in 0 until panjang) keluar.add(keluar[keluar.size - jarak])
                    }
                }
            }
        }
        return keluar.toByteArray()
    }

    private fun ukuranEkor(d: ByteArray, flags: Int): Int {
        var ukuran = 0
        var f = flags shr 1
        while (f != 0) {
            if (f and 1 != 0) {
                var nilai = 0
                var geser = 0
                var p = d.size - ukuran - 1
                var k = 0
                while (k < 4 && p >= 0) {
                    val v = d[p].toInt() and 0xFF
                    nilai = nilai or ((v and 0x7F) shl geser)
                    geser += 7
                    p--
                    k++
                    if (v and 0x80 != 0) break
                }
                ukuran += nilai
            }
            f = f shr 1
        }
        if (flags and 1 != 0) {
            val p = d.size - ukuran - 1
            if (p >= 0) ukuran += (d[p].toInt() and 3) + 1
        }
        return ukuran.coerceIn(0, d.size)
    }

    fun mobiKeIsi(b: ByteArray): Isi {
        if (b.size < 80) throw IllegalArgumentException("Berkas MOBI rusak.")
        val jenis = String(b, 60, 8, Charsets.ISO_8859_1)
        if (jenis != "BOOKMOBI" && jenis != "TEXtREAd") throw IllegalArgumentException("Berkas ini bukan MOBI yang bisa dibaca.")
        val n = u16(b, 76)
        if (n < 2 || 78 + n * 8 > b.size) throw IllegalArgumentException("Berkas MOBI rusak.")
        val awal = IntArray(n) { u32(b, 78 + it * 8) }
        fun rekaman(i: Int): ByteArray {
            val a = awal[i].coerceIn(0, b.size)
            val z = (if (i + 1 < n) awal[i + 1] else b.size).coerceIn(a, b.size)
            return b.copyOfRange(a, z)
        }
        val r0 = rekaman(0)
        val kompresi = u16(r0, 0)
        val jumlah = u16(r0, 8)
        val enkripsi = u16(r0, 12)
        if (enkripsi != 0) throw IllegalArgumentException("DRM")
        if (kompresi != 1 && kompresi != 2) throw IllegalArgumentException("Pemadatan MOBI jenis ini belum didukung.")
        var utf8 = false
        var flagEkor = 0
        if (r0.size >= 36 && String(r0, 16, 4, Charsets.ISO_8859_1) == "MOBI") {
            val panjang = u32(r0, 20)
            utf8 = u32(r0, 28) == 65001
            if (panjang >= 0xE4 && r0.size >= 0xF4) flagEkor = u16(r0, 0xF2)
        }
        val semua = ByteArrayOutputStream()
        for (i in 1..minOf(jumlah, n - 1)) {
            var d = rekaman(i)
            val ekor = ukuranEkor(d, flagEkor)
            if (ekor > 0) d = d.copyOfRange(0, d.size - ekor)
            semua.write(if (kompresi == 2) palmdoc(d) else d)
        }
        val teks = String(semua.toByteArray(), if (utf8) Charsets.UTF_8 else cp1252)
        return if (teks.contains('<')) Logika.htmlKeIsi(teks) else Logika.teksKeIsi(teks)
    }

    // ---------- DOC (Word 97-2003) ----------

    private fun le16(b: ByteArray, o: Int) = if (o + 1 < b.size && o >= 0) (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) else 0
    private fun le32(b: ByteArray, o: Int) = if (o + 3 < b.size && o >= 0) le16(b, o) or (le16(b, o + 2) shl 16) else -1

    private class EntriCfb(val nama: String, val jenis: Int, val mulai: Int, val ukuran: Long)

    fun docKeTeks(b: ByteArray): String = try {
        val t = docStruktur(b)
        if (t.isBlank()) docKasar(b) else t
    } catch (e: Exception) {
        docKasar(b)
    }

    private fun docStruktur(b: ByteArray): String {
        val tanda = byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte())
        for (k in 0 until 8) if (b[k] != tanda[k]) throw IllegalArgumentException("bukan DOC")
        val ukSektor = 1 shl le16(b, 30)
        val ukMini = 1 shl le16(b, 32)
        val dirMulai = le32(b, 48)
        val batasMini = le32(b, 56).toLong() and 0xFFFFFFFFL
        val miniFatMulai = le32(b, 60)
        val jumlahMiniFat = le32(b, 64)
        var difat = le32(b, 68)
        val jumlahDifat = le32(b, 72)
        fun ofs(s: Int) = (s + 1).toLong() * ukSektor
        val sektorFat = ArrayList<Int>()
        for (k in 0 until 109) {
            val v = le32(b, 76 + 4 * k)
            if (v >= 0) sektorFat.add(v)
        }
        var putaran = 0
        while (difat >= 0 && putaran++ < jumlahDifat.coerceAtLeast(0) && putaran < 10000) {
            val o = ofs(difat).toInt()
            for (k in 0 until ukSektor / 4 - 1) {
                val v = le32(b, o + 4 * k)
                if (v >= 0) sektorFat.add(v)
            }
            difat = le32(b, o + ukSektor - 4)
        }
        val perSektor = ukSektor / 4
        val fat = IntArray(sektorFat.size * perSektor)
        sektorFat.forEachIndexed { idx, s ->
            val o = ofs(s).toInt()
            for (k in 0 until perSektor) fat[idx * perSektor + k] = le32(b, o + 4 * k)
        }
        fun aliran(mulai: Int, ukuran: Long): ByteArray {
            val out = ByteArrayOutputStream()
            var s = mulai
            var jaga = 0
            while (s >= 0 && s < fat.size && jaga++ <= fat.size && out.size() < ukuran) {
                val o = ofs(s)
                if (o >= b.size) break
                out.write(b, o.toInt(), minOf(ukSektor.toLong(), b.size - o).toInt())
                s = fat[s]
            }
            val h = out.toByteArray()
            return if (h.size > ukuran) h.copyOf(ukuran.toInt()) else h
        }
        val dir = aliran(dirMulai, Long.MAX_VALUE)
        val entri = ArrayList<EntriCfb>()
        var p = 0
        while (p + 128 <= dir.size) {
            val pjg = le16(dir, p + 64)
            val nama = if (pjg in 2..64) String(dir, p, pjg - 2, Charsets.UTF_16LE) else ""
            entri.add(EntriCfb(nama, dir[p + 66].toInt(), le32(dir, p + 116), le32(dir, p + 120).toLong() and 0xFFFFFFFFL))
            p += 128
        }
        val akar = entri.firstOrNull { it.jenis == 5 } ?: throw IllegalArgumentException("akar")
        val miniAliran = aliran(akar.mulai, akar.ukuran)
        val miniFatB = aliran(miniFatMulai, jumlahMiniFat.coerceAtLeast(0).toLong() * ukSektor)
        val miniFat = IntArray(miniFatB.size / 4) { le32(miniFatB, it * 4) }
        fun baca(nama: String): ByteArray? {
            val e = entri.firstOrNull { it.nama == nama && it.jenis == 2 } ?: return null
            if (e.ukuran >= batasMini) return aliran(e.mulai, e.ukuran)
            val out = ByteArrayOutputStream()
            var s = e.mulai
            var jaga = 0
            while (s >= 0 && s < miniFat.size && jaga++ <= miniFat.size && out.size() < e.ukuran) {
                val o = s * ukMini
                if (o >= miniAliran.size) break
                out.write(miniAliran, o, minOf(ukMini, miniAliran.size - o))
                s = miniFat[s]
            }
            val h = out.toByteArray()
            return if (h.size > e.ukuran) h.copyOf(e.ukuran.toInt()) else h
        }
        val wd = baca("WordDocument") ?: throw IllegalArgumentException("WordDocument")
        val tabel1 = (le16(wd, 0x0A) and 0x0200) != 0
        val tabel = baca(if (tabel1) "1Table" else "0Table") ?: throw IllegalArgumentException("Table")
        val ccpText = le32(wd, 0x4C)
        val fcClx = le32(wd, 0x01A2)
        val lcbClx = le32(wd, 0x01A6)
        val hasil = StringBuilder()
        var q = fcClx
        val akhir = fcClx + lcbClx
        while (q in 0 until akhir && q < tabel.size) {
            val t = tabel[q].toInt()
            if (t == 1) {
                q += 3 + le16(tabel, q + 1)
            } else if (t == 2) {
                val lcb = le32(tabel, q + 1)
                val plc = q + 5
                val jumlah = (lcb - 4) / 12
                val cp = IntArray(jumlah + 1) { le32(tabel, plc + 4 * it) }
                val pcd = plc + 4 * (jumlah + 1)
                for (k in 0 until jumlah) {
                    val mentah = le32(tabel, pcd + 8 * k + 2)
                    val padat = (mentah and 0x40000000) != 0
                    val fc = mentah and 0x3FFFFFFF
                    val pj = cp[k + 1] - cp[k]
                    if (pj <= 0) continue
                    if (padat) {
                        val a = fc / 2
                        if (a in 0 until wd.size) hasil.append(String(wd, a, minOf(pj, wd.size - a), cp1252))
                    } else {
                        if (fc in 0 until wd.size) hasil.append(String(wd, fc, minOf(pj * 2, wd.size - fc), Charsets.UTF_16LE))
                    }
                }
                break
            } else break
        }
        val teks = if (ccpText in 1 until hasil.length) hasil.substring(0, ccpText) else hasil.toString()
        return bersihkanDoc(teks)
    }

    // Kode khusus Word: bidang (field) diambil hasilnya saja, tanda sel dan paragraf menjadi pemisah.
    fun bersihkanDoc(t: String): String {
        val o = StringBuilder()
        val tumpuk = ArrayList<Boolean>()
        for (c in t) {
            when (c) {
                '\u0013' -> tumpuk.add(true)
                '\u0014' -> if (tumpuk.isNotEmpty()) tumpuk[tumpuk.size - 1] = false
                '\u0015' -> if (tumpuk.isNotEmpty()) tumpuk.removeAt(tumpuk.size - 1)
                else -> {
                    if (tumpuk.any { it }) continue
                    when (c) {
                        '\r', '\u000B', '\u000C' -> o.append('\n')
                        '\u0007' -> o.append(' ')
                        '\u001E' -> o.append('-')
                        '\u001F', '\u0001', '\u0002', '\u0005', '\u0008' -> {}
                        else -> if (c >= ' ' || c == '\t' || c == '\n') o.append(c)
                    }
                }
            }
        }
        return o.toString()
    }

    // Cadangan untuk DOC yang strukturnya tidak terbaca: ambil potongan teks UTF-16 yang wajar.
    fun docKasar(b: ByteArray): String {
        val o = StringBuilder()
        val run = StringBuilder()
        var i = 0
        while (i + 1 < b.size) {
            val c = ((b[i].toInt() and 0xFF) or ((b[i + 1].toInt() and 0xFF) shl 8)).toChar()
            if (c == '\r' || c == '\n' || (c >= ' ' && (c.isLetterOrDigit() || c.isWhitespace() || c in ".,;:!?'\"()-–—%/&@#*+=[]")) && c.code != 0xFFFF) {
                run.append(if (c == '\r') '\n' else c)
            } else {
                if (run.count { it.isLetter() } >= 8) o.append(run).append('\n')
                run.setLength(0)
            }
            i += 2
        }
        if (run.count { it.isLetter() } >= 8) o.append(run)
        return o.toString()
    }

    // ---------- PDF: membuang kepala dan kaki halaman yang berulang ----------

    private val rAngka = Regex("\\d+")

    // Hasilnya: semua baris, dan nomor baris awal tiap halaman.
    fun gabungHalaman(halaman: List<List<String>>): Pair<List<String>, IntArray> {
        val n = halaman.size
        fun kunci(s: String) = rAngka.replace(s.trim().lowercase(), "#")
        val hitungAtas = HashMap<String, Int>()
        val hitungBawah = HashMap<String, Int>()
        for (h in halaman) {
            h.firstOrNull()?.let { if (it.length <= 80) hitungAtas[kunci(it)] = (hitungAtas[kunci(it)] ?: 0) + 1 }
            h.lastOrNull()?.let { if (it.length <= 80) hitungBawah[kunci(it)] = (hitungBawah[kunci(it)] ?: 0) + 1 }
        }
        val batas = maxOf(3, n * 3 / 10)
        val hasil = ArrayList<String>()
        val awal = IntArray(n)
        for ((idx, h) in halaman.withIndex()) {
            awal[idx] = hasil.size
            var a = 0
            var z = h.size
            if (n >= 4 && z > 0 && (hitungAtas[kunci(h[0])] ?: 0) >= batas) a = 1
            if (n >= 4 && z > a && (hitungBawah[kunci(h[z - 1])] ?: 0) >= batas) z--
            for (k in a until z) hasil.add(h[k])
        }
        return hasil to awal
    }

    // ---------- Rapikan Tulisan ----------

    private val rHiasan = Regex("^[\\s\\-=_*~•·.#+<>|/\\\\─━═—–]{3,}$")
    private val rNomorHalaman = Regex(
        "^[-–—\\s]*\\d{1,4}[-–—\\s]*$|^(halaman|hal\\.?|page|p\\.|página|pagina|sayfa|صفحة)\\s*\\d+(\\s*(dari|of|de|/)\\s*\\d+)?$|^\\d{1,4}\\s*/\\s*\\d{1,4}$",
        RegexOption.IGNORE_CASE
    )
    private val rButir = Regex("^[•●○▪■□◦‣➢➤►✓✔\\-–—*]\\s+")
    private val rUlangTanda = Regex("([!?,;:])\\1+")
    private val rTitikBanyak = Regex("\\.{4,}")
    private val rTakTampak = Regex("[\\u200B\\u200C\\u200D\\u2060\\uFEFF\\u00AD]")
    private val rBentukArab = Regex("[\\uFB50-\\uFDFF\\uFE70-\\uFEFF\\uFB00-\\uFB06]+")
    private val AKHIR_KALIMAT = ".!?:;\"”’)]»؟。！？…'"

    // ---------- Gabung Pintar: tulisan Latin dari PDF, tulisan Arab dari AI ----------

    private fun jenisKata(k: String): Int {
        // 1 = Arab, 2 = Latin atau aksara lain, 0 = netral (angka, tanda baca)
        var arab = false
        var lain = false
        for (c in k) {
            val kode = c.code
            // Harakat dan tanda Arab lain dihitung Arab walau bukan huruf.
            if (kode in 0x0610..0x061A || kode in 0x064B..0x065F || kode == 0x0670 || kode in 0x06D6..0x06ED) {
                arab = true
                continue
            }
            if (!c.isLetter()) continue
            if (Character.UnicodeScript.of(kode) == Character.UnicodeScript.ARABIC) arab = true else lain = true
        }
        return if (lain) 2 else if (arab) 1 else 0
    }

    private fun hurufArab(c: Char): Boolean {
        val kode = c.code
        if (kode in 0x0610..0x061A || kode in 0x064B..0x065F || kode == 0x0670 || kode in 0x06D6..0x06ED) return true
        return c.isLetter() && Character.UnicodeScript.of(kode) == Character.UnicodeScript.ARABIC
    }

    private fun pisahAksara(k: String): List<String> {
        val adaArab = k.any { hurufArab(it) }
        val adaLain = k.any { it.isLetter() && !hurufArab(it) }
        if (!adaArab || !adaLain) return listOf(k)
        val hasil = ArrayList<String>()
        val sb = StringBuilder()
        var jenis = 0
        for (c in k) {
            val j = if (hurufArab(c)) 1 else if (c.isLetter()) 2 else 0
            if (j != 0 && jenis != 0 && j != jenis && sb.isNotEmpty()) {
                hasil.add(sb.toString())
                sb.setLength(0)
            }
            if (j != 0) jenis = j
            sb.append(c)
        }
        if (sb.isNotEmpty()) hasil.add(sb.toString())
        return hasil
    }

    // Tanda pengatur arah tulisan yang tidak terlihat; dibuang saat menggabung.
    private val rArahTulis = Regex("[\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069]")

    private class Potong(val kata: List<String>, val runtun: List<IntRange>)

    // Memecah teks menjadi kata (baris baru dihitung sebagai kata "\n") dan menandai runtun tulisan Arab.
    private fun potongKata(baris: List<String>): Potong {
        val kata = ArrayList<String>()
        for ((i, b) in baris.withIndex()) {
            if (i > 0) kata.add("\n")
            // Kata yang menempel lintas aksara (misalnya "ﷺditanya" dari PDF) dipisah menjadi bagian Arab dan bukan Arab.
            b.replace(rArahTulis, "").split(Regex("[ \t]+")).filter { it.isNotEmpty() }.forEach { k -> pisahAksara(k).forEach { kata.add(it) } }
        }
        val runtun = ArrayList<IntRange>()
        var i = 0
        while (i < kata.size) {
            if (jenisKata(kata[i]) != 1) {
                i++
                continue
            }
            val awal = i
            var akhir = i
            var j = i + 1
            while (j < kata.size) {
                val jn = if (kata[j] == "\n") 0 else jenisKata(kata[j])
                if (jn == 2) break
                if (jn == 1) akhir = j
                j++
            }
            runtun.add(awal..akhir)
            i = akhir + 1
        }
        return Potong(kata, runtun)
    }

    fun hurufLatin(baris: List<String>): Int = baris.sumOf { b -> b.count { it.isLetter() && Character.UnicodeScript.of(it.code) == Character.UnicodeScript.LATIN } }

    // Mengganti setiap runtun Arab di tulisan asli PDF dengan runtun Arab yang sama urutannya dari hasil AI.
    // Hasil null bila tidak bisa dicocokkan (jumlah runtun berbeda), supaya pemanggil memakai hasil AI seluruhnya.
    fun gabungPintar(asli: List<String>, ai: List<String>): List<String>? {
        if (hurufLatin(asli) < 30) return null
        val a = potongKata(asli)
        val b = potongKata(ai)
        if (a.runtun.isEmpty() || a.runtun.size != b.runtun.size) return null
        val hasil = ArrayList<String>()
        var i = 0
        var r = 0
        while (i < a.kata.size) {
            if (r < a.runtun.size && i == a.runtun[r].first) {
                val ganti = b.runtun[r].map { b.kata[it] }
                hasil.addAll(ganti)
                i = a.runtun[r].last + 1
                r++
            } else {
                hasil.add(a.kata[i])
                i++
            }
        }
        val sb = StringBuilder()
        for (k in hasil) {
            if (k == "\n") sb.append('\n')
            else {
                if (sb.isNotEmpty() && sb.last() != '\n') sb.append(' ')
                sb.append(k)
            }
        }
        return sb.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
    }

    fun normalkan(s: String): String {
        var t = rTakTampak.replace(s, "")
        if (rBentukArab.containsMatchIn(t)) t = rBentukArab.replace(t) { Normalizer.normalize(it.value, Normalizer.Form.NFKC) }
        return t.replace('\u00A0', ' ')
    }

    // Titik penyambung dan nomor halaman di ujung baris daftar isi: "Judul ......- 8 -" menjadi "Judul".
    private val rDaftarIsi = Regex("\\s*(\\.{2,}|…+|_{3,}|·{2,})\\s*[-–—]?\\s*\\d{1,4}\\s*[-–—]?\\s*$|\\s+[-–—]\\s*\\d{1,4}\\s*[-–—]\\s*$")

    fun buangNomorDaftarIsi(s: String): String = rDaftarIsi.replace(s, "").trim()

    // Baris yang hanya berisi tulisan Arab (huruf, harakat, tanda baca Arab), tanpa huruf Latin.
    fun barisArab(s: String): Boolean {
        var arab = 0
        for (c in s) {
            val sc = Character.UnicodeScript.of(c.code)
            if (sc == Character.UnicodeScript.LATIN && c.isLetter()) return false
            if (sc == Character.UnicodeScript.ARABIC) arab++
            else if (c.isLetter()) return false
        }
        return arab > 0 || (s.isNotBlank() && s.all { it.isWhitespace() || Character.getType(it) == Character.NON_SPACING_MARK.toInt() })
    }

    private val rHarakatGanda = Regex("([\\u064B-\\u0652\\u0670])\\1")

    // Tulisan Arab yang tersimpan rusak di PDF: banyak kata satu huruf, kata yang diawali harakat, atau harakat ganda.
    fun arabRusak(s: String): Boolean {
        val kata = s.split(Regex("\\s+")).filter { k -> k.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.ARABIC || Character.getType(it) == Character.NON_SPACING_MARK.toInt() } }
        if (kata.isEmpty()) return false
        val buruk = kata.count { k ->
            val huruf = k.count { it.isLetter() }
            Character.getType(k[0]) == Character.NON_SPACING_MARK.toInt() || (huruf <= 1 && k.filter { it.isLetter() } != "و")
        }
        val ganda = rHarakatGanda.findAll(s).count()
        if (kata.size == 1) return buruk == 1 || ganda > 0
        return buruk * 10 >= kata.size * 3 || ganda >= 2
    }

    fun rapikanIsi(isi: Isi, sambung: Boolean): Isi {
        val babLama = isi.bab.associateBy { it.baris }
        val panjang = isi.baris.map { it.length }.filter { it >= 20 }.sorted()
        val median = if (panjang.isEmpty()) 60 else panjang[panjang.size / 2]
        val baris = ArrayList<String>()
        val bab = ArrayList<Bab>()
        var barisBabTerakhir = -1
        for ((i, mentah) in isi.baris.withIndex()) {
            var s = normalkan(mentah).trim()
            val judul = babLama[i]
            s = buangNomorDaftarIsi(s)
            if (judul == null) {
                if (rHiasan.matches(s) || rNomorHalaman.matches(s)) continue
                s = rButir.replace(s, "")
                if (s.none { it.isLetterOrDigit() } && !barisArab(s)) continue
            }
            s = rUlangTanda.replace(s, "$1")
            s = rTitikBanyak.replace(s, "...")
            s = s.replace(Regex("\\s+"), " ").trim()
            if (s.isEmpty()) continue
            if (judul != null) {
                bab.add(Bab(baris.size, judul.judul))
                barisBabTerakhir = baris.size
                baris.add(s)
                continue
            }
            // Potongan tulisan Arab yang tercerai-berai digabung kembali menjadi satu baris.
            if (baris.isNotEmpty() && barisBabTerakhir != baris.size - 1 && barisArab(s) && barisArab(baris[baris.size - 1])) {
                baris[baris.size - 1] = baris[baris.size - 1] + " " + s
                continue
            }
            if (sambung && baris.isNotEmpty() && barisBabTerakhir != baris.size - 1) {
                val sebelum = baris[baris.size - 1]
                val akhir = sebelum.last()
                val awalHuruf = s.firstOrNull { it.isLetter() }
                val mulaiKecil = s[0].isLetter() && s[0].isLowerCase()
                val tanpaHuruf = awalHuruf != null && !awalHuruf.isUpperCase() && !awalHuruf.isLowerCase()
                if (akhir == '-' && sebelum.length >= 2 && sebelum[sebelum.length - 2].isLetter() && mulaiKecil) {
                    baris[baris.size - 1] = sebelum.dropLast(1) + s
                    continue
                }
                if (akhir !in AKHIR_KALIMAT && (mulaiKecil || (tanpaHuruf && sebelum.length >= median * 3 / 4))) {
                    baris[baris.size - 1] = "$sebelum $s"
                    continue
                }
            }
            baris.add(s)
        }
        return Isi(baris, if (bab.isEmpty() && isi.bab.isEmpty()) Logika.deteksiBab(baris) else bab)
    }

    // ---------- membersihkan teks sebelum dibacakan suara ----------
    // tingkat 0 = apa adanya, 1 = sebagian (bawaan), 2 = tanpa tanda baca.

    private val rTautan = Regex("(https?://|www\\.)\\S+", RegexOption.IGNORE_CASE)
    private val rSurel = Regex("\\b[\\w.+-]+@[\\w-]+\\.[\\w.]+\\b")
    private val rCatatanKaki = Regex("\\[\\d+(\\s*[,–-]\\s*\\d+)*\\]")
    private val rHiasanSuara = Regex("[=_*~#|<>•·▪■□●○◦‣★☆✓✔✗✘→←↑↓⇒⇐➢➤►©®™¶﴾﴿۝۞{}\\[\\]]+")
    private val rGarisMiring = Regex("(?<!\\d)/|/(?!\\d)|\\\\")
    private val rKutip = Regex("[\"“”„‟«»()]|(?<![\\p{L}])['‘’]|['‘’](?![\\p{L}])")
    private val rStripPemisah = Regex("(^|\\s)[-–—]+(\\s|$)|-{2,}")
    private val rUlangSuara = Regex("([!?.,;:؟،])\\1+")
    private val rEmoji = Regex("[\\p{So}\\x{FE0F}\\x{FE0E}\\x{200D}\\x{20E3}\\x{1F3FB}-\\x{1F3FF}]")
    private val rSisaTanda = Regex("[^\\p{L}\\p{M}\\p{N}\\s.,!?;:'’%$€£¥₹\\-؟،؛]")

    fun bersihSuara(t: String, tingkat: Int, kataTautan: String, lewatiEmoji: Boolean, tautanPendek: Boolean = true): String {
        if (tingkat <= 0) return t
        var s = t
        if (tautanPendek) {
            s = rTautan.replace(s, " $kataTautan ")
            s = rSurel.replace(s) { it.value.replace("@", " at ").replace(".", " dot ") }
        }
        s = rCatatanKaki.replace(s, " ")
        if (lewatiEmoji) s = rEmoji.replace(s, " ")
        s = rHiasanSuara.replace(s, " ")
        s = rGarisMiring.replace(s, " ")
        s = rKutip.replace(s, " ")
        s = rStripPemisah.replace(s, ", ")
        s = rUlangSuara.replace(s, "$1")
        if (tingkat >= 2) s = rSisaTanda.replace(s, " ")
        s = s.replace(Regex("\\s+([,.!?;:])"), "$1").replace(Regex("(^[,\\s]+)|([,\\s]+$)"), "").replace(Regex("\\s+"), " ")
        return s.trim()
    }

    // ---------- memecah teks menurut aksara ----------

    class Potongan(val aksara: String, val teks: String)

    fun aksara(cp: Int): String? = when (Character.UnicodeScript.of(cp)) {
        Character.UnicodeScript.COMMON, Character.UnicodeScript.INHERITED, Character.UnicodeScript.UNKNOWN -> null
        Character.UnicodeScript.LATIN -> "latn"
        Character.UnicodeScript.ARABIC -> "arab"
        Character.UnicodeScript.HEBREW -> "he"
        Character.UnicodeScript.CYRILLIC -> "cyrl"
        Character.UnicodeScript.GREEK -> "el"
        Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA, Character.UnicodeScript.BOPOMOFO -> "cjk"
        Character.UnicodeScript.HANGUL -> "ko"
        Character.UnicodeScript.THAI -> "th"
        Character.UnicodeScript.DEVANAGARI -> "deva"
        Character.UnicodeScript.BENGALI -> "bn"
        Character.UnicodeScript.TAMIL -> "ta"
        Character.UnicodeScript.TELUGU -> "te"
        Character.UnicodeScript.GUJARATI -> "gu"
        Character.UnicodeScript.GURMUKHI -> "pa"
        Character.UnicodeScript.KANNADA -> "kn"
        Character.UnicodeScript.MALAYALAM -> "ml"
        Character.UnicodeScript.ARMENIAN -> "hy"
        Character.UnicodeScript.GEORGIAN -> "ka"
        Character.UnicodeScript.ETHIOPIC -> "am"
        Character.UnicodeScript.KHMER -> "km"
        Character.UnicodeScript.LAO -> "lo"
        Character.UnicodeScript.MYANMAR -> "my"
        Character.UnicodeScript.SINHALA -> "si"
        else -> "latn"
    }

    fun pecahAksara(t: String): List<Potongan> {
        val h = ArrayList<Potongan>()
        val sb = StringBuilder()
        var kini: String? = null
        var i = 0
        while (i < t.length) {
            val cp = t.codePointAt(i)
            val a = aksara(cp)
            if (a != null && kini != null && a != kini) {
                // Tanda kurung, petik, dan spasi di ujung ikut ke potongan berikutnya bila tidak berhuruf.
                h.add(Potongan(kini, sb.toString()))
                sb.setLength(0)
            }
            if (a != null) kini = a
            sb.appendCodePoint(cp)
            i += Character.charCount(cp)
        }
        if (sb.isNotEmpty()) {
            if (kini == null && h.isNotEmpty()) {
                val akhir = h.removeAt(h.size - 1)
                h.add(Potongan(akhir.aksara, akhir.teks + sb))
            } else h.add(Potongan(kini ?: "latn", sb.toString()))
        }
        return h.filter { p -> p.teks.any { it.isLetterOrDigit() } || h.size == 1 }
    }

    // Bahasa bawaan untuk aksara yang hanya dipakai satu bahasa besar.
    fun bahasaAksara(a: String, teks: String): String? = when (a) {
        "arab" -> "ar"
        "cyrl" -> "ru"
        "cjk" -> if (teks.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HIRAGANA || Character.UnicodeScript.of(it.code) == Character.UnicodeScript.KATAKANA }) "ja" else "zh"
        "deva" -> "hi"
        "latn" -> null
        else -> a
    }

    private val rKalimat = Regex("(?<=[.!?。！？؟])\\s+")

    fun pecahKalimat(t: String): List<String> = t.split(rKalimat).filter { it.isNotBlank() }

    // ---------- urutan nama berkas yang alami (2 sebelum 10) ----------

    private val rPotongAngka = Regex("\\d+|\\D+")

    val urutAlami: Comparator<String> = Comparator { a, b ->
        val x = rPotongAngka.findAll(a.lowercase()).map { it.value }.toList()
        val y = rPotongAngka.findAll(b.lowercase()).map { it.value }.toList()
        for (i in 0 until minOf(x.size, y.size)) {
            val p = x[i]
            val q = y[i]
            val hasil = if (p[0].isDigit() && q[0].isDigit()) {
                val u = p.trimStart('0')
                val v = q.trimStart('0')
                if (u.length != v.length) u.length - v.length else u.compareTo(v)
            } else p.compareTo(q)
            if (hasil != 0) return@Comparator hasil
        }
        x.size - y.size
    }

    // ---------- menemukan kembali posisi bila susunan baris berubah ----------

    fun cuplikan(s: String): String = s.replace(Regex("\\s+"), " ").trim().take(40)

    fun relokasi(baris: List<String>, pos: Int, cup: String): Int {
        if (baris.isEmpty()) return 0
        val p = pos.coerceIn(0, baris.size - 1)
        if (cup.length < 8) return p
        if (baris[p].contains(cup)) return p
        val pendek = cup.take(20)
        for (d in 1 until baris.size) {
            val a = p - d
            val z = p + d
            if (a < 0 && z >= baris.size) break
            if (a >= 0 && baris[a].contains(pendek)) return a
            if (z < baris.size && baris[z].contains(pendek)) return z
        }
        return p
    }

    // ---------- membagi teks menjadi bagian per bahasa ----------

    class Bagian(val bahasa: String, val teks: String)

    private val KELUARGA_ARAB = setOf("ar", "ur", "fa", "ps", "ku", "sd", "ug")
    private val KELUARGA_KIRIL = setOf("ru", "uk", "bg", "sr", "be", "mk", "kk", "ky", "tg", "mn")
    private val KELUARGA_DEWA = setOf("hi", "mr", "ne", "sa")

    fun normalBahasa(kode: String?, bawaan: String): String? {
        if (kode == null || kode == "und" || kode == "") return null
        if (kode.endsWith("-Latn")) return bawaan
        val k = kode.substringBefore('-').lowercase().let { if (it == "in") "id" else if (it == "iw") "he" else it }
        if (bawaan == "id" && (k == "ms" || k == "jv" || k == "su")) return "id"
        if (bawaan == "ms" && k == "id") return "ms"
        return k
    }

    fun segmenkan(t: String, bawaan: String, kenali: (String) -> String?): List<Bagian> {
        val hasil = ArrayList<Bagian>()
        fun tambah(b: String, s: String) {
            if (s.isBlank()) return
            if (hasil.isNotEmpty() && hasil[hasil.size - 1].bahasa == b) {
                val a = hasil.removeAt(hasil.size - 1)
                hasil.add(Bagian(b, a.teks + (if (a.teks.endsWith(" ")) "" else " ") + s.trim()))
            } else hasil.add(Bagian(b, s.trim()))
        }
        for (p in pecahAksara(t)) {
            val huruf = p.teks.count { it.isLetter() }
            when (p.aksara) {
                "latn" -> {
                    var sebelum = bawaan
                    for (k in pecahKalimat(p.teks)) {
                        val b = if (k.count { it.isLetter() } >= 18) normalBahasa(kenali(k), bawaan) ?: sebelum else sebelum
                        sebelum = b
                        tambah(b, k)
                    }
                }
                "arab", "cyrl", "deva" -> {
                    val tetap = bahasaAksara(p.aksara, p.teks)!!
                    val kel = if (p.aksara == "arab") KELUARGA_ARAB else if (p.aksara == "cyrl") KELUARGA_KIRIL else KELUARGA_DEWA
                    val b = if (huruf >= 12) normalBahasa(kenali(p.teks), tetap)?.takeIf { it in kel } ?: tetap else tetap
                    tambah(b, p.teks)
                }
                else -> tambah(bahasaAksara(p.aksara, p.teks) ?: bawaan, p.teks)
            }
        }
        return hasil
    }
}
