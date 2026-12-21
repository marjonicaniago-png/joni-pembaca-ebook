package com.bangjoni.pembacaebook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class FormatTest {
    private fun sumber(n: String): ByteArray = javaClass.classLoader!!.getResourceAsStream(n)!!.readBytes()

    private fun periksaContoh(i: Isi, jenis: String) {
        val semua = i.baris.joinToString("\n")
        assertTrue("$jenis: $semua", semua.contains("Bab Satu: Pembuka"))
        assertTrue("$jenis: $semua", semua.contains("بِسْمِ اللَّهِ"))
        assertTrue("$jenis: $semua", semua.contains("This sentence is written in English"))
        assertTrue("$jenis: $semua", semua.contains("Penutup buku."))
        assertTrue("$jenis: $semua", semua.contains("Sel A"))
        assertTrue("$jenis: $semua", !semua.contains("Times New Roman"))
    }

    @Test
    fun doc() = periksaContoh(Logika.dariByte("contoh.doc", sumber("contoh.doc")), "doc")

    @Test
    fun odt() {
        val i = Logika.dariByte("contoh.odt", sumber("contoh.odt"))
        periksaContoh(i, "odt")
        assertEquals("Bab Satu: Pembuka", i.bab.first().judul)
    }

    @Test
    fun rtf() = periksaContoh(Logika.dariByte("contoh.rtf", sumber("contoh.rtf")), "rtf")

    @Test
    fun docx() = periksaContoh(Logika.dariByte("contoh.docx", sumber("contoh.docx")), "docx")

    @Test
    fun docKasar() {
        val t = "Halo dunia yang indah sekali".toByteArray(Charsets.UTF_16LE)
        assertTrue(Format.docKasar(byteArrayOf(1, 2) + t + byteArrayOf(0, 0)).contains("Halo dunia yang indah sekali"))
    }

    @Test
    fun fb2() {
        val x = "<?xml version=\"1.0\" encoding=\"windows-1251\"?><FictionBook><description><title-info><book-title>X</book-title></title-info></description>" +
            "<body><section><title><p>Глава 1</p></title><p>Привет мир.</p><empty-line/><p>Второй абзац.</p></section></body>" +
            "<binary id=\"a\">QUJD</binary></FictionBook>"
        val i = Logika.dariByte("a.fb2", x.toByteArray(charset("windows-1251")))
        assertEquals(listOf("Глава 1", "Привет мир.", "Второй абзац."), i.baris)
        assertEquals(listOf(Bab(0, "Глава 1")), i.bab)
    }

    private fun mobi(teks: ByteArray, kompresi: Int, utf8: Boolean): ByteArray {
        val r0 = ByteArray(0xF4 + 16)
        fun t16(b: ByteArray, o: Int, v: Int) { b[o] = (v shr 8).toByte(); b[o + 1] = v.toByte() }
        fun t32(b: ByteArray, o: Int, v: Int) { t16(b, o, v shr 16); t16(b, o + 2, v and 0xFFFF) }
        t16(r0, 0, kompresi); t16(r0, 8, 1); t16(r0, 12, 0)
        "MOBI".toByteArray().copyInto(r0, 16)
        t32(r0, 20, 0xE8); t32(r0, 28, if (utf8) 65001 else 1252)
        t16(r0, 0xF2, 0)
        val head = ByteArray(78 + 16)
        "BOOKMOBI".toByteArray().copyInto(head, 60)
        t16(head, 76, 2)
        t32(head, 78, head.size); t32(head, 86, head.size + r0.size)
        val o = ByteArrayOutputStream(); o.write(head); o.write(r0); o.write(teks)
        return o.toByteArray()
    }

    @Test
    fun mobiTanpaPadat() {
        val i = Logika.dariByte("b.mobi", mobi("<html><body><h1>Judul</h1><p>Isi buku é.</p></body></html>".toByteArray(), 1, true))
        assertEquals(listOf("Judul", "Isi buku é."), i.baris)
    }

    @Test
    fun palmdoc() {
        // "abcabcabc": literal abc lalu salin jarak 3 panjang 6
        val m = (3 shl 3) or (6 - 3)
        val d = byteArrayOf('a'.code.toByte(), 'b'.code.toByte(), 'c'.code.toByte(), (0x80 or (m shr 8)).toByte(), (m and 0xFF).toByte(), 0xC4.toByte())
        assertEquals("abcabcabc D", String(Format.palmdoc(d)))
    }

    @Test
    fun rapikan() {
        val mentah = Isi(listOf("BAB 1 Awal", "Ini kalimat yang terpo-", "tong di tengah dan", "berlanjut di baris lain.", "12", "-----", "• Butir satu", "Kalimat baru!!!", "ﷺ dan ﻻ"), listOf(Bab(0, "BAB 1 Awal")))
        val r = Format.rapikanIsi(mentah, true)
        assertEquals(listOf("BAB 1 Awal", "Ini kalimat yang terpotong di tengah dan berlanjut di baris lain.", "Butir satu", "Kalimat baru!", "صلى الله عليه وسلم dan لا"), r.baris)
        assertEquals(listOf(Bab(0, "BAB 1 Awal")), r.bab)
        val tanpa = Format.rapikanIsi(mentah, false)
        assertEquals(7, tanpa.baris.size)
    }

    @Test
    fun kepalaKaki() {
        val hal = (1..6).map { listOf("Tafsir Ibnu Katsir", "Isi halaman $it", "Halaman $it") }
        val (b, awal) = Format.gabungHalaman(hal)
        assertEquals((1..6).map { "Isi halaman $it" }, b)
        assertEquals(listOf(0, 1, 2, 3, 4, 5), awal.toList())
    }

    @Test
    fun suara() {
        val s = Format.bersihSuara("Lihat [12] di https://contoh.com/a ==== *penting* (QS. 3:5) dan/atau \"kutip\" -- lalu!!! 12/05/2024 Ali 'Imran", 1, "tautan", true)
        assertEquals("Lihat di tautan penting QS. 3:5 dan atau kutip, lalu! 12/05/2024 Ali Imran", s)
        assertEquals("a ** b", Format.bersihSuara("a ** b", 0, "tautan", true))
        assertEquals("Harga Rp 5.000, 50%! Selesai", Format.bersihSuara("Harga Rp 5.000, 50%! § ✓ Selesai", 2, "tautan", true))
        assertEquals("buku-buku dan kupu-kupu", Format.bersihSuara("buku-buku dan kupu-kupu", 1, "tautan", true))
    }

    @Test
    fun aksara() {
        val p = Format.pecahAksara("Allah berfirman: بِسْمِ اللَّهِ yang artinya. 日本語のテキスト")
        assertEquals(listOf("latn", "arab", "latn", "cjk"), p.map { it.aksara })
        assertEquals("Allah berfirman: ", p[0].teks)
        assertEquals("ja", Format.bahasaAksara("cjk", p[3].teks))
        assertEquals("zh", Format.bahasaAksara("cjk", "中文"))
        assertEquals(1, Format.pecahAksara("123 !!").size)
    }

    @Test
    fun urut() {
        val l = listOf("010 Yunus", "003 Ali Imran", "2 b", "10 a", "1 c").sortedWith(Format.urutAlami)
        assertEquals(listOf("1 c", "2 b", "003 Ali Imran", "10 a", "010 Yunus"), l)
    }

    @Test
    fun relokasi() {
        val b = listOf("satu dua tiga", "empat lima enam tujuh delapan sembilan sepuluh", "sebelas")
        assertEquals(1, Format.relokasi(b, 0, Format.cuplikan("lima enam tujuh delapan")))
        assertEquals(2, Format.relokasi(b, 5, "x"))
    }

    @Test
    fun segmen() {
        val palsu: (String) -> String? = { k -> if (k.contains("English")) "en" else if (k.contains("بسم")) "ar" else "id" }
        val h = Format.segmenkan("Allah berfirman dalam ayat ini: بسم الله الرحمن الرحيم yang artinya dengan nama Allah. This sentence is in English for sure.", "id", palsu)
        assertEquals(listOf("id", "ar", "id", "en"), h.map { it.bahasa })
        assertEquals("بسم الله الرحمن الرحيم", h[1].teks)
        assertEquals("id", Format.normalBahasa("ms", "id"))
        assertEquals("id", Format.normalBahasa("hi-Latn", "id"))
        assertEquals("ur", Format.segmenkan("یہ اردو زبان کا ایک جملہ ہے", "id") { "ur" }.single().bahasa)
        assertEquals("ar", Format.segmenkan("قال", "id") { "ur" }.single().bahasa)
        assertEquals("ko", Format.segmenkan("안녕하세요", "id") { null }.single().bahasa)
    }

    @Test
    fun daftarIsiDanArab() {
        assertEquals("Bahaya Tidak Tawakkal dan Bergantung kepada Sebab", Format.buangNomorDaftarIsi("Bahaya Tidak Tawakkal dan Bergantung kepada Sebab ...- 8 -"))
        assertEquals("Istighfar Menghalangi Bencana", Format.buangNomorDaftarIsi("Istighfar Menghalangi Bencana............................................ - 14 -"))
        assertEquals("Musibah Menjadi Kebaikan Apabila Dihadapi dengan Kesabaran", Format.buangNomorDaftarIsi("Musibah Menjadi Kebaikan Apabila Dihadapi dengan Kesabaran - 11 -"))
        assertEquals("QS 3-5 dan hal 10", Format.buangNomorDaftarIsi("QS 3-5 dan hal 10"))
        val mentah = Isi(listOf("- 1 -", "يِمرحِ", "ه", "ِن ال", "رْْحَ", "ه", "الَّللِ", "Kebaikan-kebaikan yang Melimpah", "–", "Rasulullah bersabda,", "ُ", "ْه", "ن"), emptyList())
        val r = Format.rapikanIsi(mentah, true)
        assertEquals(4, r.baris.size)
        assertTrue(Format.barisArab(r.baris[0]))
        assertTrue(Format.arabRusak(r.baris[0]))
        assertEquals("Kebaikan-kebaikan yang Melimpah", r.baris[1])
        assertTrue(Format.arabRusak(r.baris[3]))
        assertTrue(!Format.arabRusak("بِسْمِ اللَّهِ الرَّحْمَنِ الرَّحِيمِ"))
        assertTrue(!Format.arabRusak("قال رسول الله صلى الله عليه وسلم و هو جالس"))
        assertTrue(!Format.barisArab("Allah berfirman: بسم الله"))
    }

    @Test
    fun gabungPintar() {
        // PDF: Latin benar, Arab hancur. AI: Arab benar, Latin ada salah ketik.
        val asli = listOf(
            "Sebab, ukuran kebenaran adalah kesesuaiannya dengan Al-Qur'an dan Sunnah yang shahih.",
            "Allah Ta'ala berfirman:",
            "ِ", "ك ن ي د", "ى ل ع",
            "Ketika beliau ﷺditanya, beliau menjawab dengan tegas."
        )
        val ai = listOf(
            "Sebab, ukuran kebenaran adalah kesesuainya dengan Al-Qur'an dan Sunnah yang shahih.",
            "Allah Ta'ala berfirman:",
            "عَلَى دِيْنِكَ",
            "Ketika beliau صلى الله عليه وسلم ditanya, beliau menjawab dengan tegas."
        )
        val g = Format.gabungPintar(asli, ai)!!
        assertTrue(g[0].contains("kesesuaiannya"))
        assertEquals("عَلَى دِيْنِكَ", g[2])
        assertEquals("Ketika beliau صلى الله عليه وسلم ditanya, beliau menjawab dengan tegas.", g[3])
        // Jumlah bagian Arab berbeda: tidak digabung.
        assertEquals(null, Format.gabungPintar(asli, ai.take(3)))
        // Halaman tanpa tulisan Latin (scan): tidak digabung.
        assertEquals(null, Format.gabungPintar(listOf("ب ت"), ai))
    }
}
