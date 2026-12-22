package com.bangjoni.pembacaebook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class LogikaTest {
    private fun zip(vararg isi: Pair<String, String>): ByteArray {
        val o = ByteArrayOutputStream()
        ZipOutputStream(o).use { z ->
            for ((n, t) in isi) {
                z.putNextEntry(ZipEntry(n))
                z.write(t.toByteArray(Charsets.UTF_8))
                z.closeEntry()
            }
        }
        return o.toByteArray()
    }

    @Test
    fun ikonDibuang() {
        assertEquals("Buka Berkas", Logika.tanpaIkon("📂 Buka Berkas"))
        assertEquals("Jeda", Logika.tanpaIkon("⏸ Jeda"))
        assertEquals("Pengaturan", Logika.tanpaIkon("⚙️ Pengaturan"))
        assertEquals("Lanjutkan\nBuku A", Logika.tanpaIkon("📖 Lanjutkan\nBuku A"))
    }

    @Test
    fun pengodean() {
        assertEquals("halo é", Logika.dekodeTeks("halo é".toByteArray(Charsets.UTF_8)))
        assertEquals("café", Logika.dekodeTeks(byteArrayOf(0x63, 0x61, 0x66, 0xE9.toByte())))
        assertEquals("ab", Logika.dekodeTeks(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte(), 0x61, 0x62)))
        assertEquals("ab", Logika.dekodeTeks(byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x61, 0, 0x62, 0)))
    }

    @Test
    fun teksDanBab() {
        val i = Logika.teksKeIsi("BAB 1 Awal\r\n\r\nIsi pertama.\n  \nBab II Lanjut\nBagian dari kita semua adalah satu.\nPenutup\n")
        assertEquals(listOf("BAB 1 Awal", "Isi pertama.", "Bab II Lanjut", "Bagian dari kita semua adalah satu.", "Penutup"), i.baris)
        assertEquals(listOf(0, 2, 4), i.bab.map { it.baris })
    }

    @Test
    fun html() {
        val i = Logika.htmlKeIsi("<html><head><title>x</title><style>p{}</style></head><body><h1>Judul <b>Satu</b></h1>" +
            "<p>Kalimat\npanjang &amp; rapi&nbsp;sekali.</p><p>Dua<br/>Tiga &#8212; &#x41;</p><h4>Kecil</h4><!-- komentar --></body></html>")
        assertEquals(listOf("Judul Satu", "Kalimat panjang & rapi sekali.", "Dua", "Tiga — A", "Kecil"), i.baris)
        assertEquals(listOf(Bab(0, "Judul Satu")), i.bab)
    }

    @Test
    fun docx() {
        val xml = "<w:document><w:body>" +
            "<w:p><w:pPr><w:pStyle w:val=\"Heading1\"/></w:pPr><w:r><w:t>Bab Pembuka</w:t></w:r></w:p>" +
            "<w:p w:rsidR=\"1\"><w:r><w:t xml:space=\"preserve\">Halo </w:t></w:r><w:r><w:t>dunia &amp; kamu</w:t><w:br/><w:t>baris baru</w:t></w:r></w:p>" +
            "<w:p/><w:p><w:r><w:tab/><w:t>tab</w:t></w:r></w:p></w:body></w:document>"
        val i = Logika.docxKeIsi(xml)
        assertEquals(listOf("Bab Pembuka", "Halo dunia & kamu", "baris baru", "tab"), i.baris)
        assertEquals(listOf(Bab(0, "Bab Pembuka")), i.bab)
        val dari = Logika.dariByte("a.docx", zip("word/document.xml" to xml))
        assertEquals(4, dari.baris.size)
    }

    @Test
    fun epub() {
        val b = zip(
            "mimetype" to "application/epub+zip",
            "META-INF/container.xml" to "<container><rootfiles><rootfile full-path=\"OEBPS/content.opf\" media-type=\"x\"/></rootfiles></container>",
            "OEBPS/content.opf" to "<package><manifest><item id=\"b\" href=\"teks/bab%202.xhtml\" media-type=\"x\"/>" +
                "<item id=\"a\" href=\"teks/bab1.xhtml\" media-type=\"x\"/><item id=\"css\" href=\"s.css\"/></manifest>" +
                "<spine><itemref idref=\"a\"/><itemref idref=\"b\"/></spine></package>",
            "OEBPS/teks/bab1.xhtml" to "<html><body><h2>Satu</h2><p>Isi satu.</p></body></html>",
            "OEBPS/teks/bab 2.xhtml" to "<html><body><p>Tanpa judul di sini.</p><p>Lagi.</p></body></html>"
        )
        val i = Logika.dariByte("buku.epub", b)
        assertEquals(listOf("Satu", "Isi satu.", "Tanpa judul di sini.", "Lagi."), i.baris)
        assertEquals(listOf(Bab(0, "Satu"), Bab(2, "Tanpa judul di sini.")), i.bab)
    }

    @Test
    fun markdown() {
        val i = Logika.mdKeIsi("# Judul Besar #\n\nTeks **tebal** dan [tautan](http://x).\n- butir satu\n---\n#### kecil\n![gambar](a.png)")
        assertEquals(listOf("Judul Besar", "Teks tebal dan tautan.", "butir satu", "kecil", "gambar"), i.baris)
        assertEquals(listOf(Bab(0, "Judul Besar")), i.bab)
    }

    @Test
    fun cari() {
        val h = Logika.cari(listOf("Satu dua", "tiga EMPAT", "empatpuluh"), "empat")
        assertEquals(listOf(1, 2), h.map { it.baris })
        assertTrue(Logika.cari(listOf("a"), "a").isEmpty())
    }

    @Test
    fun kamus() {
        val k = Logika.siapkanKamus(Logika.bacaKamus(Logika.KAMUS_BAWAAN))
        assertEquals("Yang datang dengan dia, tidak.", Logika.terapkanKamus("Yg datang dgn dia, tdk.", k))
        assertEquals("Nabi Muhammad shallallahu alaihi wasallam. I saw it", Logika.terapkanKamus("Nabi Muhammad SAW. I saw it", k))
        assertEquals("YG kuning, ygx", Logika.terapkanKamus("YG kuning, ygx", k))
        assertEquals("buku dan lain-lain.", Logika.terapkanKamus("buku dll.", k))
        val k2 = Logika.siapkanKamus(Logika.bacaKamus("§=pasal\n★="))
        assertEquals("pasal5 bintang", Logika.terapkanKamus("§5 ★bintang", k2).replace("  ", " "))
    }

    @Test
    fun potongUcapan() {
        val t = (1..400).joinToString(" ") { "Kalimat nomor $it." }
        val p = Logika.potongUcapan(t, 1000)
        assertTrue(p.size > 1)
        assertTrue(p.all { it.length <= 1000 })
        assertEquals(t.replace(" ", ""), p.joinToString("").replace(" ", ""))
        assertEquals(listOf("pendek"), Logika.potongUcapan("pendek"))
    }

    @Test
    fun lompatDanRentang() {
        assertEquals(0, Logika.tafsirLompat("1", 100))
        assertEquals(99, Logika.tafsirLompat("500", 100))
        assertEquals(49, Logika.tafsirLompat("50%", 100))
        assertEquals(99, Logika.tafsirLompat("100 %", 100))
        assertNull(Logika.tafsirLompat("abc", 100))
        assertEquals(9..49, Logika.tafsirRentang("10-50", 100))
        assertEquals(9..99, Logika.tafsirRentang("10 sampai 500".replace("ampai", ""), 100))
        assertNull(Logika.tafsirRentang("50-10", 100))
        assertEquals(50, Logika.persen(50, 101))
        assertEquals(4, Logika.akhirBab(listOf(Bab(0, "a"), Bab(5, "b")), 2, 10))
        assertEquals(9, Logika.akhirBab(listOf(Bab(0, "a"), Bab(5, "b")), 6, 10))
    }

    @Test
    fun halamanAi() {
        assertEquals(listOf(4), Logika.tafsirHalaman("5", 10))
        assertEquals(listOf(2, 3, 4, 5, 6), Logika.tafsirHalaman("3-7", 10))
        assertEquals(listOf(0, 3, 8, 9), Logika.tafsirHalaman("1, 4, 9-10", 10))
        assertEquals(emptyList<Int>(), Logika.tafsirHalaman("99", 10))
        assertEquals(listOf(7, 8), Logika.tafsirHalaman("9 s 8", 10))
    }

    @Test
    fun kameraArah() {
        assertEquals("kosong", Kamera2.arah(emptyList(), 1000, 1000))
        assertEquals("kiri", Kamera2.arah(listOf(Kotak(5, 200, 700, 800)), 1000, 1000))
        assertEquals("kanan", Kamera2.arah(listOf(Kotak(100, 200, 995, 800)), 1000, 1000))
        assertEquals("jauh", Kamera2.arah(listOf(Kotak(0, 200, 1000, 800)), 1000, 1000))
        assertEquals("dekat", Kamera2.arah(listOf(Kotak(400, 400, 600, 600)), 1000, 1000))
        assertEquals("pas", Kamera2.arah(listOf(Kotak(100, 100, 900, 900)), 1000, 1000))
    }

    @Test
    fun uang() {
        assertEquals(100000, Kamera2.nominal("BANK INDONESIA\nSERATUS RIBU RUPIAH\n100000"))
        assertEquals(50000, Kamera2.nominal("50000 LIMA PULUH RIBU RUPIAH"))
        assertEquals(20000, Kamera2.nominal("NKRI DUA PULUH RIBU"))
        assertEquals(2000, Kamera2.nominal("DUA RIBU RUPIAH 2000"))
        assertEquals(null, Kamera2.nominal("ABC 123456 buku tulis"))
        assertEquals(500, Kamera2.nominal("BANK INDONESIA 500 RUPIAH"))
        assertEquals("IDR" to 100000.0, Kamera2.uangDariAi("IDR 100,000"))
        assertEquals("IDR" to 1000.0, Kamera2.uangDariAi("IDR 1.000"))
        assertEquals("USD" to 0.25, Kamera2.uangDariAi("USD 0.25"))
        assertEquals("EUR" to 2.5, Kamera2.uangDariAi("eur 2,50"))
        assertEquals("MYR" to 50.0, Kamera2.uangDariAi("MYR 50."))
        assertEquals(null, Kamera2.uangDariAi("NONE"))
        assertEquals(null, Kamera2.uangDariAi("XYZ 100"))
        assertEquals("seratus ribu rupiah", Kamera2.kalimatUang(100000.0, "IDR", "id"))
        assertEquals("seratus " + java.util.Currency.getInstance("USD").getDisplayName(java.util.Locale("id", "ID")), Kamera2.kalimatUang(100.0, "USD", "id"))
        assertTrue(Kamera2.kalimatUang(0.25, "USD", "id").startsWith("0,25 "))
        assertEquals(null, Kamera2.nominal("BANK OF JAPAN 5000 YEN"))
        assertEquals(null, Kamera2.nominal("FEDERAL RESERVE NOTE 20 TWENTY DOLLARS"))
        assertEquals(5000, Kamera2.nominal("BANK INDONESIA LIMA RIBU RUPIAH 5000"))
        assertEquals("dua ratus lima puluh ribu", Kamera2.terbilang(250000))
        assertEquals("seratus ribu", Kamera2.terbilang(100000))
        assertEquals("seribu lima ratus", Kamera2.terbilang(1500))
        assertEquals("sebelas ribu", Kamera2.terbilang(11000))
        assertTrue(Kamera2.mirip("Paracetamol 500 mg", "paracetamol 500 MG") > 0.9)
    }

    @Test
    fun penilaiHalaman() {
        val p = PenilaiHalaman(1500)
        val teks1 = "Bab satu. Para pembaca yang semoga dirahmati Allah, tidak selamanya perjalanan menuju ketaatan mulus."
        val pas = listOf(Kotak(100, 100, 900, 900))
        // Sudut halaman saja: tulisan sedikit, tidak difoto.
        assertEquals("sedikit", p.nilai(pas, 1000, 1000, "Bab satu", 0).kode)
        // Terpotong di tepi: arahan, tidak difoto.
        assertEquals("kiri", p.nilai(listOf(Kotak(0, 100, 800, 900)), 1000, 1000, teks1, 100).kode)
        // Masih bergerak: belum difoto.
        assertEquals("pas", p.nilai(pas, 1000, 1000, teks1, 1000).kode)
        assertEquals("bergerak", p.nilai(listOf(Kotak(200, 100, 950, 900)), 1000, 1000, teks1, 1600).kode)
        // Diam 1,5 detik: difoto.
        val b = listOf(Kotak(200, 100, 950, 900))
        assertEquals("pas", p.nilai(b, 1000, 1000, teks1, 2200).kode)
        assertEquals("pas", p.nilai(b, 1000, 1000, teks1, 3000).kode)
        assertEquals("potret", p.nilai(b, 1000, 1000, teks1, 3800).kode)
        p.catatHalaman(teks1)
        // Halaman yang sama tidak difoto lagi.
        assertEquals("ganti_halaman", p.nilai(pas, 1000, 1000, teks1, 5000).kode)
        // Foto yang terpotong atau tulisannya jauh lebih sedikit dianggap tidak bagus.
        assertFalse(p.fotoBagus(listOf(Kotak(0, 100, 1000, 900)), 1000, 1000, teks1))
        assertFalse(p.fotoBagus(pas, 1000, 1000, "Bab satu saja"))
        assertTrue(p.fotoBagus(pas, 1000, 1000, teks1))
    }

    @Test
    fun perluAi() {
        val baik = "Ilmu adalah cahaya yang menerangi hati manusia dan jalan kehidupan kita setiap hari tanpa henti, maka belajarlah dengan sabar dan tekun selalu agar hidup penuh berkah."
        assertFalse(Kamera2.perluAi(baik))
        assertTrue(Kamera2.perluAi("Bab 1"))
        assertTrue(Kamera2.perluAi("l J! ;y\\ ~ ijl 4l ,i \" (* lJ Ll aJ ys ;JI U ^ & ll J y; ~ Ji ;l jl JJ l! l, j ld li ~J"))
        assertTrue(Kamera2.perluAi(baik.split(" ").take(5).joinToString(" ") + " ~#@ ^^ |_| {} [] <> ~~ ## ** ^^ @@ ~~ ## ^^"))
        // HP membaca baik, AI mengarang isi lain: AI ditolak. AI menambah Arab dan gambar: diterima.
        val panjang = "$baik $baik"
        assertFalse(Kamera2.aiMasukAkal(panjang, "Resep membuat kue coklat yang lezat dan mudah untuk keluarga di rumah pada akhir pekan yang cerah sekali."))
        assertTrue(Kamera2.aiMasukAkal(panjang, "بسم الله الرحمن الرحيم\n$baik\n[GAMBAR] lampu"))
        assertTrue(Kamera2.aiMasukAkal("Bab 1", "apa saja"))
    }

    @Test
    fun warnaSekitar() {
        assertEquals("merah", Sekitar2.namaWarna(220, 30, 30))
        assertEquals("merah_tua", Sekitar2.namaWarna(110, 10, 15))
        assertEquals("putih", Sekitar2.namaWarna(245, 245, 240))
        assertEquals("hitam", Sekitar2.namaWarna(20, 20, 25))
        assertEquals("abu", Sekitar2.namaWarna(128, 128, 128))
        assertEquals("hijau", Sekitar2.namaWarna(40, 180, 60))
        assertEquals("biru", Sekitar2.namaWarna(30, 80, 220))
        assertEquals("biru_tua", Sekitar2.namaWarna(10, 20, 90))
        assertEquals("kuning", Sekitar2.namaWarna(240, 220, 30))
        assertEquals("oranye", Sekitar2.namaWarna(250, 130, 20))
        assertEquals("cokelat", Sekitar2.namaWarna(140, 80, 30))
        assertEquals("cokelat_tua", Sekitar2.namaWarna(80, 45, 20))
        assertEquals("ungu", Sekitar2.namaWarna(120, 40, 170))
        assertEquals("merah_muda", Sekitar2.namaWarna(250, 150, 190))
        assertEquals("krem", Sekitar2.namaWarna(240, 225, 190))
        assertEquals("tosca", Sekitar2.namaWarna(30, 190, 180))
        val putih = 0xFFF5F5F5.toInt()
        val coklat = 0xFF8C501E.toInt()
        assertEquals(listOf("cokelat", "putih"), Sekitar2.warnaTerbanyak(IntArray(10) { if (it < 6) coklat else putih }))
        assertEquals(listOf("cokelat"), Sekitar2.warnaTerbanyak(IntArray(10) { if (it < 8) coklat else putih }))
        assertEquals("gelap", Sekitar2.terang(Sekitar2.kecerahan(IntArray(4) { 0xFF101010.toInt() })))
        // Cahaya terang di kanan: 6x2 titik, kolom kanan putih.
        val c = IntArray(12) { i -> if (i % 6 >= 4) 0xFFFFFFFF.toInt() else 0xFF404040.toInt() }
        assertEquals("kanan", Sekitar2.cahaya(c, 6))
        assertEquals("", Sekitar2.cahaya(IntArray(12) { 0xFF808080.toInt() }, 6))
        assertEquals("kiri" to "dekat", Sekitar2.letak(Kotak(0, 0, 60, 80), 100, 100))
        assertEquals("tengah" to "jauh", Sekitar2.letak(Kotak(45, 45, 55, 55), 100, 100))
        assertEquals(0.0, Sekitar2.beda(intArrayOf(1, 2), intArrayOf(1, 2)), 0.001)
    }
}
