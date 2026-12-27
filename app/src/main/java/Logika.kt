package com.bangjoni.pembacaebook

import java.util.Locale

import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.zip.ZipInputStream

// Bagian ini murni Kotlin tanpa Android, supaya bisa diuji otomatis setiap kali APK dibuat.

data class Bab(val baris: Int, val judul: String)
class Isi(val baris: List<String>, val bab: List<Bab>)
data class Temuan(val baris: Int, val cuplikan: String)

object Logika {
    // Ikon (emoji dan simbol) tetap tampil di layar, tapi dibuang dari teks yang dibacakan pembaca layar.
    private val polaIkon = Regex("[\\p{So}\\x{FE0F}\\x{FE0E}\\x{200D}\\x{20E3}]")
    private val polaSpasi = Regex("[ \\t]+")

    fun tanpaIkon(s: String): String =
        s.replace(polaIkon, "").split('\n').joinToString("\n") { it.replace(polaSpasi, " ").trim() }.trim()

    fun potong(t: String, n: Int): String = if (t.length <= n) t else t.substring(0, n).trimEnd()

    fun persen(pos: Int, total: Int): Int =
        if (total <= 1) 100 else ((pos.toLong() * 100) / (total - 1)).toInt().coerceIn(0, 100)

    // ---------- membaca teks dengan berbagai pengodean ----------

    fun dekodeTeks(b: ByteArray): String {
        if (b.size >= 3 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte() && b[2] == 0xBF.toByte())
            return String(b, 3, b.size - 3, Charsets.UTF_8)
        if (b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte())
            return String(b, 2, b.size - 2, Charsets.UTF_16LE)
        if (b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte())
            return String(b, 2, b.size - 2, Charsets.UTF_16BE)
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(b)).toString()
        } catch (e: CharacterCodingException) {
            val cs = try { Charset.forName("windows-1252") } catch (x: Exception) { Charsets.ISO_8859_1 }
            String(b, cs)
        }
    }

    fun pecahBaris(t: String): List<String> =
        t.split('\n').map { it.replace('\r', ' ').replace('\u00A0', ' ').replace(polaSpasi, " ").trim() }.filter { it.isNotEmpty() }

    fun teksKeIsi(t: String): Isi {
        val b = pecahBaris(t)
        return Isi(b, deteksiBab(b))
    }

    // ---------- daftar isi otomatis ----------

    private val babNomor = Regex("^(bab|chapter|bagian|pasal|juz|part|jilid)\\s+([0-9]+|[ivxlcdm]+)\\b.*", RegexOption.IGNORE_CASE)
    private val babSurah = Regex("^(surah|surat)\\s+\\S.{0,40}$", RegexOption.IGNORE_CASE)
    private val babKata = Regex("^(prolog|prologue|epilog|epilogue|pendahuluan|penutup|kata pengantar|daftar pustaka|lampiran|mukadimah|muqaddimah)\\W*$", RegexOption.IGNORE_CASE)

    fun deteksiBab(b: List<String>): List<Bab> {
        val h = ArrayList<Bab>()
        b.forEachIndexed { i, s ->
            if (s.length <= 90 && (babNomor.matches(s) || babSurah.matches(s) || babKata.matches(s))) h.add(Bab(i, potong(s, 80)))
        }
        return h
    }

    // ---------- HTML dan EPUB ----------

    private val ENTITAS = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ",
        "mdash" to "—", "ndash" to "–", "hellip" to "...", "lsquo" to "'", "rsquo" to "'",
        "ldquo" to "\"", "rdquo" to "\"", "laquo" to "«", "raquo" to "»", "copy" to "©",
        "reg" to "®", "deg" to "°", "middot" to "·", "bull" to "•", "shy" to "", "zwnj" to "", "zwj" to ""
    )
    private val polaEntitas = Regex("&(#[xX][0-9a-fA-F]+|#[0-9]+|[a-zA-Z]+);")

    private fun kodeKeTeks(c: Int): String = if (c > 0 && Character.isValidCodePoint(c)) String(Character.toChars(c)) else ""

    fun dekodeEntitas(s: String): String {
        if (!s.contains('&')) return s
        return polaEntitas.replace(s) { m ->
            val k = m.groupValues[1]
            when {
                k.startsWith("#x") || k.startsWith("#X") -> k.substring(2).toIntOrNull(16)?.let { kodeKeTeks(it) } ?: m.value
                k.startsWith("#") -> k.substring(1).toIntOrNull()?.let { kodeKeTeks(it) } ?: m.value
                else -> ENTITAS[k] ?: ENTITAS[k.lowercase()] ?: m.value
            }
        }
    }

    private val OPSI = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    private val rKomentar = Regex("<!--.*?-->", OPSI)
    private val rBuang = Regex("<(head|script|style|svg|title)\\b.*?</\\1\\s*>", OPSI)
    private val rJudul = Regex("<h([1-6])\\b[^>]*>(.*?)</h\\1\\s*>", OPSI)
    private val rPutus = Regex("<br\\b[^>]*>|</?(p|div|li|tr|td|th|section|article|blockquote|ul|ol|table|pre|dd|dt|header|footer|aside|figure|figcaption|hr)\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val rTag = Regex("<[^>]*>")
    private val rBarisSumber = Regex("[\\r\\n\\t]+")
    private val rSpasiSemua = Regex("\\s+")
    private const val TANDA = '\u0001'

    fun htmlKeBaris(html: String, keluar: MutableList<String>, bab: MutableList<Bab>) {
        var s = rBarisSumber.replace(html, " ")
        s = rKomentar.replace(s, " ")
        s = rBuang.replace(s, " ")
        s = rJudul.replace(s) { m ->
            val tingkat = m.groupValues[1].toInt()
            "\n" + (if (tingkat <= 3) TANDA.toString() else "") + m.groupValues[2] + "\n"
        }
        s = rPutus.replace(s, "\n")
        s = rTag.replace(s, "")
        s = dekodeEntitas(s)
        for (mentah in s.split('\n')) {
            var t = mentah.replace('\u00A0', ' ').replace(rSpasiSemua, " ").trim()
            var judul = false
            if (t.startsWith(TANDA)) {
                judul = true
                t = t.substring(1).trim()
            }
            t = t.replace(TANDA.toString(), "")
            if (t.isEmpty()) continue
            if (judul) bab.add(Bab(keluar.size, potong(t, 80)))
            keluar.add(t)
        }
    }

    fun htmlKeIsi(html: String): Isi {
        val k = ArrayList<String>()
        val b = ArrayList<Bab>()
        htmlKeBaris(html, k, b)
        return Isi(k, if (b.isEmpty()) deteksiBab(k) else b)
    }

    private fun atribut(tag: String, nama: String): String? =
        Regex("(?:^|\\s)" + nama + "\\s*=\\s*[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE).find(tag)?.groupValues?.get(1)

    fun rapikanJalur(p: String): String {
        val hasil = ArrayList<String>()
        for (bag in p.split('/')) {
            when (bag) {
                "", "." -> {}
                ".." -> if (hasil.isNotEmpty()) hasil.removeAt(hasil.size - 1)
                else -> hasil.add(bag)
            }
        }
        return hasil.joinToString("/")
    }

    private fun urlDekode(s: String): String = try {
        java.net.URLDecoder.decode(s.replace("+", "%2B"), "UTF-8")
    } catch (e: Exception) {
        s
    }

    private fun apakahHtml(n: String): Boolean {
        val j = jenis(n)
        return j == "html" || j == "htm" || j == "xhtml" || j == "xml"
    }

    fun epubKeIsi(b: ByteArray): Isi {
        val semua = zipAmbil(b) { n -> n.endsWith(".opf", true) || n.endsWith(".xml", true) || apakahHtml(n) }
        val container = semua["META-INF/container.xml"]?.let { String(it, Charsets.UTF_8) }
        val jalurOpf = container?.let { c -> Regex("<rootfile\\s[^>]*>", RegexOption.IGNORE_CASE).find(c)?.value?.let { atribut(it, "full-path") } }
            ?: semua.keys.firstOrNull { it.endsWith(".opf", true) }
        val opf = jalurOpf?.let { semua[it] }?.let { String(it, Charsets.UTF_8) }
        val dasar = jalurOpf?.substringBeforeLast('/', "")?.let { if (it == "") "" else "$it/" } ?: ""
        val urutan = ArrayList<String>()
        if (opf != null) {
            val manifest = HashMap<String, String>()
            Regex("<item\\s[^>]*>", RegexOption.IGNORE_CASE).findAll(opf).forEach { m ->
                val id = atribut(m.value, "id")
                val href = atribut(m.value, "href")
                if (id != null && href != null) manifest[id] = href
            }
            Regex("<itemref\\s[^>]*>", RegexOption.IGNORE_CASE).findAll(opf).forEach { m ->
                val href = atribut(m.value, "idref")?.let { manifest[it] }
                if (href != null) {
                    val j = rapikanJalur(dasar + urlDekode(href.substringBefore('#')))
                    if (!urutan.contains(j)) urutan.add(j)
                }
            }
        }
        if (urutan.none { semua.containsKey(it) }) {
            urutan.clear()
            urutan.addAll(semua.keys.filter { apakahHtml(it) && jenis(it) != "xml" }.sorted())
        }
        val baris = ArrayList<String>()
        val bab = ArrayList<Bab>()
        for (j in urutan) {
            val d = semua[j] ?: continue
            val awal = baris.size
            val babAwal = bab.size
            htmlKeBaris(dekodeTeks(d), baris, bab)
            if (bab.size == babAwal && baris.size > awal) bab.add(Bab(awal, potong(baris[awal], 80)))
        }
        return Isi(baris, bab)
    }

    // ---------- DOCX ----------

    private val rParagraf = Regex("<w:p(?:\\s[^>]*)?>.*?</w:p>", RegexOption.DOT_MATCHES_ALL)
    private val rPotongan = Regex("<w:t(?:\\s[^>]*)?>(.*?)</w:t>|<w:tab\\s*/>|<w:br\\b[^>]*/>|<w:cr\\s*/>", RegexOption.DOT_MATCHES_ALL)
    private val rGaya = Regex("<w:pStyle\\s+w:val=\"([^\"]+)\"")
    private val rGayaJudul = Regex("heading|judul|title|kepala", RegexOption.IGNORE_CASE)

    fun docxKeIsi(xml: String): Isi {
        val baris = ArrayList<String>()
        val bab = ArrayList<Bab>()
        for (p in rParagraf.findAll(xml)) {
            val gaya = rGaya.find(p.value)?.groupValues?.get(1) ?: ""
            val sb = StringBuilder()
            for (m in rPotongan.findAll(p.value)) {
                val v = m.value
                when {
                    v.startsWith("<w:tab") -> sb.append(' ')
                    v.startsWith("<w:br") || v.startsWith("<w:cr") -> sb.append('\n')
                    else -> sb.append(dekodeEntitas(m.groupValues[1]))
                }
            }
            val bagian = pecahBaris(sb.toString())
            if (bagian.isEmpty()) continue
            if (gaya != "" && rGayaJudul.containsMatchIn(gaya)) bab.add(Bab(baris.size, potong(bagian[0], 80)))
            baris.addAll(bagian)
        }
        return Isi(baris, if (bab.isEmpty()) deteksiBab(baris) else bab)
    }

    // ---------- Markdown ----------

    private val rMdJudul = Regex("^(#{1,6})\\s+(.*?)\\s*#*$")
    private val rMdGambar = Regex("!\\[([^\\]]*)\\]\\([^)]*\\)")
    private val rMdTautan = Regex("\\[([^\\]]+)\\]\\([^)]*\\)")
    private val rMdDaftar = Regex("^([-*+]|>+)\\s+")

    fun mdKeIsi(t: String): Isi {
        val baris = ArrayList<String>()
        val bab = ArrayList<Bab>()
        for (mentah in pecahBaris(t)) {
            var s = mentah
            if (s.startsWith("```") || Regex("^[-*_=]{3,}$").matches(s)) continue
            val j = rMdJudul.find(s)
            var judul = false
            if (j != null) {
                s = j.groupValues[2]
                judul = j.groupValues[1].length <= 3
            }
            s = rMdDaftar.replace(s, "")
            s = rMdGambar.replace(s) { it.groupValues[1] }
            s = rMdTautan.replace(s) { it.groupValues[1] }
            s = s.replace("**", "").replace("__", "").replace("`", "").trim()
            if (s.isEmpty()) continue
            if (judul) bab.add(Bab(baris.size, potong(s, 80)))
            baris.add(s)
        }
        return Isi(baris, if (bab.isEmpty()) deteksiBab(baris) else bab)
    }

    // ---------- ZIP ----------

    fun zipAmbil(b: ByteArray, pilih: (String) -> Boolean): Map<String, ByteArray> {
        val h = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(b)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (!e.isDirectory && pilih(e.name)) h[e.name] = z.readBytes()
            }
        }
        return h
    }

    fun zipDaftar(b: ByteArray): List<String> {
        val h = ArrayList<String>()
        ZipInputStream(ByteArrayInputStream(b)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (!e.isDirectory) h.add(e.name)
            }
        }
        return h
    }

    // ---------- jenis berkas ----------

    val JENIS_BUKU = setOf(
        "txt", "text", "docx", "doc", "odt", "rtf", "pdf", "epub", "fb2", "mobi", "azw", "azw3", "prc",
        "html", "htm", "xhtml", "md", "markdown"
    )
    val JENIS_BELUM = setOf("kfx", "djvu", "pages", "wps")

    fun jenis(nama: String): String = nama.substringAfterLast('/').substringAfterLast('.', "").lowercase()

    fun dariByte(nama: String, b: ByteArray): Isi = when (jenis(nama)) {
        "docx" -> {
            val x = zipAmbil(b) { it == "word/document.xml" }["word/document.xml"]
                ?: throw IllegalArgumentException("Isi berkas DOCX tidak ditemukan.")
            docxKeIsi(String(x, Charsets.UTF_8))
        }
        "epub" -> epubKeIsi(b)
        "odt" -> {
            val x = zipAmbil(b) { it == "content.xml" }["content.xml"]
                ?: throw IllegalArgumentException("Isi berkas ODT tidak ditemukan.")
            Format.odtKeIsi(String(x, Charsets.UTF_8))
        }
        "rtf" -> teksKeIsi(Format.rtfKeTeks(b))
        "fb2" -> Format.fb2KeIsi(b)
        "mobi", "azw", "azw3", "prc" -> Format.mobiKeIsi(b)
        "doc" -> if (b.size > 8 && b[0] == 0xD0.toByte()) teksKeIsi(Format.docKeTeks(b))
            else if (b.size > 4 && String(b, 0, 5, Charsets.ISO_8859_1) == "{\\rtf") teksKeIsi(Format.rtfKeTeks(b))
            else teksKeIsi(dekodeTeks(b))
        "html", "htm", "xhtml" -> htmlKeIsi(dekodeTeks(b))
        "md", "markdown" -> mdKeIsi(dekodeTeks(b))
        else -> teksKeIsi(dekodeTeks(b))
    }

    // ---------- pencarian ----------

    fun cari(baris: List<String>, kata: String, batas: Int = 1000): List<Temuan> {
        val k = kata.trim()
        if (k.length < 2) return emptyList()
        val h = ArrayList<Temuan>()
        for (i in baris.indices) {
            val s = baris[i]
            val p = s.indexOf(k, ignoreCase = true)
            if (p >= 0) {
                h.add(Temuan(i, cuplikan(s, p, k.length)))
                if (h.size >= batas) break
            }
        }
        return h
    }

    fun cuplikan(s: String, p: Int, n: Int): String {
        val a = maxOf(0, p - 50)
        val z = minOf(s.length, p + n + 70)
        return s.substring(a, z).trim()
    }

    // ---------- kamus singkatan untuk suara ----------

    const val KAMUS_BAWAAN = "yg=yang\ndgn=dengan\ndg=dengan\nutk=untuk\ntdk=tidak\ngak=tidak\nkrn=karena\nkarna=karena\nsdh=sudah\nblm=belum\n" +
        "dll=dan lain-lain\ndsb=dan sebagainya\ndst=dan seterusnya\nspt=seperti\njg=juga\nsbg=sebagai\ntsb=tersebut\n" +
        "kpd=kepada\nthd=terhadap\nbhw=bahwa\norg=orang\nhrs=harus\nbbrp=beberapa\nsblm=sebelum\nssdh=sesudah\nstlh=setelah\n" +
        "SAW=shallallahu alaihi wasallam\nSWT=subhanahu wa ta'ala\nAS=alaihissalam"

    fun bacaKamus(t: String): List<Pair<String, String>> = t.split('\n').mapNotNull { b ->
        val i = b.indexOf('=')
        if (i <= 0) null else {
            val s = b.substring(0, i).trim()
            val g = b.substring(i + 1).trim()
            if (s == "") null else s to g
        }
    }

    // Singkatan huruf kecil cocok juga bila huruf pertamanya besar (Yg), tapi tidak bila semuanya besar.
    // Singkatan yang memuat huruf besar (SAW) hanya cocok persis, supaya kata Inggris "saw" tidak ikut.
    class Aturan(val pola: Regex, val ganti: String, val kecil: Boolean)

    fun siapkanKamus(k: List<Pair<String, String>>): List<Aturan> = k.map { (s, g) ->
        val kecil = s == s.lowercase() && s[0].isLetter()
        val inti = if (kecil) "[" + s[0] + s[0].uppercaseChar() + "]" + (if (s.length > 1) Regex.escape(s.substring(1)) else "")
        else Regex.escape(s)
        val depan = if (s.first().isLetterOrDigit()) "(?<![\\p{L}\\p{N}])" else ""
        val belakang = if (s.last().isLetterOrDigit()) "(?![\\p{L}\\p{N}])" else ""
        Aturan(Regex(depan + inti + belakang), g, kecil && g.isNotEmpty())
    }

    fun terapkanKamus(t: String, k: List<Aturan>): String {
        var s = t
        for (a in k) s = a.pola.replace(s) { m ->
            if (a.kecil && m.value[0].isUpperCase()) a.ganti.replaceFirstChar { it.uppercaseChar() } else a.ganti
        }
        return s
    }

    // Mesin suara punya batas panjang teks sekali ucap, jadi paragraf panjang dipotong di batas kalimat.
    fun potongUcapan(t: String, maks: Int = 3000): List<String> {
        if (t.length <= maks) return listOf(t)
        val h = ArrayList<String>()
        var sisa = t
        while (sisa.length > maks) {
            val jendela = sisa.substring(0, maks)
            var cut = -1
            for (tanda in listOf(". ", "! ", "? ", "; ", ", ", " ")) {
                val p = jendela.lastIndexOf(tanda)
                if (p >= maks / 2) {
                    cut = p + tanda.length
                    break
                }
            }
            if (cut <= 0) cut = maks
            h.add(sisa.substring(0, cut).trim())
            sisa = sisa.substring(cut)
        }
        if (sisa.isNotBlank()) h.add(sisa.trim())
        return h.filter { it.isNotEmpty() }
    }

    // "50%" berarti persen, angka biasa berarti nomor baris (mulai dari 1).
    fun tafsirLompat(masukan: String, total: Int): Int? {
        val s = masukan.trim().replace(" ", "")
        if (s.isEmpty() || total <= 0) return null
        return if (s.endsWith("%")) {
            val p = s.dropLast(1).replace(',', '.').toDoubleOrNull() ?: return null
            ((p.coerceIn(0.0, 100.0) / 100.0) * (total - 1)).toInt()
        } else {
            val n = s.toIntOrNull() ?: return null
            (n - 1).coerceIn(0, total - 1)
        }
    }

    // "10-50" menjadi baris 10 sampai 50 (dihitung dari 1).
    // Membaca masukan nomor halaman seperti "5", "3-7", atau "1, 4, 9-10". Hasil mulai dari 0.
    fun tafsirHalaman(masukan: String, total: Int): List<Int> {
        val hasil = LinkedHashSet<Int>()
        for (bag in masukan.split(',', ';', ' ').map { it.trim() }.filter { it != "" }) {
            val ab = bag.split('-', '–', 's', 'S').filter { it != "" }
            val a = ab.getOrNull(0)?.toIntOrNull() ?: continue
            val z = if (ab.size >= 2) ab[1].toIntOrNull() ?: continue else a
            for (x in minOf(a, z)..maxOf(a, z)) if (x in 1..total) hasil.add(x - 1)
        }
        return hasil.sorted()
    }

    fun tafsirRentang(masukan: String, total: Int): IntRange? {
        val bag = masukan.replace(" ", "").split('-', 's', 'S').filter { it != "" }
        if (bag.size != 2) return null
        val a = bag[0].toIntOrNull() ?: return null
        val z = bag[1].toIntOrNull() ?: return null
        if (a < 1 || z < a || a > total) return null
        return (a - 1)..(minOf(z, total) - 1)
    }

    fun babPada(bab: List<Bab>, pos: Int): Bab? = bab.lastOrNull { it.baris <= pos }

    fun akhirBab(bab: List<Bab>, pos: Int, total: Int): Int =
        (bab.firstOrNull { it.baris > pos }?.baris ?: total) - 1

    // Berkas teks tampilan: satu baris kunci=nilai, baris berawalan # diabaikan, \n menjadi baris baru.
    fun bacaPeta(isi: String): Map<String, String> {
        val h = LinkedHashMap<String, String>()
        for (b in isi.split('\n')) {
            val s = b.trimEnd('\r')
            if (s.isBlank() || s.trimStart().startsWith("#")) continue
            val i = s.indexOf('=')
            if (i <= 0) continue
            h[s.substring(0, i).trim()] = s.substring(i + 1).trim().replace("\\n", "\n")
        }
        return h
    }

    // Berkas biner (bukan teks): banyak byte nol di awal berkas.
    fun biner(b: ByteArray): Boolean {
        val n = minOf(b.size, 4096)
        if (n == 0) return false
        var nol = 0
        for (i in 0 until n) if (b[i].toInt() == 0) nol++
        return nol * 100 > n
    }
}

// ---------- Kamera: arah, uang ----------

data class Kotak(val kiri: Int, val atas: Int, val kanan: Int, val bawah: Int)

object Kamera2 {
    // Arahan untuk pengguna: kosong, kiri, kanan, atas, bawah (tulisan terpotong di sisi itu), jauh (angkat HP), dekat (dekatkan HP), pas.
    fun arah(kotak: List<Kotak>, lebar: Int, tinggi: Int): String {
        if (kotak.isEmpty() || lebar <= 0 || tinggi <= 0) return "kosong"
        val l = kotak.minOf { it.kiri }
        val t = kotak.minOf { it.atas }
        val r = kotak.maxOf { it.kanan }
        val b = kotak.maxOf { it.bawah }
        val tx = lebar * 0.03
        val ty = tinggi * 0.03
        val kiri = l <= tx
        val kanan = r >= lebar - tx
        val atas = t <= ty
        val bawah = b >= tinggi - ty
        if ((kiri && kanan) || (atas && bawah)) return "jauh"
        if (kiri) return "kiri"
        if (kanan) return "kanan"
        if (atas) return "atas"
        if (bawah) return "bawah"
        val luas = (r - l).toDouble() * (b - t) / (lebar.toDouble() * tinggi)
        if (luas < 0.2) return "dekat"
        return "pas"
    }

    private val kataUang = listOf(
        "SERATUS RIBU" to 100000, "LIMA PULUH RIBU" to 50000, "DUA PULUH RIBU" to 20000, "SEPULUH RIBU" to 10000,
        "LIMA RIBU" to 5000, "DUA RIBU" to 2000, "SATU RIBU" to 1000, "SERIBU" to 1000,
        "LIMA RATUS RUPIAH" to 500, "DUA RATUS RUPIAH" to 200, "SERATUS RUPIAH" to 100
    )
    private val rAngkaKertas = Regex("(?<![0-9.,])(100[.,]?000|50[.,]?000|20[.,]?000|10[.,]?000|5[.,]?000|2[.,]?000|1[.,]?000)(?![0-9])")
    private val rAngkaLogam = Regex("(?<![0-9.,])(500|200|100)(?![0-9.,])")

    // Nominal uang Rupiah dari tulisan yang terbaca kamera, atau null bila belum yakin.
    fun nominal(teks: String): Int? {
        if (asing(teks)) return null
        var u = teks.uppercase().replace('\n', ' ').replace(Regex("\\s+"), " ")
        val skor = HashMap<Int, Int>()
        for ((k, n) in kataUang) {
            while (u.contains(k)) {
                skor[n] = (skor[n] ?: 0) + 3
                u = u.replaceFirst(k, " ")
            }
        }
        for (m in rAngkaKertas.findAll(u)) {
            val n = m.value.replace(".", "").replace(",", "").toInt()
            skor[n] = (skor[n] ?: 0) + 2
        }
        if (u.contains("RUPIAH") || u.contains("BANK INDONESIA")) {
            for (m in rAngkaLogam.findAll(u)) {
                val n = m.value.toInt()
                skor[n] = (skor[n] ?: 0) + 2
            }
        }
        val terbaik = skor.maxByOrNull { it.value } ?: return null
        return if (terbaik.value >= 2) terbaik.key else null
    }

    // Jawaban AI seperti "IDR 100000" atau "USD 0.25" menjadi pasangan (kode mata uang, nilai).
    fun uangDariAi(s: String): Pair<String, Double>? {
        val m = Regex("\\b([A-Z]{3})\\s*([0-9][0-9.,]*)").find(s.uppercase()) ?: return null
        val kode = m.groupValues[1]
        try {
            java.util.Currency.getInstance(kode)
        } catch (e: Exception) {
            return null
        }
        val a = m.groupValues[2].trimEnd('.', ',')
        // Satu atau dua angka di belakang tanda terakhir berarti pecahan (0.25); selain itu tanda ribuan (100.000).
        val nilai = if (Regex("^[0-9]+[.,][0-9]{1,2}$").matches(a)) a.replace(',', '.').toDoubleOrNull()
        else a.replace(".", "").replace(",", "").toDoubleOrNull()
        if (nilai == null || nilai <= 0) return null
        return kode to nilai
    }

    // Kalimat uang untuk diucapkan: "seratus ribu rupiah", "seratus Dolar Amerika Serikat", "0,25 Euro".
    fun kalimatUang(nilai: Double, kode: String, bahasa: String): String {
        val lokal = if (bahasa == "id") Locale("id", "ID") else Locale(bahasa)
        val bulat = nilai == Math.floor(nilai)
        val angka = if (bahasa == "id" && bulat && nilai < 1e15) terbilang(nilai.toLong())
        else java.text.NumberFormat.getNumberInstance(lokal).apply { maximumFractionDigits = 2 }.format(nilai)
        val nama = when {
            kode == "IDR" && bahasa == "id" -> "rupiah"
            kode == "IDR" -> "rupiah"
            else -> try {
                java.util.Currency.getInstance(kode).getDisplayName(lokal)
            } catch (e: Exception) {
                kode
            }
        }
        return "$angka $nama"
    }

    // Tulisan mata uang asing yang terbaca di HP: jangan dianggap Rupiah.
    private val kataAsing = listOf("DOLLAR", "DOLAR", "EURO", "YEN", "RINGGIT", "RIYAL", "RIAL", "POUND", "BAHT", "PESO", "RUPEE", "DIRHAM",
        "FRANC", "YUAN", "CENTS", "BANK NEGARA", "FEDERAL RESERVE", "SINGAPORE", "SAUDI", "NIPPON GINKO", "BANK OF ", "BANGKO SENTRAL")
    fun asing(teks: String): Boolean {
        val u = teks.uppercase()
        if (u.contains("RUPIAH") || u.contains("BANK INDONESIA")) return false
        return kataAsing.any { u.contains(it) } || teks.contains('円') || teks.contains('元') || teks.contains('€') || teks.contains('$')
    }

    // Apakah hasil baca HP perlu dibantu AI: tulisan terlalu sedikit, banyak tanda aneh, atau banyak potongan kata pendek
    // (tanda tulisan Arab atau halaman yang tidak terbaca baik oleh HP).
    fun perluAi(teks: String): Boolean {
        val huruf = teks.count { it.isLetter() }
        if (huruf < 40) return true
        val bukanSpasi = teks.count { !it.isWhitespace() }
        val aneh = teks.count { !it.isLetterOrDigit() && !it.isWhitespace() && it !in ".,;:!?'\"()-–—/%&" }
        if (bukanSpasi > 0 && aneh.toDouble() / bukanSpasi > 0.08) return true
        val kata = teks.split(Regex("\\s+")).filter { w -> w.any { it.isLetter() } }
        if (kata.isEmpty()) return true
        val pendek = kata.count { w -> w.count { it.isLetter() } <= 2 }
        if (pendek.toDouble() / kata.size > 0.4) return true
        val campur = kata.count { w -> w.any { it.isLetter() } && w.count { !it.isLetter() && it !in ".,;:!?'\"()-" } > 0 }
        return campur.toDouble() / kata.size > 0.25
    }

    // Pengaman hasil AI: bila HP sudah membaca halaman dengan baik tetapi isi AI sama sekali lain, hasil AI tidak dipakai.
    // Tulisan yang tersusun seperti tabel atau daftar harga: banyak baris pendek dan banyak angka.
    fun miripTabel(baris: List<String>): Boolean {
        if (baris.size < 4) return false
        val pendek = baris.count { it.trim().length <= 25 }
        val angka = baris.count { b -> b.any { it.isDigit() } }
        return pendek * 2 >= baris.size && angka * 10 >= baris.size * 3
    }

    // Untuk papan, label, dan tabel: AI menambah kata penyusun (misalnya nama kolom), jadi yang diperiksa adalah
    // berapa banyak kata yang terbaca HP juga ada di jawaban AI.
    fun aiMasukAkalTulisan(hp: String, ai: String): Boolean {
        val latinHp = hp.count { it in 'a'..'z' || it in 'A'..'Z' }
        if (latinHp < 40 || perluAi(hp)) return true
        val kh = hp.lowercase().split(Regex("\\W+")).filter { it.length > 2 }.toSet()
        val ka = ai.lowercase().split(Regex("\\W+")).filter { it.length > 2 }.toSet()
        if (kh.isEmpty()) return true
        return kh.intersect(ka).size.toDouble() / kh.size >= 0.35
    }

    fun aiMasukAkal(hp: String, ai: String): Boolean {
        val latinHp = hp.count { it in 'a'..'z' || it in 'A'..'Z' }
        if (latinHp < 100 || perluAi(hp)) return true
        val latinAi = ai.lines().filter { b -> b.count { it in 'a'..'z' || it in 'A'..'Z' } > b.length / 2 && !b.startsWith("[GAMBAR") }.joinToString(" ")
        if (latinAi.isBlank()) return true
        return mirip(hp, latinAi) >= 0.25
    }

    private val satuan = listOf("", "satu", "dua", "tiga", "empat", "lima", "enam", "tujuh", "delapan", "sembilan", "sepuluh", "sebelas")

    // Angka menjadi kata bahasa Indonesia: 250000 -> "dua ratus lima puluh ribu".
    fun terbilang(n: Long): String {
        if (n < 0) return "minus " + terbilang(-n)
        return when {
            n < 12 -> satuan[n.toInt()]
            n < 20 -> terbilang(n - 10) + " belas"
            n < 100 -> (terbilang(n / 10) + " puluh " + terbilang(n % 10)).trim()
            n < 200 -> ("seratus " + terbilang(n - 100)).trim()
            n < 1000 -> (terbilang(n / 100) + " ratus " + terbilang(n % 100)).trim()
            n < 2000 -> ("seribu " + terbilang(n - 1000)).trim()
            n < 1_000_000 -> (terbilang(n / 1000) + " ribu " + terbilang(n % 1000)).trim()
            n < 1_000_000_000 -> (terbilang(n / 1_000_000) + " juta " + terbilang(n % 1_000_000)).trim()
            else -> (terbilang(n / 1_000_000_000) + " miliar " + terbilang(n % 1_000_000_000)).trim()
        }.replace(Regex("\\s+"), " ")
    }

    // Seberapa mirip dua tulisan (0 sampai 1), untuk Baca Langsung supaya tulisan yang sama tidak diulang.
    fun mirip(a: String, b: String): Double {
        val ka = a.lowercase().split(Regex("\\W+")).filter { it.length > 1 }.toSet()
        val kb = b.lowercase().split(Regex("\\W+")).filter { it.length > 1 }.toSet()
        if (ka.isEmpty() && kb.isEmpty()) return 1.0
        if (ka.isEmpty() || kb.isEmpty()) return 0.0
        return ka.intersect(kb).size.toDouble() / ka.union(kb).size
    }
}

// Penilai halaman untuk foto otomatis: foto hanya diambil bila seluruh halaman masuk bingkai,
// tulisannya cukup banyak, halaman sudah berganti dari foto terakhir, dan HP sudah diam beberapa saat.
class PenilaiHalaman(private val lamaDiam: Long = 1500L) {
    // Hasil penilaian satu bingkai: "kosong", "kiri", "kanan", "atas", "bawah", "jauh", "dekat",
    // "sedikit" (tulisan terlalu sedikit), "ganti_halaman" (halaman ini sudah difoto), "bergerak", "pas" (tahan), "potret".
    class Hasil(val kode: String, val huruf: Int)

    var tulisanTerakhirDifoto = ""
    private val jumlahHurufHalaman = ArrayList<Int>()
    private var kotakSebelum: Kotak? = null
    private var diamSejak = 0L

    fun hurufDalam(teks: String) = teks.count { it.isLetter() }

    // Batas minimal huruf: 40, atau separuh dari jumlah huruf biasa di halaman-halaman sebelumnya.
    fun minimalHuruf(): Int {
        if (jumlahHurufHalaman.isEmpty()) return 40
        val urut = jumlahHurufHalaman.sorted()
        return maxOf(40, urut[urut.size / 2] / 2)
    }

    fun nilai(kotak: List<Kotak>, lebar: Int, tinggi: Int, teks: String, kini: Long): Hasil {
        val huruf = hurufDalam(teks)
        val arah = Kamera2.arah(kotak, lebar, tinggi)
        fun ulang(kode: String): Hasil {
            kotakSebelum = null
            diamSejak = 0L
            return Hasil(kode, huruf)
        }
        if (arah != "pas") return ulang(arah)
        if (huruf < minimalHuruf()) return ulang("sedikit")
        if (tulisanTerakhirDifoto.isNotEmpty() && Kamera2.mirip(teks, tulisanTerakhirDifoto) >= 0.5) return ulang("ganti_halaman")
        val k = Kotak(kotak.minOf { it.kiri }, kotak.minOf { it.atas }, kotak.maxOf { it.kanan }, kotak.maxOf { it.bawah })
        val s = kotakSebelum
        kotakSebelum = k
        // Bergerak bila tepi kumpulan tulisan bergeser lebih dari 4% ukuran bingkai.
        val geser = if (s == null) 1.0 else maxOf(
            kotlin.math.abs(k.kiri - s.kiri).toDouble() / lebar, kotlin.math.abs(k.kanan - s.kanan).toDouble() / lebar,
            kotlin.math.abs(k.atas - s.atas).toDouble() / tinggi, kotlin.math.abs(k.bawah - s.bawah).toDouble() / tinggi
        )
        if (s == null || geser > 0.04) {
            diamSejak = kini
            return Hasil(if (s == null) "pas" else "bergerak", huruf)
        }
        return if (kini - diamSejak >= lamaDiam) Hasil("potret", huruf) else Hasil("pas", huruf)
    }

    // Pemeriksaan setelah memotret: foto dianggap bagus bila tulisan tidak terpotong di tepi dan jumlah hurufnya wajar.
    fun fotoBagus(kotak: List<Kotak>, lebar: Int, tinggi: Int, teks: String): Boolean {
        val arah = Kamera2.arah(kotak, lebar, tinggi)
        if (arah in setOf("kiri", "kanan", "atas", "bawah", "jauh")) return false
        return hurufDalam(teks) >= minimalHuruf()
    }

    fun catatHalaman(teks: String) {
        tulisanTerakhirDifoto = teks
        val h = hurufDalam(teks)
        if (h > 0) jumlahHurufHalaman.add(h)
    }

    fun lupakanFotoTerakhir() {
        tulisanTerakhirDifoto = ""
        kotakSebelum = null
        diamSejak = 0L
    }
}

// ---------- Jelaskan Sekitar: warna, terang, letak, perubahan pemandangan (tanpa Android, bisa diuji) ----------

object Sekitar2 {
    // Nama warna satu titik (kunci teks warna.*).
    fun namaWarna(r: Int, g: Int, b: Int): String {
        val maks = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val v = maks / 255.0
        val s = if (maks == 0) 0.0 else (maks - min).toDouble() / maks
        if (v < 0.16) return "hitam"
        if (s < 0.14 || (s < 0.22 && v < 0.35)) return when {
            v > 0.86 -> "putih"
            v > 0.62 -> "abu_muda"
            v > 0.36 -> "abu"
            else -> "abu_tua"
        }
        val d = (maks - min).toDouble()
        var h = when (maks) {
            r -> 60 * (((g - b) / d) % 6)
            g -> 60 * ((b - r) / d + 2)
            else -> 60 * ((r - g) / d + 4)
        }
        if (h < 0) h += 360
        return when {
            h < 14 || h >= 345 -> when {
                v < 0.45 -> if (s > 0.5) "merah_tua" else "cokelat_tua"
                s < 0.45 && v > 0.7 -> "merah_muda"
                else -> "merah"
            }
            h < 45 -> when {
                s < 0.4 && v > 0.72 -> "krem"
                v < 0.4 -> "cokelat_tua"
                v < 0.68 -> "cokelat"
                h < 30 -> "oranye"
                else -> if (s < 0.6) "cokelat_muda" else "oranye"
            }
            h < 70 -> when {
                v < 0.5 -> "cokelat"
                s < 0.4 && v > 0.75 -> "krem"
                s < 0.55 -> "kuning_muda"
                else -> "kuning"
            }
            h < 160 -> when {
                v < 0.4 -> "hijau_tua"
                s < 0.4 && v > 0.7 -> "hijau_muda"
                else -> "hijau"
            }
            h < 200 -> "tosca"
            h < 255 -> when {
                v < 0.4 -> "biru_tua"
                s < 0.45 && v > 0.7 -> "biru_muda"
                else -> "biru"
            }
            h < 290 -> if (s < 0.45 && v > 0.7) "ungu_muda" else "ungu"
            else -> if (v > 0.6 && s < 0.7) "merah_muda" else if (v < 0.45) "ungu" else "merah_muda"
        }
    }

    // Warna yang paling banyak di sekumpulan titik (warna ARGB): satu atau dua warna.
    fun warnaTerbanyak(titik: IntArray, belajar: ((Int, Int, Int) -> String?)? = null): List<String> {
        if (titik.isEmpty()) return emptyList()
        val hitung = HashMap<String, Int>()
        for (p in titik) {
            val r = (p shr 16) and 255
            val g = (p shr 8) and 255
            val b = p and 255
            val k = belajar?.invoke(r, g, b) ?: namaWarna(r, g, b)
            hitung[k] = (hitung[k] ?: 0) + 1
        }
        val urut = hitung.entries.sortedByDescending { it.value }
        val hasil = arrayListOf(urut[0].key)
        if (urut.size > 1 && urut[1].value >= titik.size * 0.3) hasil.add(urut[1].key)
        return hasil
    }

    // Kecerahan rata-rata 0..255.
    fun kecerahan(titik: IntArray): Double {
        if (titik.isEmpty()) return 0.0
        var j = 0.0
        for (p in titik) j += 0.299 * ((p shr 16) and 255) + 0.587 * ((p shr 8) and 255) + 0.114 * (p and 255)
        return j / titik.size
    }

    fun terang(k: Double): String = when {
        k < 40 -> "gelap"
        k < 85 -> "redup"
        else -> "terang"
    }

    // Letak sumber cahaya: "kiri", "tengah", "kanan", atau "" bila cahaya rata. titik: lebar x tinggi, berurutan per baris.
    fun cahaya(titik: IntArray, lebar: Int): String {
        if (titik.isEmpty() || lebar < 3) return ""
        val tinggi = titik.size / lebar
        val jumlah = DoubleArray(3)
        val banyak = IntArray(3)
        for (y in 0 until tinggi) for (x in 0 until lebar) {
            val p = titik[y * lebar + x]
            val l = 0.299 * ((p shr 16) and 255) + 0.587 * ((p shr 8) and 255) + 0.114 * (p and 255)
            val i = minOf(2, x * 3 / lebar)
            jumlah[i] += l
            banyak[i]++
        }
        val rata = (0..2).map { if (banyak[it] == 0) 0.0 else jumlah[it] / banyak[it] }
        val semua = rata.average()
        val i = rata.indices.maxByOrNull { rata[it] } ?: return ""
        return if (rata[i] > 200 && rata[i] > semua * 1.35) listOf("kiri", "tengah", "kanan")[i] else ""
    }

    // Letak benda dari kotaknya: kiri/tengah/kanan dan dekat/jauh.
    fun letak(kotak: Kotak, lebar: Int, tinggi: Int): Pair<String, String> {
        val cx = (kotak.kiri + kotak.kanan) / 2.0 / lebar
        val sisi = if (cx < 0.36) "kiri" else if (cx > 0.64) "kanan" else "tengah"
        val luas = (kotak.kanan - kotak.kiri).toDouble() * (kotak.bawah - kotak.atas) / (lebar.toDouble() * tinggi)
        val jarak = if (luas > 0.35) "dekat" else if (luas < 0.04) "jauh" else ""
        return sisi to jarak
    }

    // Seberapa berubah dua gambar kecil hitam-putih (0..255). Dipakai untuk tahu pemandangan berganti dan HP sudah diam.
    fun beda(a: IntArray?, b: IntArray?): Double {
        if (a == null || b == null || a.size != b.size || a.isEmpty()) return 255.0
        var j = 0L
        for (i in a.indices) j += Math.abs(a[i] - b[i])
        return j.toDouble() / a.size
    }

    // Gambar kecil hitam-putih dari titik warna.
    fun abuAbu(titik: IntArray): IntArray = IntArray(titik.size) { i ->
        val p = titik[i]
        ((299 * ((p shr 16) and 255) + 587 * ((p shr 8) and 255) + 114 * (p and 255)) / 1000)
    }
}
